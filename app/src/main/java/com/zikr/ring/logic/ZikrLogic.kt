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
 * @param lastRingZikr the active zikr when [lastRingCount] was saved
 * @param lastRingTs the ring's own timestamp (0x33, epoch seconds) of that reading; 0 = unknown
 * @param playing the zikr chosen with Play (-1 = none: plan order). Counts go to it until its target; then the
 *   first unfinished zikr in plan order continues.
 * @param pendingLow a reading lower than [lastRingCount] that is not trusted yet (-1 = none). It becomes a
 *   reset only when the next reading continues from it; it never moves [lastRingCount] by itself.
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
    /** What the last quick add / Complete credited, for "Undo last" (empty = nothing to undo). */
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
    /** Max counts accepted from one ring report; anything larger is treated as a bad read. */
    const val MAX_DELTA = 100_000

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
        return s.copy(playing = zikrId, needRingWrite = true)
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

    /** How a ring reading is taken. Only [New], [FirstEver] and [ResetConfirmed] credit anything. */
    enum class Kind { New, Same, FirstEver, Stale, LowPending, ResetConfirmed, TooBig }

    /** [credit] = counts to credit; [base] = the new lastRingCount (unchanged unless the reading is trusted). */
    data class Reading(val kind: Kind, val credit: Int, val base: Int, val pendingLow: Int, val ringNow: Int, val last: Int) {
        val moved get() = kind == Kind.New || kind == Kind.FirstEver || kind == Kind.ResetConfirmed
    }

    /**
     * Classifies the ring reading [count] (with the ring's timestamp [ts], 0 = unknown) against the saved
     * lastRingCount. Rules:
     * - count ≥ last: credit (count − last). A jump above [MAX_DELTA] is a misread: nothing changes.
     * - count < last with an OLD ring timestamp (older than the last reading, or more than 2 minutes before
     *   [nowSec]): an old record the ring replays (history at connect). Ignored; the base stays.
     * - count < last otherwise: maybe a hand reset, maybe a stray frame. Kept as [DayState.pendingLow] only;
     *   the base does not move. The next reading decides: it continues from the low value (1..3 more) →
     *   reset confirmed, credit that reading; it is ≥ last → the low value was not a reset. [canConfirm] is
     *   false for readings in a fast burst (a replay of old records): those never confirm a reset.
     * - unknown last (new ring): counts as one tap.
     */
    fun read(s: DayState, count: Int, ts: Long = 0, nowSec: Long = 0, canConfirm: Boolean = true): Reading {
        val last = s.lastRingCount
        fun r(kind: Kind, credit: Int, base: Int, pending: Int = -1) = Reading(kind, credit, base, pending, count, last)
        if (last < 0) return r(Kind.FirstEver, 1, count)
        if (count >= last) {
            val d = count - last
            return when {
                d > MAX_DELTA -> r(Kind.TooBig, 0, last, s.pendingLow)
                d == 0 -> r(Kind.Same, 0, last)
                else -> r(Kind.New, d, count)
            }
        }
        if (isOld(s, ts, nowSec)) return r(Kind.Stale, 0, last, s.pendingLow)
        val p = s.pendingLow
        if (canConfirm && p in 0 until count && count - p <= LIVE_MAX) return r(Kind.ResetConfirmed, count, count)
        return r(Kind.LowPending, 0, last, count)
    }

    /** The reading carries a ring timestamp older than the last reading or than 2 minutes ago. */
    fun isOld(s: DayState, ts: Long, nowSec: Long) =
        ts > 0 && ((s.lastRingTs > 0 && ts < s.lastRingTs) || (nowSec > 0 && nowSec - ts > OLD_SECONDS))

    const val OLD_SECONDS = 120L

    /** Most taps one live notification can carry (two or three can arrive together). */
    const val LIVE_MAX = 3

    /** Convenience for tests and simple callers: read and credit everything. */
    fun onRingCount(plan: List<PlanItem>, s: DayState, ringCount: Int, now: Long = 0, ts: Long = 0): Outcome =
        applyRing(plan, s, read(s, ringCount, ts, now / 1000), now = now, ts = ts)

    /** Applies a reading: moves the base only when trusted, credits [credit] (less than the reading in pay mode). */
    fun applyRing(plan: List<PlanItem>, s: DayState, r: Reading, credit: Int = r.credit, now: Long = 0, ts: Long = 0): Outcome {
        val base = if (r.moved || r.kind == Kind.Same) {
            s.copy(lastRingCount = r.base, lastRingTime = now, lastRingTs = maxOf(ts, s.lastRingTs), pendingLow = -1,
                lastRingZikr = plan.getOrNull(activeIndex(plan, s))?.id ?: s.lastRingZikr)
        } else s.copy(pendingLow = r.pendingLow)
        if (!r.moved) return Outcome(base, 0, emptyList(), emptyList(), false, ignored = r.kind == Kind.TooBig, wentDown = r.kind == Kind.LowPending)
        val out = addCounts(plan, base, credit.coerceAtLeast(0))
        val needWrite = out.state.needRingWrite || out.completed.isNotEmpty()
        return out.copy(state = out.state.copy(needRingWrite = needWrite), delta = r.credit, wentDown = r.kind == Kind.ResetConfirmed)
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
        return out.copy(state = out.state.copy(lastRingCount = 0, lastRingTime = now, pendingLow = -1))
    }

    /** New day: back to zikr 1, all counts 0. The ring count is kept as reference so new taps are counted. */
    fun rollover(s: DayState, newDate: String): DayState =
        DayState(date = newDate, lastRingCount = s.lastRingCount, lastRingTime = s.lastRingTime, needRingWrite = true,
            lastRingZikr = s.lastRingZikr, lastRingTs = s.lastRingTs, pendingLow = s.pendingLow)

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

    /**
     * Quick add (+1/+10/+100 or Complete) by hand: [amount] is credited like ring counts (active zikr first, the
     * rest flows on), but lastRingCount is never touched. The credits are kept for "Undo last".
     */
    fun quickAdd(plan: List<PlanItem>, s: DayState, amount: Int): Outcome {
        val out = addCounts(plan, s, amount.coerceIn(0, MAX_DELTA))
        val ns = out.state.copy(vibrated = out.state.vibrated + out.completed, undo = out.credits)
        return out.copy(state = planChanged(plan, ns))
    }

    /** Remaining of the active zikr's daily target (what Complete adds); 0 when all are done. */
    fun remaining(plan: List<PlanItem>, s: DayState): Int =
        plan.getOrNull(activeIndex(plan, s))?.let { (it.target - s.countOf(it.id)).coerceAtLeast(0) } ?: 0

    /** Takes back the last quick add exactly. */
    fun undoQuick(plan: List<PlanItem>, s: DayState): DayState {
        if (s.undo.isEmpty()) return s
        val counts = s.counts.toMutableMap()
        var extra = s.extra
        var vib = s.vibrated
        for (c in s.undo) {
            if (c.zikrId == null) extra = (extra - c.amount).coerceAtLeast(0)
            else {
                val v = ((counts[c.zikrId] ?: 0) - c.amount).coerceAtLeast(0)
                counts[c.zikrId] = v
                if (v < (plan.firstOrNull { it.id == c.zikrId }?.target ?: 0)) vib = vib - c.zikrId
            }
        }
        return planChanged(plan, s.copy(counts = counts, extra = extra, vibrated = vib, undo = emptyList()))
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
