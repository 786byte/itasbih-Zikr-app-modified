package com.zikr.ring.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A fake ring: it counts every tap itself (like the real ring), sends 0x33 only while connected, and can replay
 * its count and old reset frames (0x3B/0x3C) when it reconnects. The app side is [RingCore]; "force close"
 * rebuilds the core from the saved Room row, like a fresh app start.
 */
class FakeRing(private val plan: List<PlanItem>, var replayOnConnect: Boolean = true, var oldResetFrames: Boolean = true) {
    var ringCount = 0
    var connected = false
    var core = RingCore { 1_000L }.also { it.load(plan, DayState(date = "2026-12-04", lastRingCount = 0)) }
    val effects = mutableListOf<Effect>()

    val vibrations get() = effects.filterIsInstance<Effect.Vibrate>()
    val tasks get() = effects.filterIsInstance<Effect.Task>()
    val total get() = core.day.counts.values.sum() + core.day.extra
    fun count(id: Long) = core.day.countOf(id)

    fun tap(n: Int = 1) = repeat(n) {
        ringCount++
        if (connected) effects += core.ringCount(ringCount)
    }

    fun connect() {
        connected = true
        effects += core.connected()
        if (oldResetFrames) { effects += core.handResetBefore(0); effects += core.handResetAfter() } // stale records
        if (replayOnConnect) effects += core.ringCount(ringCount)
    }

    fun disconnect() { connected = false; core.disconnected() }

    /** App force-closed and opened again: only what was saved in Room survives. */
    fun restartApp() {
        val saved = core.day.toRow()
        core = RingCore { 1_000L }.also { it.load(plan, saved.toState()) }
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
    private val astaghfirullah = listOf(PlanItem(1, "Astaghfirullah", 1000), PlanItem(2, "Durood", 1000))

    @Test fun offlineCountsAreNotAddedTwice() {
        for (replay in listOf(true, false)) {
            val r = FakeRing(astaghfirullah, replayOnConnect = replay)
            r.connect(); r.tap(200)
            r.disconnect(); r.tap(200) // ring shows 400
            r.connect()
            if (!replay) r.tap() // count arrives with the next tap
            assertEquals("replay=$replay", if (replay) 400 else 401, r.count(1))
            assertTrue(r.vibrations.isEmpty())
        }
    }

    @Test fun reconnectingFiveTimesWithoutTapsCreditsNothing() {
        val r = FakeRing(astaghfirullah)
        r.connect(); r.tap(200)
        repeat(5) { r.disconnect(); r.connect() }
        assertEquals(200, r.total)
        assertEquals(200, r.core.day.lastRingCount)
        assertTrue(r.vibrations.isEmpty())
    }

    @Test fun forceCloseAndReopenKeepsTheTotal() {
        val r = FakeRing(astaghfirullah)
        r.connect(); r.tap(200)
        r.restartApp()
        assertEquals(200, r.total)
        r.disconnect(); r.restartApp(); r.connect()
        assertEquals(200, r.total)
        r.disconnect(); r.tap(150); r.restartApp(); r.connect() // offline taps, then app killed
        assertEquals(350, r.total)
        r.tap()
        assertEquals(351, r.total)
    }

    @Test fun offlineCompletionNeverVibratesAndSetsTheCurrentTask() {
        val r = FakeRing(plan)
        r.connect()
        r.disconnect(); r.tap(500) // Durood 100, Alhamdulillah 200, Allahu 200 done on the ring alone
        r.connect()
        assertEquals(listOf(100, 200, 200, 0), plan.map { r.count(it.id) })
        assertTrue(r.vibrations.isEmpty())
        assertEquals(RingTask(4, 0, 1000), r.tasks.last().task)
        val summary = r.effects.filterIsInstance<Effect.CatchUp>().single().summary
        assertEquals("Offline: 100 Durood, 200 Alhamdulillah, 200 Allahu credited", summary)
        // next live taps are counted, still no vibration
        r.tap(3)
        assertEquals(3, r.count(4))
        assertTrue(r.vibrations.isEmpty())
    }

    @Test fun firstCountAfterConnectIsCatchUpEvenWithoutReplay() {
        val r = FakeRing(plan, replayOnConnect = false)
        r.connect(); r.tap(); r.tap(98) // Durood 99
        r.disconnect(); r.connect()
        r.tap() // the first count after connect reaches 100: catch-up, no vibration
        assertEquals(100, r.count(1))
        assertTrue(r.vibrations.isEmpty())
    }

    @Test fun liveTapReachingTargetVibratesExactlyOnce() {
        val r = FakeRing(plan)
        r.connect()
        r.tap(99)
        assertTrue(r.vibrations.isEmpty())
        r.tap() // 100/100 live
        assertEquals(1, r.vibrations.size)
        assertEquals("live tap reached 100/100 for Durood", r.vibrations.single().reason)
        assertEquals(RingTask(2, 0, 200), r.tasks.last().task)
        // repeated notification, reconnects and an app restart cannot repeat it
        r.effects += r.core.ringCount(r.ringCount)
        repeat(3) { r.disconnect(); r.connect() }
        r.restartApp()
        r.tap(5)
        assertEquals(1, r.vibrations.size)
        assertEquals(5, r.count(2))
    }

    @Test fun twoNotificationsTogetherStillCountAsLive() {
        val r = FakeRing(plan)
        r.connect(); r.tap(98)
        r.ringCount += 2 // two taps arrive in one notification
        r.effects += r.core.ringCount(r.ringCount)
        assertEquals(1, r.vibrations.size)
    }

    @Test fun bigJumpWhileConnectedIsCatchUp() {
        val r = FakeRing(plan)
        r.connect(); r.tap(50)
        r.ringCount += 60 // missed notifications
        r.effects += r.core.ringCount(r.ringCount)
        assertEquals(100, r.count(1))
        assertEquals(10, r.count(2))
        assertTrue(r.vibrations.isEmpty())
    }

    @Test fun lowerRingCountCreditsItAndWarns() {
        val r = FakeRing(astaghfirullah)
        r.connect(); r.tap(400)
        r.disconnect()
        r.ringCount = 0; r.tap(5) // hand reset while offline, then 5 taps
        r.connect()
        assertEquals(405, r.count(1))
        assertEquals(5, r.core.day.lastRingCount)
        val w = r.effects.filterIsInstance<Effect.Event>().single { it.kind == "warning" }
        assertTrue(w.note, w.note.startsWith("ring count went down: 400 to 5"))
    }

    @Test fun liveHandResetIsFollowed() {
        val r = FakeRing(astaghfirullah, oldResetFrames = false)
        r.connect(); r.tap(400)
        r.effects += r.core.handResetBefore(400) // live 0x3B matching the last count
        r.ringCount = 0
        r.disconnect(); r.tap(500); r.connect() // 500 taps after the reset, while away
        assertEquals(900, r.count(1))
    }

    @Test fun reorderManualEditRolloverAndLabNeverVibrate() {
        val r = FakeRing(plan)
        r.connect(); r.tap(50)
        // reorder: Alhamdulillah first. Counts are kept, the ring gets the new active zikr, no vibration
        val reordered = listOf(plan[1], plan[0], plan[2], plan[3])
        r.effects += r.core.setPlan(reordered)
        assertEquals(50, r.count(1))
        assertEquals(RingTask(2, 0, 200), r.tasks.last().task)
        // manual edit up to the target and back
        r.effects += r.core.adjust(2, 200)
        r.effects += r.core.adjust(2, 0)
        assertEquals(50, r.core.day.lastRingCount) // manual edits never touch the saved ring count
        // Lab on/off restores the task without vibrating
        r.effects += r.core.setLab(true); r.tap(3); r.effects += r.core.setLab(false)
        // day rollover
        r.effects += r.core.newDay("2026-12-05")
        assertEquals(0, r.total)
        assertTrue(r.vibrations.isEmpty())
        // a live tap still counts after all that
        r.tap()
        assertEquals(1, r.count(2))
    }

    @Test fun manualResetBelowTargetStartsANewRound() {
        val r = FakeRing(plan)
        r.connect(); r.tap(100)
        assertEquals(1, r.vibrations.size)
        r.effects += r.core.adjust(1, 90)
        r.tap(10)
        assertEquals(2, r.vibrations.size)
    }

    @Test fun payModeNeverVibrates() {
        val r = FakeRing(plan)
        r.connect(); r.tap()
        val fx = r.core.ringCount(r.ringCount + 1, PayMode(1, "Durood", owed = 1))
        assertTrue(fx.none { it is Effect.Vibrate })
        assertTrue(fx.contains(Effect.PayModeOff))
    }
}
