package com.zikr.ring.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ZikrLogicTest {
    private val plan = listOf(
        PlanItem(1, "Astaghfirullah Lazim", 1000),
        PlanItem(2, "Sallallahu Alaihi Wasallam", 1000),
        PlanItem(3, "Alhamdulillah Ya Hamid", 1000),
    )
    private val fresh = DayState(date = "2026-11-29", lastRingCount = 0, needRingWrite = false)

    private fun counts(s: DayState) = plan.map { s.countOf(it.id) }

    @Test fun count2300FromStartGives1000_1000_300() {
        val out = ZikrLogic.onRingCount(plan, fresh, 2300)
        assertEquals(listOf(1000, 1000, 300), counts(out.state))
        assertEquals(listOf(1L, 2L), out.completed)
        assertEquals(2, ZikrLogic.activeIndex(plan, out.state))
        assertTrue(out.state.needRingWrite)
        assertEquals(RingTask(3, 2300, 3000), ZikrLogic.ringTask(plan, out.state, out.state.lastRingCount)) // ring count 2300, 700 left
        assertFalse(out.finishedNow)
    }

    @Test fun count999StaysOnFirst() {
        val out = ZikrLogic.onRingCount(plan, fresh, 999)
        assertEquals(listOf(999, 0, 0), counts(out.state))
        assertTrue(out.completed.isEmpty())
        assertFalse(out.state.needRingWrite)
        assertEquals(0, ZikrLogic.activeIndex(plan, out.state))
    }

    @Test fun countExactly1000MovesToSecondWithZero() {
        val out = ZikrLogic.onRingCount(plan, fresh, 1000)
        assertEquals(listOf(1000, 0, 0), counts(out.state))
        assertEquals(listOf(1L), out.completed)
        assertEquals(RingTask(2, 1000, 2000), ZikrLogic.ringTask(plan, out.state, out.state.lastRingCount))
        val written = ZikrLogic.afterRingWrite(plan, out.state, ZikrLogic.ringTask(plan, out.state, out.state.lastRingCount)!!)
        assertEquals(1000, written.lastRingCount) // a 0x39 write never moves lastRingCount
        assertFalse(written.needRingWrite)
        // the ring keeps its own count: next tap 1001 is the first of zikr 2
        val next = ZikrLogic.onRingCount(plan, written, 1001)
        assertEquals(listOf(1000, 1, 0), counts(next.state))
    }

    @Test fun ringKeepsCountingAfterWrite() {
        val out = ZikrLogic.onRingCount(plan, fresh, 1000)
        val written = ZikrLogic.afterRingWrite(plan, out.state, ZikrLogic.ringTask(plan, out.state, out.state.lastRingCount)!!)
        var n = ZikrLogic.onRingCount(plan, written, 1001)
        for (c in 1002..1005) n = ZikrLogic.onRingCount(plan, n.state, c)
        // switching zikr did not credit the old 1000 again
        assertEquals(listOf(1000, 5, 0), counts(n.state))
    }

    @Test fun writtenRemainderNeverChangesTheBase() {
        val out = ZikrLogic.onRingCount(plan, fresh, 2300)
        val written = ZikrLogic.afterRingWrite(plan, out.state, ZikrLogic.ringTask(plan, out.state, out.state.lastRingCount)!!)
        assertEquals(2300, written.lastRingCount)
        val next = ZikrLogic.onRingCount(plan, written, 2301)
        assertEquals(listOf(1000, 1000, 301), counts(next.state))
    }

    @Test fun ruleCountMinusLastElseConfirmedResetCreditsCount() {
        var s = fresh.copy(lastRingCount = 50)
        s = ZikrLogic.onRingCount(plan, s, 53).state
        assertEquals(listOf(3, 0, 0), counts(s))
        s = ZikrLogic.onRingCount(plan, s, 2).state // lower: not trusted yet
        assertEquals(listOf(3, 0, 0), counts(s))
        assertEquals(53, s.lastRingCount)
        assertEquals(2, s.pendingLow)
        s = ZikrLogic.onRingCount(plan, s, 3).state // continues from 2: reset confirmed, credit 3
        assertEquals(listOf(6, 0, 0), counts(s))
        assertEquals(3, s.lastRingCount)
    }

    @Test fun strayLowReadingIsDroppedWhenTheNextOneIsHigher() {
        var s = fresh.copy(lastRingCount = 300)
        s = ZikrLogic.onRingCount(plan, s, 0).state
        s = ZikrLogic.onRingCount(plan, s, 384).state
        assertEquals(listOf(84, 0, 0), counts(s))
        assertEquals(-1, s.pendingLow)
    }

    @Test fun oldRecordIsIgnored() {
        val s = fresh.copy(lastRingCount = 300, lastRingTs = 1_796_342_700)
        val r = ZikrLogic.read(s, 10, ts = 1_796_342_500, nowSec = 1_796_342_800)
        assertEquals(ZikrLogic.Kind.Stale, r.kind)
        assertEquals(300, r.base)
    }

    @Test fun rolloverKeepsSavedRingCount() {
        val s = fresh.copy(lastRingCount = 700, lastRingTime = 123, vibrated = setOf(1L))
        val r = ZikrLogic.rollover(s, "2026-11-30")
        assertEquals(700, r.lastRingCount)
        assertEquals(123, r.lastRingTime)
        assertTrue(r.vibrated.isEmpty())
    }

    @Test fun liveTapsOneByOne() {
        var s = fresh
        for (c in 1..1000) s = ZikrLogic.onRingCount(plan, s, c).state
        assertEquals(listOf(1000, 0, 0), counts(s))
    }

    @Test fun offlineCountsFromMiddleOfSecondZikr() {
        // on zikr 2 at 400, ring kept counting alone to 2300
        val s = fresh.copy(counts = mapOf(1L to 1000, 2L to 400), lastRingCount = 400)
        val out = ZikrLogic.onRingCount(plan, s, 2300)
        assertEquals(listOf(1000, 1000, 1000), counts(out.state))
        assertEquals(300, out.state.extra)
        assertTrue(out.finishedNow)
        assertTrue(ZikrLogic.isFinished(plan, out.state))
    }

    @Test fun liveHandResetFrameMovesBaseToZero() {
        val s = fresh.copy(counts = mapOf(1L to 400), lastRingCount = 400)
        val reset = ZikrLogic.onHandReset(plan, s, 401, live = true)!!
        assertEquals(listOf(401, 0, 0), counts(reset.state))
        assertEquals(0, reset.state.lastRingCount)
        val next = ZikrLogic.onRingCount(plan, reset.state, 3)
        assertEquals(listOf(404, 0, 0), counts(next.state))
    }

    @Test fun oldOrOddHandResetFrameChangesNothing() {
        val s = fresh.copy(counts = mapOf(1L to 400), lastRingCount = 400)
        assertEquals(null, ZikrLogic.onHandReset(plan, s, 400, live = false)) // during connect sync
        assertEquals(null, ZikrLogic.onHandReset(plan, s, 150, live = true)) // not the last count
        assertEquals(null, ZikrLogic.onHandReset(plan, s, null, live = true))
    }

    @Test fun lowerCountWithoutResetEventIsNewCounts() {
        val s = fresh.copy(counts = mapOf(1L to 400), lastRingCount = 400)
        val low = ZikrLogic.onRingCount(plan, s, 5)
        assertEquals(listOf(400, 0, 0), counts(low.state))
        val out = ZikrLogic.onRingCount(plan, low.state, 6)
        assertEquals(listOf(406, 0, 0), counts(out.state))
    }

    @Test fun unknownRingCountCountsOneTap() {
        val s = DayState(date = "2026-11-29")
        val out = ZikrLogic.onRingCount(plan, s, 57)
        assertEquals(listOf(1, 0, 0), counts(out.state))
        assertEquals(57, out.state.lastRingCount)
    }

    @Test fun absurdDeltaIsIgnored() {
        val out = ZikrLogic.onRingCount(plan, fresh, 5_000_000)
        assertEquals(listOf(0, 0, 0), counts(out.state))
        assertEquals(0, out.state.lastRingCount) // a misread never moves the saved count
        assertTrue(out.ignored)
    }

    @Test fun dayRollover() {
        val s = fresh.copy(counts = mapOf(1L to 1000, 2L to 400), lastRingCount = 400, ringZikrId = 2, ringTarget = 1000)
        val r = ZikrLogic.rollover(s, "2026-11-30")
        assertEquals("2026-11-30", r.date)
        assertEquals(listOf(0, 0, 0), counts(r))
        assertEquals(0, ZikrLogic.activeIndex(plan, r))
        assertTrue(r.needRingWrite)
        assertEquals(RingTask(1, 400, 1400), ZikrLogic.ringTask(plan, r, r.lastRingCount))
        // ring not reachable at midnight: kept counting 400 -> 520 after midnight, only 120 are today's
        val out = ZikrLogic.onRingCount(plan, r, 520)
        assertEquals(listOf(120, 0, 0), counts(out.state))
    }

    @Test fun dhakaMidnight() {
        // 2026-11-29 17:59:59Z = 23:59:59 in Dhaka (UTC+6)
        assertEquals("2026-11-29", today(Instant.parse("2026-11-29T17:59:59Z")))
        assertEquals("2026-11-30", today(Instant.parse("2026-11-29T18:00:00Z")))
    }

    @Test fun planEditNeedsRingWrite() {
        val s = ZikrLogic.afterRingWrite(plan, fresh, RingTask(1, 0, 1000))
        assertFalse(ZikrLogic.planChanged(plan, s).needRingWrite)
        val edited = listOf(PlanItem(1, "A", 500)) + plan.drop(1)
        assertTrue(ZikrLogic.planChanged(edited, s).needRingWrite)
    }

    @Test fun countsEncodeRoundTrip() {
        val m = mapOf(1L to 1000, 22L to 5)
        assertEquals(m, ZikrLogic.decodeCounts(ZikrLogic.encodeCounts(m)))
        assertEquals(emptyMap<Long, Int>(), ZikrLogic.decodeCounts(""))
    }

    @Test fun manualSetAndResetKeepRingOffset() {
        // Allahu at 50 (ring at 50), user sets it to 0
        var s = fresh.copy(counts = mapOf(1L to 50), lastRingCount = 50)
        s = ZikrLogic.setCount(plan, s, 1, 0)
        assertEquals(0, s.countOf(1))
        assertEquals(50, s.lastRingCount) // the ring is not reset
        // the ring keeps counting from 50: next tap 51 credits 1
        s = ZikrLogic.onRingCount(plan, s, 51).state
        assertEquals(1, s.countOf(1))
        // set exactly 300
        s = ZikrLogic.setCount(plan, s, 1, 300)
        s = ZikrLogic.onRingCount(plan, s, 53).state
        assertEquals(302, s.countOf(1))
    }

    @Test fun manualSetToTargetSwitchesZikr() {
        val s = ZikrLogic.afterRingWrite(plan, fresh, RingTask(1, 0, 1000))
        val n = ZikrLogic.setCount(plan, s, 1, 1000)
        assertEquals(1, ZikrLogic.activeIndex(plan, n))
        assertTrue(n.needRingWrite)
    }

    @Test fun payModeCreditsOnlyTheRest() {
        val s = fresh.copy(lastRingCount = 100)
        val d = ZikrLogic.read(s, 110)
        assertEquals(10, d.credit)
        val out = ZikrLogic.applyRing(plan, s, d, credit = 4) // 6 went to debt
        assertEquals(4, out.state.countOf(1))
        assertEquals(110, out.state.lastRingCount)
    }
}
