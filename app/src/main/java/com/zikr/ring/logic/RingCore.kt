package com.zikr.ring.logic

/** What [RingCore] asks the app to do, in order. */
sealed interface Effect {
    /** Send find-ring (0x04). Only for a live tap (delta exactly 1) that makes the active zikr reach its target. */
    data class Vibrate(val reason: String) : Effect
    /** Write the ring's task (0x39) with currentCount = the ring's latest real reading. vib is always 0. */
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
}

/** Pay-debt mode for the next ring count: [owed] is the zikr's debt now. */
data class PayMode(val zikrId: Long, val name: String, val owed: Int)

/**
 * Applies the ring's frames to today's state. No Android code (unit-tested with a fake ring).
 *
 * 1. Every count reading R (0x33) goes through [Counter.read]: credit R − lastRingCount, or R after a reset.
 * 2. A hand reset while connected is ONLY a 0x3C whose count is 0. A 0x3B is never a reset.
 *    Any 0x3B/0x3C within [TASK_REPLY_MS] after our own 0x39 is the ring's reply: ignored.
 * 3. 0x39 is written ONLY when the active zikr or its target changes, with currentCount = the ring's
 *    latest real reading ([ringNow]) and vib 0. Never after a plain tap, never just because of a connect.
 * 4. 0x04 only for a live tap (delta exactly 1, connected, not the first reading) reaching the active target.
 */
class RingCore(private val clock: () -> Long = System::currentTimeMillis) {
    var plan: List<PlanItem> = emptyList(); private set
    var day: DayState = DayState(date = today()); private set
    var connected = false; private set
    /** A reading was seen since the last connect; the next ones are live. */
    var synced = false; private set
    var labMode = false; private set
    /** Last ring count seen in Lab mode (not credited). */
    var labCount: Int? = null; private set
    var countExtraToDebt = true
    private var lastTaskAt = -1_000_000L

    /** The ring's latest REAL reading in this connection (null = none yet). The only number 0x39 may carry. */
    var ringNow: Int? = null; private set

    fun load(plan: List<PlanItem>, day: DayState) { this.plan = plan; this.day = day }

    private fun name(id: Long?) = plan.firstOrNull { it.id == id }?.name ?: "?"

    /** Plan edited or reordered. Counts are kept; the ring gets a task only if the active zikr or its target changed. */
    fun setPlan(newPlan: List<PlanItem>): List<Effect> {
        plan = newPlan
        day = ZikrLogic.planChanged(plan, day)
        return writeTask()
    }

    fun connected(): List<Effect> {
        connected = true; synced = false; ringNow = null
        return listOf(Effect.Log("CONNECT last=${day.lastRingCount}: waiting for the ring's count (nothing is written to the ring)"))
    }

    fun disconnected() { connected = false; synced = false; ringNow = null }

    /** A ring count reading (0x33). */
    fun ringCount(count: Int, pay: PayMode? = null, @Suppress("UNUSED_PARAMETER") ts: Long = 0): List<Effect> {
        val now = clock()
        val first = !synced
        synced = true
        ringNow = count
        val step = Counter.read(day.lastRingCount, count)
        if (labMode) {
            labCount = count
            day = day.copy(lastRingCount = step.newLast, lastRingTime = now)
            return listOf(Effect.Log("R=$count last=${step.last} delta=${step.delta} credited=0 reason=lab"))
        }
        val reason = when {
            step.wentDown -> "reset"
            first -> "connect"
            else -> "live"
        }
        val activeBefore = plan.getOrNull(ZikrLogic.activeIndex(plan, day))
        val used = if (pay != null && step.credit > 0) minOf(pay.owed, step.credit) else 0
        val credit = step.credit - used
        val fx = mutableListOf<Effect>(Effect.Log(
            "R=$count last=${step.last} delta=${step.delta} credited=$credit reason=$reason" +
                (if (used > 0) " debtPaid=$used" else "") + (if (step.last < 0) " (first reading: baseline only)" else ""),
        ))
        if (step.wentDown) fx += Effect.Event("warning", "ring count went down ${step.last} -> $count (hand reset while offline): credited $count", ringCount = count)
        if (used > 0) {
            fx += Effect.PayDebt(pay!!.zikrId, pay.name, used)
            if (used >= pay.owed) fx += listOf(Effect.Log("Debt of ${pay.name} is paid off: pay-debt mode off"), Effect.PayModeOff)
        }
        day = day.copy(lastRingCount = step.newLast, lastRingTime = now)
        if (credit <= 0) return fx + writeTask() // a change made while offline may still be waiting for the ring
        val out = ZikrLogic.addCounts(plan, day, credit)
        day = ZikrLogic.planChanged(plan, out.state)
        fx += Effect.Credited(out.credits, count, if (reason == "live") null else reason)
        val extra = out.credits.filter { it.zikrId == null }.sumOf { it.amount }
        if (extra > 0 && countExtraToDebt) fx += Effect.PayExtra(extra)
        if (out.completed.isNotEmpty()) fx += Effect.Log("Target reached: ${out.completed.joinToString { name(it) }}${if (out.finishedNow) " (all done for today)" else ""}")
        if (reason == "live" && connected && step.delta == 1 && activeBefore != null && activeBefore.id in out.completed) {
            fx += Effect.Vibrate("live tap reached ${day.countOf(activeBefore.id)}/${activeBefore.target} for ${activeBefore.name}")
        }
        return fx + writeTask()
    }

    companion object {
        /** 0x3B/0x3C this soon after our own 0x39 are the ring's reply, never a hand reset. */
        const val TASK_REPLY_MS = 5000L
    }

    /** 0x3B: never a reset by itself. Logged only. */
    fun handResetBefore(before: Int?): List<Effect> =
        listOf(Effect.Log(if (replyToOurTask()) "0x3B within 5 s of our 0x39: the ring's reply. Ignored" else "0x3B (count ${before ?: "?"}): not a reset by itself. Ignored"))

    /** 0x3C: a hand reset ONLY when its count is 0 and it is not the reply to our 0x39. Credits nothing. */
    fun handResetAfter(count: Int?): List<Effect> {
        if (replyToOurTask()) return listOf(Effect.Log("0x3C within 5 s of our 0x39: the ring's reply. Ignored"))
        if (count != 0) return listOf(Effect.Log("0x3C with count ${count ?: "?"}: not a reset. Ignored"))
        if (labMode || !connected) return listOf(Effect.Log("0x3C(0) in Lab mode / not connected: not used"))
        val old = day.lastRingCount
        day = day.copy(lastRingCount = 0, lastRingTime = clock())
        ringNow = 0
        return listOf(
            Effect.Log("R=0 last=$old delta=${-old} credited=0 reason=reset (0x3C with count 0: hand reset on the ring)"),
            Effect.Event("event", "hand reset on the ring (0x3C count 0): saved ring count $old -> 0", ringCount = 0),
        )
    }

    private fun replyToOurTask() = clock() - lastTaskAt < TASK_REPLY_MS

    /** New day: counts 0, back to zikr 1. The ring's count stays the reference. */
    fun newDay(date: String): List<Effect> {
        if (day.date == date) return emptyList()
        day = ZikrLogic.planChanged(plan, ZikrLogic.rollover(day, date))
        return listOf(Effect.Log("New day $date: back to zikr 1"), Effect.Event("event", "day start")) + writeTask()
    }

    /** Play: switch to [zikrId] now (e.g. from Durood to Astaghfirullah half way). No count changes, no vibration. */
    fun play(zikrId: Long): List<Effect> {
        val from = plan.getOrNull(ZikrLogic.activeIndex(plan, day))?.id
        val ns = ZikrLogic.play(plan, day, zikrId)
        if (ns == day || from == zikrId) return emptyList()
        day = ZikrLogic.planChanged(plan, ns)
        val note = "play: ${name(from)} -> ${name(zikrId)} (${day.countOf(zikrId)}/${plan.first { it.id == zikrId }.target})"
        return listOf(Effect.Log("PLAY ${note.removePrefix("play: ")}"), Effect.Event("event", note, zikrId = zikrId, zikrName = name(zikrId))) + writeTask()
    }

    /**
     * Quick add by hand. Saved as manual_add events. Never changes lastRingCount, never vibrates; the ring gets a
     * task (with its own latest reading) only if the active zikr changed.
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
        val fx = mutableListOf<Effect>(Effect.Log("UNDO: ${undo.joinToString { "-${it.amount} ${name(it.zikrId)}" }}"))
        undo.forEach { c ->
            val old = c.zikrId?.let { before.countOf(it) } ?: before.extra
            val new = c.zikrId?.let { day.countOf(it) } ?: day.extra
            fx += Effect.Event("manual_add", "undo: $old -> $new", ringCount = day.lastRingCount, zikrId = c.zikrId, zikrName = c.zikrId?.let { name(it) } ?: "(extra)", amount = new - old)
        }
        return fx + writeTask()
    }

    /** Manual edit of today's count. Never changes lastRingCount, never vibrates. */
    fun adjust(zikrId: Long, value: Int, kind: String = "manual_adjust"): List<Effect> {
        val old = day.countOf(zikrId)
        day = ZikrLogic.setCount(plan, day, zikrId, value)
        val new = day.countOf(zikrId)
        if (new == old) return emptyList()
        return listOf(
            Effect.Event(kind, "$old -> $new", ringCount = day.lastRingCount, zikrId = zikrId, zikrName = name(zikrId), amount = new - old),
            Effect.Log("Manual ${name(zikrId)}: $old -> $new (lastRingCount stays ${day.lastRingCount})"),
        ) + writeTask()
    }

    fun setLab(on: Boolean): List<Effect> {
        if (labMode == on) return emptyList()
        labMode = on
        if (on) return listOf(Effect.Log("Lab mode ON: counts are not credited"))
        // Lab tests may have changed the ring's task: set it up again once
        day = day.copy(needRingWrite = true)
        return listOf(Effect.Log("Lab mode OFF: counting again")) + writeTask()
    }

    fun resetToday(date: String): List<Effect> {
        day = ZikrLogic.planChanged(plan, DayState(date = date, lastRingCount = day.lastRingCount, lastRingTime = day.lastRingTime,
            ringZikrId = day.ringZikrId, ringTarget = day.ringTarget, needRingWrite = false))
        return listOf(Effect.Log("Today reset by user"), Effect.Event("event", "reset today by user")) + writeTask()
    }

    /** Fresh start: the ring's current reading becomes the baseline (nothing old is ever credited). */
    fun freshStart(date: String): List<Effect> {
        val base = ringNow ?: -1
        day = ZikrLogic.planChanged(plan, DayState(date = date, lastRingCount = base, lastRingTime = clock(),
            ringZikrId = day.ringZikrId, ringTarget = day.ringTarget, needRingWrite = false))
        return listOf(Effect.Log("FRESH START: last=$base (${if (base < 0) "no reading yet: the next reading becomes the baseline" else "the ring's current reading"})")) + writeTask()
    }

    /** A DIFFERENT ring was chosen (not the same one again): its count is unknown, the next reading is the baseline. */
    fun ringChanged(): List<Effect> {
        val old = day.lastRingCount
        day = day.copy(lastRingCount = -1, needRingWrite = true); synced = false
        return listOf(Effect.Log("New ring chosen: lastRingCount $old -> unknown"), Effect.Event("event", "new ring chosen, saved ring count $old cleared"))
    }

    /** The 0x39 write did not go out: try again at the next reading. */
    fun taskFailed() { day = day.copy(needRingWrite = true) }

    /**
     * 0x39 only when the active zikr or its target changed ([DayState.needRingWrite]), with currentCount = the
     * ring's latest real reading. No reading in this connection yet → nothing is written (waits for one).
     */
    private fun writeTask(): List<Effect> {
        if (!day.needRingWrite || !connected || labMode) return emptyList()
        val now = ringNow ?: return emptyList()
        val t = ZikrLogic.ringTask(plan, day, now) ?: return emptyList()
        day = ZikrLogic.afterRingWrite(plan, day, t)
        lastTaskAt = clock()
        return listOf(Effect.Task(t))
    }
}
