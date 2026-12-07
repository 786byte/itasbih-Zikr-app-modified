package com.zikr.ring.logic

/** What [RingCore] asks the app to do, in order. */
sealed interface Effect {
    /** Send find-ring (0x04). Only ever produced for a live tap that reached a target. */
    data class Vibrate(val reason: String) : Effect
    /** Write the ring's task (0x39). The vibration byte is always 0. */
    data class Task(val task: RingTask) : Effect
    data class Log(val text: String) : Effect
    /** Counts credited to the plan (one count-log row per credit). */
    data class Credited(val credits: List<Credit>, val ringCount: Int?, val note: String?) : Effect
    /** An event row for the count log (warnings, manual edits, day start). */
    data class Event(
        val kind: String, val note: String, val ringCount: Int? = null,
        val zikrId: Long? = null, val zikrName: String? = null, val amount: Int = 0,
    ) : Effect
    /** Pay-debt mode: this many counts pay [zikrId]'s debt. */
    data class PayDebt(val zikrId: Long, val name: String, val amount: Int) : Effect
    data object PayModeOff : Effect
    /** Extra counts after all targets (pay the oldest debt if that setting is on). */
    data class PayExtra(val amount: Int) : Effect
    /** Counts made while the phone was away were credited silently. */
    data class CatchUp(val summary: String) : Effect
}

/** Pay-debt mode for the next ring count: [owed] is the zikr's debt now. */
data class PayMode(val zikrId: Long, val name: String, val owed: Int)

/**
 * The counting and vibration rules, with no Android code (unit-tested with a fake ring).
 *
 * Counting: only (ring count − lastRingCount) is credited; lastRingCount is saved and only changes on a ring
 * report. Connecting, disconnecting and reconnecting never credit anything by themselves.
 *
 * Connect window: after a (re)connect, readings are HELD until the ring is quiet for [SETTLE_QUIET_MS]
 * (at most [SETTLE_MAX_MS]); then only the HIGHEST reading is used. A replay of old records (1, 2, 3, …)
 * therefore can never look like a reset followed by taps.
 *
 * Vibration: find-ring is sent ONLY when a live tap (delta 1..3, after the first count since the connect)
 * makes a zikr reach its target, at most once per day, zikr and round. The first count after a connect, or
 * any bigger jump, is a catch-up: credited silently with a summary instead.
 */
class RingCore(private val clock: () -> Long = System::currentTimeMillis) {
    var plan: List<PlanItem> = emptyList(); private set
    var day: DayState = DayState(date = today()); private set
    var connected = false; private set
    /** The first ring count since the last connect was seen; later small deltas are live taps. */
    var synced = false; private set
    var labMode = false; private set
    /** Last ring count seen in Lab mode (not credited). */
    var labCount: Int? = null; private set
    var countExtraToDebt = true
    private var resetFrameAt = 0L

    // connect window (memory only: an unsettled window credits nothing, the next connect reads again)
    private var windowOpen = false
    private val window = mutableListOf<Pair<Int, Long>>() // (count, ring ts)
    private var windowFirstAt = 0L
    private var windowLastAt = 0L
    /** A reading in this window came less than [BURST_MS] after the previous one: the ring is replaying records. */
    private var windowBurst = false
    private var lastReadingAt = 0L
    private var pendingAt = 0L
    private var lastTaskAt = -1_000_000L

    /** The ring's latest REAL reading in this connection (null = none yet). The only number 0x39 may carry. */
    var ringNow: Int? = null; private set

    /** Readings since the connect are being held. */
    val inWindow get() = windowOpen && window.isNotEmpty()

    /** The held readings can be settled now (the ring is quiet, or the window is long enough). */
    fun settleDue(): Boolean {
        val now = clock()
        // a replay keeps the window open until the ring is quiet; hand taps close it after SETTLE_MAX_MS at most
        return inWindow && (now - windowLastAt >= SETTLE_QUIET_MS || (now - windowFirstAt >= SETTLE_MAX_MS && now - windowLastAt >= BURST_MS * 4))
    }

    fun load(plan: List<PlanItem>, day: DayState) { this.plan = plan; this.day = day }

    private fun name(id: Long?) = plan.firstOrNull { it.id == id }?.name ?: "?"

    /** Plan edited or reordered. Counts are kept per zikr; the ring gets the (new) active zikr's task. */
    fun setPlan(newPlan: List<PlanItem>): List<Effect> {
        plan = newPlan
        day = ZikrLogic.planChanged(plan, day)
        return writeTask()
    }

    fun connected(): List<Effect> {
        connected = true; synced = false; ringNow = null
        windowOpen = true; window.clear(); windowBurst = false
        val d = day
        return listOf(Effect.Log(
            "CONNECT lastRingCount=${d.lastRingCount} (saved ${fmtTime(d.lastRingTime)}, zikr ${name(d.lastRingZikr)}, ring ts ${d.lastRingTs}) " +
                "ringNow=? Holding the ring's readings until it is quiet, then only the highest one is used",
        ))
    }

    fun disconnected() { connected = false; synced = false; ringNow = null; windowOpen = false; window.clear() }

    /** Ends the connect window: credits only (highest reading − lastRingCount), silently. */
    fun settle(pay: PayMode? = null): List<Effect> {
        if (!windowOpen) return emptyList()
        windowOpen = false
        val held = window.toList(); window.clear()
        val burst = windowBurst
        val last = day.lastRingCount
        val nowSec = clock() / 1000
        val usable = held.filter { (last < 0 || it.first - last <= ZikrLogic.MAX_DELTA) && !ZikrLogic.isOld(day, it.second, nowSec) }
        val fx = mutableListOf<Effect>(Effect.Log(
            "CONNECT settled: ${held.size} reading(s) ${held.map { it.first }.let { if (it.size > 6) "${it.take(3)}…${it.takeLast(3)}" else "$it" }}, lastRingCount=$last",
        ))
        val best = usable.maxByOrNull { it.first }
        if (best == null) { synced = true; return fx + writeTask() }
        if (last < 0 || best.first >= last) return fx + process(best.first, best.second, pay, first = true)
        if (burst) {
            // a replay of old records, all below the saved count: not a reset. The next live reading decides.
            day = day.copy(pendingLow = best.first); pendingAt = clock(); synced = true
            ringNow = best.first
            fx += Effect.Log("lastRingCount=$last ringNow=${best.first} delta=${best.first - last} credited=0 (a fast replay, all lower: saved count kept, pending)")
            return fx
        }
        // every reading is below the saved count: the ring was reset by hand while away. The highest reading is
        // what it counted since the reset: it becomes the new base and is credited.
        val reset = ZikrLogic.Reading(ZikrLogic.Kind.ResetConfirmed, best.first, best.first, -1, best.first, last)
        return fx + process(best.first, best.second, pay, first = true, forced = reset)
    }

    /**
     * A ring reading (0x33). [ts] = the ring's own timestamp in the frame (epoch seconds, 0 = unknown).
     * Only (ringNow − lastRingCount) is ever credited; see [ZikrLogic.read] for low and old readings.
     */
    fun ringCount(count: Int, pay: PayMode? = null, ts: Long = 0): List<Effect> {
        val now = clock()
        val fx = mutableListOf<Effect>()
        val rts = plausibleTs(ts, now)
        if (labMode) {
            // Lab: nothing is credited, but the same rules decide whether the saved count follows the ring
            labCount = count; synced = true
            val burst = now - lastReadingAt < BURST_MS
            lastReadingAt = now
            val r = ZikrLogic.read(day, count, rts, now / 1000, canConfirm = !burst)
            if (r.kind != ZikrLogic.Kind.Stale && r.kind != ZikrLogic.Kind.TooBig) ringNow = count
            day = ZikrLogic.applyRing(plan, day, r, credit = 0, now = now, ts = rts).state
            fx += Effect.Log("LAB lastRingCount=${r.last} ringNow=$count -> saved ${day.lastRingCount} (${r.kind}, Lab readings are not credited)")
            return fx
        }
        if (windowOpen) {
            if (window.isEmpty()) windowFirstAt = now else if (now - windowLastAt < BURST_MS) windowBurst = true
            window += count to rts; windowLastAt = now; lastReadingAt = now
            if (window.size <= 3) fx += Effect.Log("CONNECT reading ringNow=$count held (lastRingCount=${day.lastRingCount})")
            return fx
        }
        return fx + process(count, rts, pay, first = !synced)
    }

    private fun process(count: Int, rts: Long, pay: PayMode?, first: Boolean, forced: ZikrLogic.Reading? = null): List<Effect> {
        val now = clock()
        val fx = mutableListOf<Effect>()
        synced = true
        // a burst = readings much faster than a hand can tap: a replay, never live taps or a reset
        val burst = now - lastReadingAt < BURST_MS
        lastReadingAt = now
        val r = forced ?: ZikrLogic.read(day, count, rts, now / 1000, canConfirm = !burst && now - pendingAt >= BURST_MS)
        if (r.kind != ZikrLogic.Kind.Stale && r.kind != ZikrLogic.Kind.TooBig) ringNow = count
        if (r.kind == ZikrLogic.Kind.LowPending) pendingAt = now
        // live = a fresh tap: not the first reading after a connect, 1..3 new, not a burst, not an old record
        val live = !first && !burst && r.kind == ZikrLogic.Kind.New && r.credit in 1..ZikrLogic.LIVE_MAX && !ZikrLogic.isOld(day, rts, now / 1000)
        val used = if (pay != null && r.moved && r.credit > 0) minOf(pay.owed, r.credit) else 0
        val credit = r.credit - used
        val tag = when (r.kind) {
            ZikrLogic.Kind.New -> if (live) "live" else if (first) "connect reading, catch-up" else if (burst) "fast burst, catch-up" else "catch-up"
            ZikrLogic.Kind.Same -> if (first) "connect reading, no new taps" else "same count again"
            ZikrLogic.Kind.FirstEver -> "first reading of this ring: counts as one tap"
            ZikrLogic.Kind.Stale -> "OLD record (ring ts $rts < ${day.lastRingTs}), ignored"
            ZikrLogic.Kind.LowPending -> "lower than saved: NOT trusted yet, saved count kept"
            ZikrLogic.Kind.ResetConfirmed -> if (forced != null) "hand reset while away: all connect readings lower, new base $count" else "ring was reset (confirmed by ${day.pendingLow} then $count)"
            ZikrLogic.Kind.TooBig -> "jump too big, misread ignored, saved count kept"
        }
        fx += Effect.Log("lastRingCount=${r.last} ringNow=$count delta=${count - r.last} credited=$credit${if (used > 0) " debt=$used" else ""} ($tag)")
        if (used > 0) {
            fx += Effect.PayDebt(pay!!.zikrId, pay.name, used)
            if (used >= pay.owed) fx += listOf(Effect.Log("Debt of ${pay.name} is paid off: pay-debt mode off"), Effect.PayModeOff)
        }
        val out = ZikrLogic.applyRing(plan, day, r, credit, now, rts)
        when (r.kind) {
            ZikrLogic.Kind.ResetConfirmed -> {
                val why = if (now - resetFrameAt < 10 * 60_000L) "hand reset (0x3B/0x3C seen)" else "maybe a hand reset while offline"
                val note = "ring count went down: ${r.last} to $count, $why"
                fx += Effect.Log("WARNING: $note. Crediting $count")
                fx += Effect.Event("warning", note, ringCount = count)
            }
            ZikrLogic.Kind.LowPending -> fx += Effect.Event("warning", "ring reported $count below the saved ${r.last}; waiting for the next reading", ringCount = count)
            ZikrLogic.Kind.TooBig -> fx += Effect.Event("warning", "ring count jump too big: ${r.last} to $count, ignored", ringCount = count)
            ZikrLogic.Kind.Stale -> fx += Effect.Event("event", "old ring record $count (ring ts $rts) ignored", ringCount = count)
            else -> {}
        }
        if (!r.moved) { day = out.state; return fx + writeTask() } // keeps pendingLow; lastRingCount unchanged
        val newDone = out.completed.filter { it !in day.vibrated }
        day = out.state.copy(vibrated = out.state.vibrated + out.completed)
        if (out.credits.isNotEmpty()) fx += Effect.Credited(out.credits, count, if (live) null else "catch-up")
        val extra = out.credits.filter { it.zikrId == null }.sumOf { it.amount }
        if (extra > 0 && countExtraToDebt) fx += Effect.PayExtra(extra)
        if (out.completed.isNotEmpty()) {
            val names = out.completed.joinToString { name(it) }
            fx += Effect.Log("Target reached: $names${if (out.finishedNow) " (all done for today)" else ""}${if (live) "" else " (catch-up: no vibration)"}")
        }
        if (live && newDone.isNotEmpty()) {
            val z = plan.first { it.id == newDone.last() }
            fx += Effect.Vibrate("live tap reached ${day.countOf(z.id)}/${z.target} for ${z.name}")
        }
        if (!live && out.credits.isNotEmpty()) {
            day = day.copy(needRingWrite = true)
            if (r.credit > 1) fx += Effect.CatchUp(summary(out.credits))
        }
        return fx + writeTask()
    }

    companion object {
        const val SETTLE_QUIET_MS = 1500L
        const val SETTLE_MAX_MS = 10_000L
        /** Readings closer than this are a burst (a replay), not hand taps. */
        const val BURST_MS = 80L
        /** 0x3B/0x3C this soon after our own 0x39 are the ring's reply, not a hand reset. */
        const val TASK_REPLY_MS = 3000L
    }

    /** A ring timestamp is used only when it looks like a real date (2024 .. now + 1 day). */
    private fun plausibleTs(ts: Long, nowMs: Long) = if (ts in 1_704_067_200L..(nowMs / 1000 + 86_400)) ts else 0L

    private fun fmtTime(ms: Long) = if (ms <= 0) "never" else java.time.Instant.ofEpochMilli(ms).atZone(DHAKA).toLocalDateTime().toString()

    private fun summary(credits: List<Credit>): String {
        val parts = credits.groupBy { it.zikrId }.map { (id, c) -> "${c.sumOf { it.amount }} ${if (id == null) "extra" else name(id)}" }
        return "Offline: ${parts.joinToString()} credited"
    }

    /** 0x3B: count before a long-press reset. Used only when live and matching (see [ZikrLogic.onHandReset]). */
    fun handResetBefore(before: Int?): List<Effect> {
        if (replyToOurTask()) return listOf(Effect.Log("0x3B within 3 s of our 0x39: the ring's reply, not a hand reset. Ignored"))
        resetFrameAt = clock()
        if (labMode) return listOf(Effect.Log("0x3B in Lab mode: not used"))
        val out = ZikrLogic.onHandReset(plan, day, before, live = synced && connected, now = clock())
            ?: return listOf(
                Effect.Log("0x3B hand reset frame (count before ${before ?: "?"}): not used, saved count stays ${day.lastRingCount}. " +
                    "A real reset shows as a lower count on the next tap"),
            )
        day = out.state.copy(vibrated = out.state.vibrated + out.completed)
        val fx = mutableListOf<Effect>(Effect.Log("Hand reset seen live (count before $before): saved count is now 0"))
        if (out.credits.isNotEmpty()) fx += Effect.Credited(out.credits, before, "hand reset")
        fx += Effect.Event("event", "hand reset seen live at $before", ringCount = before)
        return fx + writeTask()
    }

    /** 0x3C: after a reset. Never changes the saved count by itself. */
    fun handResetAfter(): List<Effect> {
        if (replyToOurTask()) return listOf(Effect.Log("0x3C within 3 s of our 0x39: the ring's reply, not a hand reset. Ignored"))
        resetFrameAt = clock()
        return listOf(Effect.Log("0x3C reset frame: saved count stays ${day.lastRingCount}"))
    }

    private fun replyToOurTask() = clock() - lastTaskAt < TASK_REPLY_MS

    /** New day: counts 0, back to zikr 1, vibration flags cleared. No vibration. */
    fun newDay(date: String): List<Effect> {
        if (day.date == date) return emptyList()
        day = ZikrLogic.rollover(day, date)
        return listOf(Effect.Log("New day $date: back to zikr 1"), Effect.Event("event", "day start")) + writeTask()
    }

    /** Play: switch to [zikrId] now (e.g. from Durood to Astaghfirullah half way). No count changes, no vibration. */
    fun play(zikrId: Long): List<Effect> {
        val from = plan.getOrNull(ZikrLogic.activeIndex(plan, day))?.id
        val ns = ZikrLogic.play(plan, day, zikrId)
        if (ns == day || from == zikrId) return emptyList()
        day = ns
        val note = "play: ${name(from)} -> ${name(zikrId)} (${day.countOf(zikrId)}/${plan.first { it.id == zikrId }.target})"
        return listOf(Effect.Log("PLAY ${note.removePrefix("play: ")}"), Effect.Event("event", note, zikrId = zikrId, zikrName = name(zikrId))) + writeTask()
    }

    /**
     * Quick add by hand (+1/+10/+100 or Complete). Saved as manual_add events. Never changes lastRingCount,
     * never vibrates; the ring gets a task (with its own latest reading) only if the active zikr changed.
     */
    fun quickAdd(amount: Int, label: String = "+$amount"): List<Effect> {
        if (amount <= 0) return emptyList()
        val before = day
        val out = ZikrLogic.quickAdd(plan, day, amount)
        day = out.state
        val fx = mutableListOf<Effect>(Effect.Log("QUICK $label: ${out.credits.joinToString { "${it.amount} ${name(it.zikrId)}" }} (lastRingCount stays ${day.lastRingCount}, no vibration)"))
        out.credits.forEach { c ->
            val old = c.zikrId?.let { before.countOf(it) } ?: before.extra
            fx += Effect.Event("manual_add", "$label: $old -> ${old + c.amount}", ringCount = day.lastRingCount, zikrId = c.zikrId, zikrName = c.zikrId?.let { name(it) } ?: "(extra)", amount = c.amount)
        }
        if (out.completed.isNotEmpty()) fx += Effect.Log("Target reached by hand: ${out.completed.joinToString { name(it) }} (no vibration)")
        return fx + writeTask()
    }

    /** Complete: adds exactly what is left of the active zikr's daily target, so the next zikr starts. */
    fun complete(): List<Effect> = quickAdd(ZikrLogic.remaining(plan, day), "Complete")

    /** Undo last quick add / Complete. */
    fun undoQuick(): List<Effect> {
        val undo = day.undo
        if (undo.isEmpty()) return emptyList()
        val before = day
        day = ZikrLogic.undoQuick(plan, day)
        val fx = mutableListOf<Effect>(Effect.Log("UNDO quick add: ${undo.joinToString { "-${it.amount} ${name(it.zikrId)}" }}"))
        undo.forEach { c ->
            val old = c.zikrId?.let { before.countOf(it) } ?: before.extra
            val new = c.zikrId?.let { day.countOf(it) } ?: day.extra
            fx += Effect.Event("manual_add", "undo: $old -> $new", ringCount = day.lastRingCount, zikrId = c.zikrId, zikrName = c.zikrId?.let { name(it) } ?: "(extra)", amount = new - old)
        }
        return fx + writeTask()
    }

    /** Manual edit of today's count. Never changes lastRingCount, never vibrates. */
    fun adjust(zikrId: Long, value: Int): List<Effect> {
        val old = day.countOf(zikrId)
        day = ZikrLogic.setCount(plan, day, zikrId, value)
        val new = day.countOf(zikrId)
        if (new == old) return emptyList()
        return listOf(
            Effect.Event("manual_adjust", "$old -> $new", ringCount = day.lastRingCount, zikrId = zikrId, zikrName = name(zikrId), amount = new - old),
            Effect.Log("Manual adjust ${name(zikrId)}: $old -> $new"),
        ) + writeTask()
    }

    fun setLab(on: Boolean): List<Effect> {
        if (labMode == on) return emptyList()
        labMode = on
        if (on) return listOf(Effect.Log("Lab mode ON: counts are not credited"))
        day = day.copy(needRingWrite = true)
        return listOf(Effect.Log("Lab mode OFF: restoring ring task (no vibration)")) + writeTask()
    }

    fun resetToday(date: String): List<Effect> {
        day = DayState(date = date, lastRingCount = day.lastRingCount, lastRingTime = day.lastRingTime, needRingWrite = true)
        return listOf(Effect.Log("Today reset by user"), Effect.Event("event", "reset today by user")) + writeTask()
    }

    /** A DIFFERENT ring was chosen (not the same one again): its count is unknown. */
    fun ringChanged(): List<Effect> {
        val old = day.lastRingCount
        day = day.copy(lastRingCount = -1, lastRingTs = 0, pendingLow = -1, needRingWrite = true); synced = false
        return listOf(Effect.Log("New ring chosen: lastRingCount $old -> unknown"), Effect.Event("event", "new ring chosen, saved ring count $old cleared"))
    }

    /** The 0x39 write did not go out: try again at the next chance. */
    fun taskFailed() { day = day.copy(needRingWrite = true) }

    /**
     * The ring gets the active zikr's task, with currentCount = the ring's latest real reading ([ringNow]).
     * No reading in this connection yet → nothing is written (it waits for the next reading).
     */
    private fun writeTask(): List<Effect> {
        if (!day.needRingWrite || !synced || !connected || labMode) return emptyList()
        val now = ringNow ?: return emptyList()
        val t = ZikrLogic.ringTask(plan, day, now) ?: return emptyList()
        day = ZikrLogic.afterRingWrite(plan, day, t)
        lastTaskAt = clock()
        return listOf(Effect.Task(t))
    }

}
