package com.zikr.ring.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A fake ring that behaves like the real one in the logs: it counts every tap itself, sends its count (0x33) on
 * every tap while connected and once right after a connect, ADOPTS the currentCount of every 0x39, and answers
 * every 0x39 with a 0x3B about 30 ms later (optionally a 0x3C too). A hand reset sends 0x3B then 0x3C(0).
 * "Restart" rebuilds the core from the saved Room row, like a force-closed app.
 */
class FakeRing(private val plan: List<PlanItem>, start: DayState = DayState(date = "2026-12-09", lastRingCount = 0)) {
    /** The ring is already set up for the first zikr (as after any earlier session). */
    private val day = start.copy(ringZikrId = plan[0].id, ringTarget = plan[0].target, needRingWrite = false)
    var nowMs = 1_796_342_400_000L
    var ringCount = day.lastRingCount.coerceAtLeast(0)
    var connected = false
    /** The ring also sends a 0x3C (with its current count) after a 0x39. */
    var replies3C = true
    var core = newCore(day)
    val effects = mutableListOf<Effect>()

    private fun newCore(day: DayState) = RingCore { nowMs }.also { it.load(plan, day) }

    val vibrations get() = effects.filterIsInstance<Effect.Vibrate>()
    val tasks get() = effects.filterIsInstance<Effect.Task>()
    val logs get() = effects.filterIsInstance<Effect.Log>().map { it.text }
    val total get() = core.day.counts.values.sum() + core.day.extra
    fun count(id: Long) = core.day.countOf(id)

    fun take(fx: List<Effect>) {
        effects += fx
        if (!connected) return
        fx.filterIsInstance<Effect.Task>().forEach { t ->
            ringCount = t.task.current // the ring adopts it
            nowMs += 30
            take(core.handResetBefore(ringCount)) // the ring's reply to every 0x39
            if (replies3C) take(core.handResetAfter(0))
        }
    }

    fun tap(n: Int = 1) = repeat(n) {
        nowMs += 1000
        ringCount++
        if (connected) take(core.ringCount(ringCount))
    }

    /** Long-press reset on the ring. */
    fun handReset() {
        nowMs += 10_000
        val before = ringCount
        ringCount = 0
        if (connected) { take(core.handResetBefore(before)); take(core.handResetAfter(0)) }
    }

    fun connect() {
        connected = true
        nowMs += 2000
        take(core.connected())
        nowMs += 50
        take(core.ringCount(ringCount)) // the ring's count right after connect
    }

    fun disconnect() { connected = false; core.disconnected(); nowMs += 60_000 }

    fun restartApp() {
        val saved = core.day.toRow()
        core = newCore(saved.toState())
        if (connected) { connected = false; connect() }
    }
}

class RingCoreTest {
    private val plan = listOf(
        PlanItem(1, "Durood", 100),
        PlanItem(2, "Alhamdulillah", 200),
        PlanItem(3, "Allahu", 200),
        PlanItem(4, "La ilaha illallah", 1000),
    )
    private val one = listOf(PlanItem(1, "Astaghfirullah", 1000), PlanItem(2, "Durood", 1000))

    // ---- the five cases asked for ----

    @Test fun thirtyOnlineTwentyOfflineReconnectIs50Not80() {
        val r = FakeRing(one)
        r.connect(); r.tap(30)
        r.disconnect(); r.tap(20) // ring shows 50
        r.connect()
        assertEquals(50, r.count(1))
        assertEquals(50, r.core.day.lastRingCount)
        assertTrue(r.vibrations.isEmpty())
        assertTrue(r.logs.any { it.startsWith("R=50 last=30 delta=20 credited=20 reason=connect") })
    }

    @Test fun fiveReconnectsWithNoTapsChangeNothing() {
        val r = FakeRing(one)
        r.connect(); r.tap(200)
        repeat(5) { r.disconnect(); r.connect() }
        assertEquals(200, r.total)
        assertEquals(200, r.core.day.lastRingCount)
        assertTrue(r.vibrations.isEmpty())
        assertTrue(r.tasks.isEmpty()) // nothing changed, so the ring is never written
    }

    @Test fun aTaskWriteAnsweredBy3BIsNoReset() {
        // the bug in the 9 Dec log: 0x39 -> 0x3B 30 ms later -> "saved count is now 0" -> the next tap credited everything again
        val r = FakeRing(plan)
        r.connect(); r.tap(99)
        r.tap() // Durood 100/100: the active zikr changes -> one 0x39, answered by 0x3B (and 0x3C)
        assertEquals(1, r.tasks.size)
        assertEquals(RingTask(2, 100, 300), r.tasks.single().task)
        assertEquals(100, r.core.day.lastRingCount)
        r.tap()
        assertEquals(listOf(100, 1, 0, 0), plan.map { r.count(it.id) })
        // and a 0x3B well after the 0x39 is no reset either
        r.nowMs += 60_000
        r.take(r.core.handResetBefore(101))
        r.tap()
        assertEquals(listOf(100, 2, 0, 0), plan.map { r.count(it.id) })
        assertEquals(102, r.core.day.lastRingCount)
    }

    @Test fun x3BThen3CWithZeroIsARealReset() {
        val r = FakeRing(one)
        r.connect(); r.tap(40)
        r.handReset() // 0x3B(40), then 0x3C(0)
        assertEquals(0, r.core.day.lastRingCount)
        r.tap(5)
        assertEquals(45, r.count(1))
        assertEquals(5, r.core.day.lastRingCount)
    }

    @Test fun saved3300RingReads60Credits60Baseline60() {
        val r = FakeRing(one, DayState(date = "2026-12-09", counts = mapOf(1L to 500), lastRingCount = 3300))
        r.ringCount = 60 // reset by hand while away, then 60 taps
        r.connect()
        assertEquals(560, r.count(1))
        assertEquals(60, r.core.day.lastRingCount)
        assertTrue(r.tasks.none { it.task.current == 3300 })
        assertEquals(60, r.ringCount)
        assertTrue(r.logs.any { it.startsWith("R=60 last=3300 delta=-3240 credited=60 reason=reset") })
        r.tap()
        assertEquals(561, r.count(1))
    }

    // ---- more ----

    @Test fun forceCloseAndReopenKeepsTheTotal() {
        val r = FakeRing(one)
        r.connect(); r.tap(200)
        r.restartApp()
        assertEquals(200, r.total)
        r.disconnect(); r.tap(150); r.restartApp(); r.connect()
        assertEquals(350, r.total)
        r.tap()
        assertEquals(351, r.total)
    }

    @Test fun tapsNeverWriteTheRingOnlyZikrChangesDo() {
        val r = FakeRing(plan)
        r.connect()
        r.tap(99)
        assertTrue(r.tasks.isEmpty())
        r.tap() // Durood done -> Alhamdulillah
        r.tap(150)
        assertEquals(1, r.tasks.size)
        r.tap(50) // Alhamdulillah done -> Allahu
        assertEquals(2, r.tasks.size)
        assertTrue(r.tasks.all { it.task.current == r.core.day.lastRingCount || it.task.current <= r.ringCount })
    }

    @Test fun connectNeverWritesUnlessAChangeIsWaiting() {
        val r = FakeRing(one)
        r.connect(); r.tap(10)
        r.disconnect(); r.connect()
        assertTrue(r.tasks.isEmpty())
        // Play while offline: written once, after the ring's first reading, with that reading
        r.disconnect(); r.tap(3)
        r.take(r.core.play(2))
        assertTrue(r.tasks.isEmpty())
        r.connect()
        assertEquals(listOf(RingTask(2, 13, 1010)), r.tasks.map { it.task }) // the 3 offline taps went to the played zikr
    }

    @Test fun liveTapReachingTargetVibratesOnce() {
        val r = FakeRing(plan)
        r.connect()
        r.tap(99); assertTrue(r.vibrations.isEmpty())
        r.tap(); assertEquals(1, r.vibrations.size)
        r.tap(199); assertEquals(1, r.vibrations.size)
        r.tap(); assertEquals(2, r.vibrations.size)
    }

    @Test fun offlineCompletionNeverVibrates() {
        val r = FakeRing(plan)
        r.connect()
        r.disconnect(); r.tap(500)
        r.connect()
        assertEquals(listOf(100, 200, 200, 0), plan.map { r.count(it.id) })
        assertTrue(r.vibrations.isEmpty())
        assertEquals(RingTask(4, 500, 1500), r.tasks.last().task) // current = the ring's own count
    }

    @Test fun aJumpWhileConnectedNeverVibrates() {
        val r = FakeRing(plan)
        r.connect(); r.tap(98)
        r.ringCount += 5 // two counts in one notification and more
        r.take(r.core.ringCount(r.ringCount))
        assertEquals(103, r.total)
        assertTrue(r.vibrations.isEmpty())
    }

    @Test fun manualEditsNeverMoveTheSavedCountOrWriteTheAppCount() {
        val r = FakeRing(one)
        r.connect(); r.tap(50)
        r.take(r.core.setCount(1, 999, "Typed"))
        assertEquals(50, r.core.day.lastRingCount)
        r.take(r.core.setCount(1, 1000, "Typed")) // complete by hand -> zikr changes -> 0x39 with the ring's reading
        assertEquals(RingTask(2, 50, 1050), r.tasks.single().task)
        assertEquals(50, r.ringCount)
        assertTrue(r.vibrations.isEmpty())
        r.tap()
        assertEquals(1, r.count(2))
    }

    @Test fun dayRolloverKeepsTheSavedCount() {
        val r = FakeRing(one)
        r.connect(); r.tap(400)
        r.take(r.core.newDay("2026-12-10"))
        assertEquals(400, r.core.day.lastRingCount)
        r.tap(3)
        assertEquals(3, r.count(1))
    }

    @Test fun freshStartUsesTheRingsReadingAsBaseline() {
        val r = FakeRing(one, DayState(date = "2026-12-09", counts = mapOf(1L to 900), lastRingCount = 100))
        r.ringCount = 5000
        r.connect() // would credit 4900
        r.take(r.core.freshStart("2026-12-09"))
        assertEquals(0, r.total)
        assertEquals(5000, r.core.day.lastRingCount)
        r.tap(2)
        assertEquals(2, r.total)
    }

    @Test fun freshStartWithoutAReadingTakesTheNextOneAsBaseline() {
        val r = FakeRing(one, DayState(date = "2026-12-09", lastRingCount = 100))
        r.take(r.core.freshStart("2026-12-09"))
        r.ringCount = 5000
        r.connect()
        assertEquals(0, r.total)
        r.tap()
        assertEquals(1, r.total)
    }

    @Test fun playSwitchesHalfWay() {
        val r = FakeRing(listOf(PlanItem(1, "Durood", 1000), PlanItem(2, "Astaghfirullah", 1000)))
        r.connect(); r.tap(300)
        r.take(r.core.play(2))
        assertEquals(RingTask(2, 300, 1300), r.tasks.single().task)
        r.tap(10)
        assertEquals(300, r.count(1)); assertEquals(10, r.count(2))
    }

    @Test fun labReadingsAreNotCreditedButFollowTheRing() {
        val r = FakeRing(one)
        r.connect(); r.tap(10)
        r.take(r.core.setLab(true))
        r.tap(5)
        r.take(r.core.setLab(false))
        r.tap()
        assertEquals(11, r.count(1))
    }

    // ---- Set 0 / Set complete / Undo ----

    @Test fun setCompleteFillsTheTargetSwitchesZikrAndWritesOnce() {
        val r = FakeRing(plan)
        r.connect(); r.tap(37)
        r.take(r.core.setComplete(1))
        assertEquals(listOf(100, 0, 0, 0), plan.map { r.count(it.id) })
        assertEquals(listOf(RingTask(2, 37, 237)), r.tasks.map { it.task }) // the ring's own reading, not 100
        assertEquals(37, r.core.day.lastRingCount)
        assertEquals(37, r.ringCount)
        r.tap()
        assertEquals(1, r.count(2))
        assertTrue(r.vibrations.isEmpty())
    }

    @Test fun setZeroThenUndo() {
        val r = FakeRing(one)
        r.connect(); r.tap(250)
        r.take(r.core.setZero(1))
        assertEquals(0, r.count(1))
        assertEquals(250, r.core.day.lastRingCount)
        assertTrue(r.tasks.isEmpty()) // the active zikr did not change
        r.take(r.core.undo())
        assertEquals(250, r.count(1))
        r.take(r.core.undo()) // nothing more to undo
        assertEquals(250, r.count(1))
        r.tap()
        assertEquals(251, r.count(1))
    }

    @Test fun undoSetCompleteGoesBackToTheSameZikr() {
        val r = FakeRing(plan)
        r.connect(); r.tap(37)
        r.take(r.core.setComplete(1))
        r.take(r.core.undo())
        assertEquals(37, r.count(1))
        assertEquals(RingTask(1, 37, 100), r.tasks.last().task)
        r.tap()
        assertEquals(38, r.count(1))
    }

    @Test fun setButtonsNeverVibrateOrMoveTheSavedCount() {
        val r = FakeRing(plan)
        r.connect(); r.tap(99)
        r.take(r.core.setComplete(1)); r.take(r.core.setZero(1)); r.take(r.core.setCount(1, 99, "Typed")); r.take(r.core.undo())
        assertTrue(r.vibrations.isEmpty())
        assertEquals(99, r.core.day.lastRingCount)
        assertTrue(r.tasks.all { it.task.current == 99 })
    }

    @Test fun undoIsNotKeptAcrossARestart() {
        val r = FakeRing(one)
        r.connect(); r.tap(10)
        r.take(r.core.setZero(1))
        r.restartApp()
        r.take(r.core.undo())
        assertEquals(0, r.count(1))
    }
}
