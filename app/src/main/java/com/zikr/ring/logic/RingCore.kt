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

    fun load(plan: List<PlanItem>, day: DayState) { this.plan = plan; this.day = day }

    private fun name(id: Long?) = plan.firstOrNull { it.id == id }?.name ?: "?"

    /** Plan edited or reordered. Counts are kept per zikr; the ring gets the (new) active zikr's task. */
    fun setPlan(newPlan: List<PlanItem>): List<Effect> {
        plan = newPlan
        day = ZikrLogic.planChanged(plan, day)
        return writeTask()
    }

    fun connected(): List<Effect> {
        connected = true; synced = false
        val d = day
        return listOf(Effect.Log(
            "CONNECT lastRingCount=${d.lastRingCount} (saved ${fmtTime(d.lastRingTime)}, zikr ${name(d.lastRingZikr)}, ring ts ${d.lastRingTs}) " +
                "ringNow=? waiting for the ring's 0x33. Counts are not changed by connecting",
        ))
    }

    fun disconnected() { connected = false; synced = false }

    /**
     * A ring reading (0x33). [ts] = the ring's own timestamp in the frame (epoch seconds, 0 = unknown).
     * Only (ringNow − lastRingCount) is ever credited; see [ZikrLogic.read] for low and old readings.
     */
    fun ringCount(count: Int, pay: PayMode? = null, ts: Long = 0): List<Effect> {
        val now = clock()
        val fx = mutableListOf<Effect>()
        val rts = plausibleTs(ts, now)
        if (labMode) {
            labCount = count; synced = true
            day = day.copy(lastRingCount = count, lastRingTime = now, lastRingTs = if (rts > 0) rts else day.lastRingTs, pendingLow = -1)
            fx += Effect.Log("LAB lastRingCount=$count (Lab reading, not credited)")
            return fx
        }
        val first = !synced
        synced = true
        val r = ZikrLogic.read(day, count, rts, now / 1000)
        // live = a fresh tap: not the first reading after a connect, 1..3 new, and not an old (replayed) record
        val live = !first && r.kind == ZikrLogic.Kind.New && r.credit in 1..ZikrLogic.LIVE_MAX && !ZikrLogic.isOld(day, rts, now / 1000)
        val used = if (pay != null && r.moved && r.credit > 0) minOf(pay.owed, r.credit) else 0
        val credit = r.credit - used
        val tag = when (r.kind) {
            ZikrLogic.Kind.New -> if (live) "live" else if (first) "connect reading, catch-up" else "catch-up"
            ZikrLogic.Kind.Same -> if (first) "connect reading, no new taps" else "same count again"
            ZikrLogic.Kind.FirstEver -> "first reading of this ring: counts as one tap"
            ZikrLogic.Kind.Stale -> "OLD record (ring ts $rts < ${day.lastRingTs}), ignored"
            ZikrLogic.Kind.LowPending -> "lower than saved: NOT trusted yet, saved count kept"
            ZikrLogic.Kind.ResetConfirmed -> "ring was reset (confirmed by ${day.pendingLow} then $count)"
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

    /** A ring timestamp is used only when it looks like a real date (2024 .. now + 1 day). */
    private fun plausibleTs(ts: Long, nowMs: Long) = if (ts in 1_704_067_200L..(nowMs / 1000 + 86_400)) ts else 0L

    private fun fmtTime(ms: Long) = if (ms <= 0) "never" else java.time.Instant.ofEpochMilli(ms).atZone(DHAKA).toLocalDateTime().toString()

    private fun summary(credits: List<Credit>): String {
        val parts = credits.groupBy { it.zikrId }.map { (id, c) -> "${c.sumOf { it.amount }} ${if (id == null) "extra" else name(id)}" }
        return "Offline: ${parts.joinToString()} credited"
    }

    /** 0x3B: count before a long-press reset. Used only when live and matching (see [ZikrLogic.onHandReset]). */
    fun handResetBefore(before: Int?): List<Effect> {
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
        resetFrameAt = clock()
        return listOf(Effect.Log("0x3C reset frame: saved count stays ${day.lastRingCount}"))
    }

    /** New day: counts 0, back to zikr 1, vibration flags cleared. No vibration. */
    fun newDay(date: String): List<Effect> {
        if (day.date == date) return emptyList()
        day = ZikrLogic.rollover(day, date)
        return listOf(Effect.Log("New day $date: back to zikr 1"), Effect.Event("event", "day start")) + writeTask()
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

    /** The ring gets the active zikr's task once we know its count after a connect. */
    private fun writeTask(): List<Effect> {
        if (!day.needRingWrite || !synced || !connected || labMode) return emptyList()
        val t = ZikrLogic.ringTask(plan, day) ?: return emptyList()
        day = ZikrLogic.afterRingWrite(day, t)
        return listOf(Effect.Task(t))
    }

}
