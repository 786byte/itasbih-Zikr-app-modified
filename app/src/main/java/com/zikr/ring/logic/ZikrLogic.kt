package com.zikr.ring.logic

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Pure distribution logic. No Android code here, so it is unit-tested on the JVM. */

val DHAKA: ZoneId = ZoneId.of("Asia/Dhaka")

fun today(now: Instant = Instant.now()): String = LocalDate.ofInstant(now, DHAKA).toString()

data class PlanItem(val id: Long, val name: String, val target: Int)

/**
 * Today's state. Saved in Room after every change, so it survives disconnects, app kills and reboots.
 * @param counts counted number per zikr id for today
 * @param extra counts after the last zikr was finished
 * @param lastRingCount last ring count already credited; -1 = unknown (new ring). Only a ring report changes it:
 *   never a connect, a 0x39 write, a manual edit or a day change.
 * @param lastRingTime when [lastRingCount] was saved (epoch ms)
 * @param needRingWrite the ring must be written with the active zikr's count/target at the next chance
 * @param ringZikrId / ringTarget what the ring was last set up for
 * @param vibrated zikr that already got their target vibration today (round = until the count drops below target)
 */
data class DayState(
    val date: String,
    val counts: Map<Long, Int> = emptyMap(),
    val extra: Int = 0,
    val lastRingCount: Int = -1,
    val needRingWrite: Boolean = true,
    val ringZikrId: Long = -1,
    val ringTarget: Int = 0,
    val lastRingTime: Long = 0,
    val vibrated: Set<Long> = emptySet(),
) {
    fun countOf(id: Long) = counts[id] ?: 0
}

/** [zikrId] null = extra count after the plan was finished. */
data class Credit(val zikrId: Long?, val amount: Int)

data class Outcome(
    val state: DayState,
    val delta: Int,
    val credits: List<Credit>,
    val completed: List<Long>,
    val finishedNow: Boolean,
    /** The report was not believable (too large a jump) and was ignored. */
    val ignored: Boolean = false,
    /** The ring count went down (hand reset or ring restart): the new count itself was credited. */
    val wentDown: Boolean = false,
)

data class RingTask(val zikrId: Long, val current: Int, val target: Int)

object ZikrLogic {
    /** Max counts accepted from one ring report; anything larger is treated as a bad read. */
    const val MAX_DELTA = 100_000

    /** Index of the zikr I am on now (first one not finished), or -1 when all are done. */
    fun activeIndex(plan: List<PlanItem>, s: DayState): Int =
        plan.indexOfFirst { s.countOf(it.id) < it.target }

    fun isFinished(plan: List<PlanItem>, s: DayState) = plan.isNotEmpty() && activeIndex(plan, s) == -1

    /** Adds [delta] counts: fill the active zikr up to its target, the remainder flows into the next ones. */
    fun addCounts(plan: List<PlanItem>, s: DayState, delta: Int): Outcome {
        val counts = s.counts.toMutableMap()
        val credits = mutableListOf<Credit>()
        val completed = mutableListOf<Long>()
        var extra = s.extra
        var left = delta
        while (left > 0) {
            val item = plan.firstOrNull { (counts[it.id] ?: 0) < it.target }
            if (item == null) {
                extra += left; credits += Credit(null, left); left = 0
                break
            }
            val have = counts[item.id] ?: 0
            val take = minOf(item.target - have, left)
            counts[item.id] = have + take
            credits += Credit(item.id, take)
            left -= take
            if (have + take >= item.target) completed += item.id
        }
        val ns = s.copy(counts = counts, extra = extra)
        val finishedNow = completed.isNotEmpty() && isFinished(plan, ns)
        return Outcome(ns, delta, credits, completed, finishedNow)
    }

    /**
     * The ring reported its running count [ringCount]. Credits ONLY (count - lastRingCount); the overflow flows to
     * the next zikr. count < lastRingCount means the ring was reset (by hand or a restart): credit count.
     * Unknown last count (a new ring) counts as one tap. A 0x39 write never changes the ring's count.
     */
    fun onRingCount(plan: List<PlanItem>, s: DayState, ringCount: Int, now: Long = 0): Outcome =
        applyRing(plan, s, ringCount, ringDelta(s, ringCount), now = now)

    data class Delta(val delta: Int, val wentDown: Boolean, val ignored: Boolean)

    /** How many new taps a ring report means (see [onRingCount]). Does not change anything. */
    fun ringDelta(s: DayState, ringCount: Int): Delta {
        val last = s.lastRingCount
        return when {
            last < 0 -> Delta(1, false, false)
            ringCount >= last -> (ringCount - last).let { Delta(it, false, it > MAX_DELTA) }
            else -> Delta(ringCount, true, ringCount > MAX_DELTA)
        }
    }

    /** Takes the ring report as seen and credits [credit] counts to the plan (less than the delta in pay-debt mode). */
    fun applyRing(plan: List<PlanItem>, s: DayState, ringCount: Int, d: Delta, credit: Int = d.delta, now: Long = 0): Outcome {
        val base = s.copy(lastRingCount = ringCount, lastRingTime = now)
        if (d.ignored) return Outcome(base, 0, emptyList(), emptyList(), false, ignored = true, wentDown = d.wentDown)
        val out = addCounts(plan, base, credit.coerceAtLeast(0))
        val needWrite = out.state.needRingWrite || out.completed.isNotEmpty()
        return out.copy(state = out.state.copy(needRingWrite = needWrite), delta = d.delta, wentDown = d.wentDown)
    }

    /**
     * Manual adjust from the phone: set today's count of one zikr. Only the app's count changes;
     * lastRingCount stays, so the next tap still credits (new ring count − last seen ring count).
     */
    fun setCount(plan: List<PlanItem>, s: DayState, zikrId: Long, value: Int): DayState {
        val v = value.coerceIn(0, 1_000_000)
        val target = plan.firstOrNull { it.id == zikrId }?.target ?: Int.MAX_VALUE
        // below target = a new round (may vibrate again on a live tap); at target by hand = no vibration later
        val vib = if (v < target) s.vibrated - zikrId else s.vibrated + zikrId
        return planChanged(plan, s.copy(counts = s.counts + (zikrId to v), vibrated = vib))
    }

    /**
     * 0x3B (count before a long-press reset). Believed only when it comes LIVE (after the connect sync) and
     * matches the last credited count (at most 3 taps newer): then the taps in between are credited and the
     * base becomes 0. Anything else (an old record replayed at connect, a misread) changes nothing; a real reset
     * still shows up as a lower count on the next tap.
     */
    fun onHandReset(plan: List<PlanItem>, s: DayState, countBefore: Int?, live: Boolean, now: Long = 0): Outcome? {
        val last = s.lastRingCount
        if (!live || countBefore == null || last < 0 || countBefore < last || countBefore - last > 3) return null
        val out = onRingCount(plan, s, countBefore, now)
        return out.copy(state = out.state.copy(lastRingCount = 0, lastRingTime = now))
    }

    /** New day: back to zikr 1, all counts 0. The ring count is kept as reference so new taps are counted. */
    fun rollover(s: DayState, newDate: String): DayState =
        DayState(date = newDate, lastRingCount = s.lastRingCount, lastRingTime = s.lastRingTime, needRingWrite = true)

    /** What the ring should show now: current count of the active zikr and its target. */
    fun ringTask(plan: List<PlanItem>, s: DayState): RingTask? {
        if (plan.isEmpty()) return null
        val i = activeIndex(plan, s)
        if (i == -1) return plan.last().let { RingTask(it.id, 0, it.target) }
        val item = plan[i]
        return RingTask(item.id, s.countOf(item.id), item.target)
    }

    /** lastRingCount is NOT changed: the ring keeps its own running count. */
    fun afterRingWrite(s: DayState, t: RingTask): DayState =
        s.copy(needRingWrite = false, ringZikrId = t.zikrId, ringTarget = t.target)

    /** After a plan edit: does the ring need a new task? */
    fun planChanged(plan: List<PlanItem>, s: DayState): DayState {
        val t = ringTask(plan, s) ?: return s
        return if (t.zikrId != s.ringZikrId || t.target != s.ringTarget) s.copy(needRingWrite = true) else s
    }

    // ---- storage helpers ----
    fun encodeIds(ids: Set<Long>): String = ids.sorted().joinToString(",")
    fun decodeIds(s: String): Set<Long> = s.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

    fun encodeCounts(m: Map<Long, Int>): String = m.entries.joinToString(",") { "${it.key}:${it.value}" }

    fun decodeCounts(s: String): Map<Long, Int> = s.split(',').filter { ':' in it }.associate {
        val (k, v) = it.split(':'); k.toLong() to v.toInt()
    }
}
