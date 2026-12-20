package com.zikr.ring.logic

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Pure distribution logic. No Android code here, so it is unit-tested on the JVM. */

val DHAKA: ZoneId = ZoneId.of("Asia/Dhaka")

fun today(now: Instant = Instant.now()): String = LocalDate.ofInstant(now, DHAKA).toString()

data class PlanItem(val id: Long, val name: String, val target: Int, val arabic: String = "") {
    /** Arabic script: what the user typed, else the built-in text for a known name, else "". */
    val arabicText: String get() = arabic.ifBlank { ArabicNames.guess(name) }
}

/**
 * Today's state. Saved in Room after every change, so it survives disconnects, app kills and reboots.
 * @param counts counted number per zikr id for today
 * @param extra counts after the last zikr was finished
 * @param lastRingCount last ring count already credited; -1 = unknown (new ring / fresh start: the next reading is
 *   the baseline). Only a ring reading (or a 0x3C with count 0) changes it: never a connect, a 0x39 write, a
 *   manual edit or a day change. See [Counter].
 * @param lastRingTime when [lastRingCount] was saved (epoch ms)
 * @param needRingWrite the ring must be written with the active zikr's count/target at the next chance
 * @param ringZikrId / ringTarget what the ring was last set up for
 * @param vibrated zikr that already got their target vibration today (round = until the count drops below target)
 * @param lastRingZikr / lastRingTs / pendingLow no longer used (kept for old saved rows)
 * @param playing the zikr chosen with Play (-1 = none: plan order). Counts go to it until its target; then the
 *   first unfinished zikr in plan order continues.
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
    val lastRingZikr: Long = -1,
    val lastRingTs: Long = 0,
    val pendingLow: Int = -1,
    val playing: Long = -1,
    /** Undo of the last Set 0 / Set complete / typed number: (zikr, its count before). Empty = nothing to undo. */
    val undo: List<Credit> = emptyList(),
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

    /** Index of the zikr I am on now: the one chosen with Play if it is not finished, else the first one not finished; -1 = all done. */
    fun activeIndex(plan: List<PlanItem>, s: DayState): Int = activeIndex(plan, s.counts, s.playing)

    private fun activeIndex(plan: List<PlanItem>, counts: Map<Long, Int>, playing: Long): Int {
        val p = plan.indexOfFirst { it.id == playing }
        if (p >= 0 && (counts[playing] ?: 0) < plan[p].target) return p
        return plan.indexOfFirst { (counts[it.id] ?: 0) < it.target }
    }

    /** Play: recite [zikrId] now. Its count is kept; when it reaches its target, plan order continues. */
    fun play(plan: List<PlanItem>, s: DayState, zikrId: Long): DayState {
        val z = plan.firstOrNull { it.id == zikrId } ?: return s
        if (s.countOf(z.id) >= z.target) return s
        return s.copy(playing = zikrId)
    }

    fun isFinished(plan: List<PlanItem>, s: DayState) = plan.isNotEmpty() && activeIndex(plan, s) == -1

    /** Adds [delta] counts: fill the active zikr up to its target, the remainder flows into the next ones. */
    fun addCounts(plan: List<PlanItem>, s: DayState, delta: Int): Outcome {
        val counts = s.counts.toMutableMap()
        val credits = mutableListOf<Credit>()
        val completed = mutableListOf<Long>()
        var extra = s.extra
        var playing = s.playing
        var left = delta
        while (left > 0) {
            val item = plan.getOrNull(activeIndex(plan, counts, playing))
            if (item == null) {
                extra += left; credits += Credit(null, left); left = 0
                break
            }
            val have = counts[item.id] ?: 0
            val take = minOf(item.target - have, left)
            counts[item.id] = have + take
            credits += Credit(item.id, take)
            left -= take
            if (have + take >= item.target) { completed += item.id; if (item.id == playing) playing = -1 }
        }
        val ns = s.copy(counts = counts, extra = extra, playing = playing)
        val finishedNow = completed.isNotEmpty() && isFinished(plan, ns)
        return Outcome(ns, delta, credits, completed, finishedNow)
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
        val playing = if (zikrId == s.playing && v >= target) -1 else s.playing
        return planChanged(plan, s.copy(counts = s.counts + (zikrId to v), vibrated = vib, playing = playing))
    }

    /** New day: back to zikr 1, all counts 0. The ring count is kept as reference so new taps are counted. */
    fun rollover(s: DayState, newDate: String): DayState =
        DayState(date = newDate, lastRingCount = s.lastRingCount, lastRingTime = s.lastRingTime, needRingWrite = s.needRingWrite,
            ringZikrId = s.ringZikrId, ringTarget = s.ringTarget)

    /**
     * What to write to the ring (0x39). currentCount is [ringNow], the ring's latest REAL reading in this
     * connection (never the app's count, never the saved count): the ring adopts this number, so writing
     * anything else changes the ring's count. target = ringNow + what is left of the active zikr.
     */
    fun ringTask(plan: List<PlanItem>, s: DayState, ringNow: Int): RingTask? {
        if (plan.isEmpty() || ringNow < 0) return null
        val i = activeIndex(plan, s)
        if (i == -1) return plan.last().let { RingTask(it.id, ringNow, ringNow) }
        val item = plan[i]
        return RingTask(item.id, ringNow, ringNow + (item.target - s.countOf(item.id)).coerceAtLeast(0))
    }

    /** The zikr the ring should be set up for (the active one, or the last when all are done) and its daily target. */
    private fun ringZikr(plan: List<PlanItem>, s: DayState): PlanItem? =
        plan.getOrNull(activeIndex(plan, s)) ?: plan.lastOrNull()

    /** lastRingCount is NOT changed by a write. Remembers which zikr (and daily target) the ring is set up for. */
    fun afterRingWrite(plan: List<PlanItem>, s: DayState, t: RingTask): DayState =
        s.copy(needRingWrite = false, ringZikrId = t.zikrId, ringTarget = plan.firstOrNull { it.id == t.zikrId }?.target ?: 0)

    /** After a plan edit or a count change: the ring needs a new task only when the active zikr (or its target) changed. */
    fun planChanged(plan: List<PlanItem>, s: DayState): DayState {
        val z = ringZikr(plan, s) ?: return s
        return if (z.id != s.ringZikrId || z.target != s.ringTarget) s.copy(needRingWrite = true) else s
    }

    fun encodeCredits(l: List<Credit>): String = l.joinToString(",") { "${it.zikrId ?: "x"}:${it.amount}" }
    fun decodeCredits(s: String): List<Credit> = s.split(',').filter { ':' in it }.mapNotNull {
        val (k, v) = it.split(':'); v.toIntOrNull()?.let { a -> Credit(k.toLongOrNull(), a) }
    }

    // ---- storage helpers ----
    fun encodeIds(ids: Set<Long>): String = ids.sorted().joinToString(",")
    fun decodeIds(s: String): Set<Long> = s.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

    fun encodeCounts(m: Map<Long, Int>): String = m.entries.joinToString(",") { "${it.key}:${it.value}" }

    fun decodeCounts(s: String): Map<Long, Int> = s.split(',').filter { ':' in it }.associate {
        val (k, v) = it.split(':'); k.toLong() to v.toInt()
    }
}
