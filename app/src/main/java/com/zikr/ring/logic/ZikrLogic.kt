package com.zikr.ring.logic

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Pure distribution logic. No Android code here, so it is unit-tested on the JVM. */

val DHAKA: ZoneId = ZoneId.of("Asia/Dhaka")

fun today(now: Instant = Instant.now()): String = LocalDate.ofInstant(now, DHAKA).toString()

data class PlanItem(val id: Long, val name: String, val target: Int)

/**
 * Today's state.
 * @param counts counted number per zikr id for today
 * @param extra counts after the last zikr was finished
 * @param lastRingCount last count the ring reported (or we wrote); -1 = unknown
 * @param needRingWrite the ring must be written with the active zikr's count/target at the next chance
 * @param ringZikrId / ringTarget what the ring was last set up for
 */
data class DayState(
    val date: String,
    val counts: Map<Long, Int> = emptyMap(),
    val extra: Int = 0,
    val lastRingCount: Int = -1,
    val needRingWrite: Boolean = true,
    val ringZikrId: Long = -1,
    val ringTarget: Int = 0,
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
     * The ring reported its running count [ringCount].
     * The difference to the last known count is distributed. A lower count means the ring was reset
     * (by hand or reboot), so the whole count is new. Unknown last count (first ever) counts as one tap.
     */
    fun onRingCount(plan: List<PlanItem>, s: DayState, ringCount: Int): Outcome {
        val delta = when {
            s.lastRingCount < 0 -> 1
            ringCount >= s.lastRingCount -> ringCount - s.lastRingCount
            else -> ringCount
        }
        if (delta > MAX_DELTA) return Outcome(s.copy(lastRingCount = ringCount), 0, emptyList(), emptyList(), false, ignored = true)
        val out = addCounts(plan, s, delta)
        val needWrite = out.state.needRingWrite || out.completed.isNotEmpty()
        return out.copy(state = out.state.copy(lastRingCount = ringCount, needRingWrite = needWrite))
    }

    /** Ring long-press reset: credit the count before reset, then the ring is at 0. We do not rewrite the ring. */
    fun onHandReset(plan: List<PlanItem>, s: DayState, countBefore: Int?): Outcome {
        val out = if (countBefore != null && s.lastRingCount >= 0 && countBefore >= s.lastRingCount)
            onRingCount(plan, s, countBefore)
        else Outcome(s, 0, emptyList(), emptyList(), false)
        return out.copy(state = out.state.copy(lastRingCount = 0))
    }

    /** New day: back to zikr 1, all counts 0. The ring count is kept as reference so new taps are counted. */
    fun rollover(s: DayState, newDate: String): DayState =
        DayState(date = newDate, lastRingCount = s.lastRingCount, needRingWrite = true)

    /** What the ring should show now: current count of the active zikr and its target. */
    fun ringTask(plan: List<PlanItem>, s: DayState): RingTask? {
        if (plan.isEmpty()) return null
        val i = activeIndex(plan, s)
        if (i == -1) return plan.last().let { RingTask(it.id, 0, it.target) }
        val item = plan[i]
        return RingTask(item.id, s.countOf(item.id), item.target)
    }

    fun afterRingWrite(s: DayState, t: RingTask): DayState =
        s.copy(lastRingCount = t.current, needRingWrite = false, ringZikrId = t.zikrId, ringTarget = t.target)

    /** After a plan edit: does the ring need a new task? */
    fun planChanged(plan: List<PlanItem>, s: DayState): DayState {
        val t = ringTask(plan, s) ?: return s
        return if (t.zikrId != s.ringZikrId || t.target != s.ringTarget) s.copy(needRingWrite = true) else s
    }

    // ---- storage helpers ----
    fun encodeCounts(m: Map<Long, Int>): String = m.entries.joinToString(",") { "${it.key}:${it.value}" }

    fun decodeCounts(s: String): Map<Long, Int> = s.split(',').filter { ':' in it }.associate {
        val (k, v) = it.split(':'); k.toLong() to v.toInt()
    }
}
