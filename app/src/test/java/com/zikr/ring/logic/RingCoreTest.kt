package com.zikr.ring.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A fake ring: it counts every tap itself (like the real ring), stamps each tap with its own clock, keeps a
 * history of taps, and sends 0x33 only while connected. At reconnect it can (like suspected of the real ring):
 * send its current count, replay old 0x33 history records, send a 0x33 with count 0 or a garbled count, and
 * send old reset frames (0x3B/0x3C). It can also adopt the currentCount of a 0x39 write as its own count.
 * "Force close" rebuilds the core from the saved Room row, like a fresh app start.
 */
class FakeRing(
    private val plan: List<PlanItem>,
    var replayOnConnect: Boolean = true,
    var oldResetFrames: Boolean = true,
    var replayHistory: Boolean = false,
    var zeroFrameOnConnect: Boolean = false,
    var garbageOnConnect: Boolean = false,
    var takesTaskCount: Boolean = false,
    /** What the ring puts in the 0x33 time field: "epoch" (real time), "none" (0) or "counter" (not a date). */
    var ringTime: String = "epoch",
    /** Gap between replayed history records (a long replay can outlast the connect window). */
    var replayGapMs: Long = 10,
) {
    var nowMs = 1_796_342_400_000L // 2026-12-04, the phone's clock
    var ringCount = 0
    var connected = false
    private val history = mutableListOf<Pair<Long, Int>>() // (ring ts, count) of every tap
    var core = newCore(DayState(date = "2026-12-04", lastRingCount = 0))
    val effects = mutableListOf<Effect>()

    private fun newCore(day: DayState) = RingCore { nowMs }.also { it.load(plan, day) }

    val vibrations get() = effects.filterIsInstance<Effect.Vibrate>()
    val tasks get() = effects.filterIsInstance<Effect.Task>()
    val total get() = core.day.counts.values.sum() + core.day.extra
    fun count(id: Long) = core.day.countOf(id)
    private var tick = 0L
    private val ts: Long get() = when (ringTime) { "none" -> 0L; "counter" -> 1000L + tick; else -> nowMs / 1000 }

    /** The phone gets the core's effects; a 0x39 may be adopted by the ring. */
    fun take(fx: List<Effect>) {
        effects += fx
        if (takesTaskCount && connected) fx.filterIsInstance<Effect.Task>().lastOrNull()?.let { ringCount = it.task.current }
    }

    /** Like the engine: settle the connect window when it is due, then hand over the reading. */
    fun send(count: Int, at: Long = ts) {
        if (core.settleDue()) take(core.settle())
        take(core.ringCount(count, ts = at))
    }

    /** The ring goes quiet: the engine settles the connect window. */
    fun quiet() { nowMs += 2000; if (core.settleDue()) take(core.settle()) }

    fun tap(n: Int = 1) = repeat(n) {
        nowMs += 1000; tick++
        ringCount++
        history += ts to ringCount
        if (connected) { send(ringCount); if (core.inWindow) quiet() }
    }

    /** Time passes with no taps (the phone is away). */
    fun wait(minutes: Int) { nowMs += minutes * 60_000L }

    fun connect() {
        connected = true
        nowMs += 2000
        take(core.connected())
        if (oldResetFrames) { take(core.handResetBefore(0)); take(core.handResetAfter()) } // stale records
        if (replayHistory) history.toList().forEach { (t, c) -> nowMs += replayGapMs; send(c, t) } // every tap of today
        if (zeroFrameOnConnect) { nowMs += 10; send(0) }
        if (garbageOnConnect) { nowMs += 10; send(Int.MAX_VALUE) }
        if (replayOnConnect) { nowMs += 10; send(ringCount) } // the ring's current count right after connect
        quiet()
    }

    fun disconnect() { connected = false; core.disconnected() }

    /** App force-closed and opened again: only what was saved in Room survives. */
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
        assertEquals(RingTask(4, 500, 1500), r.tasks.last().task) // current = the ring's own count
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
        assertEquals(RingTask(2, 100, 300), r.tasks.last().task)
        // repeated notification, reconnects and an app restart cannot repeat it
        r.send(r.ringCount)
        repeat(3) { r.disconnect(); r.connect() }
        r.restartApp()
        r.tap(5)
        assertEquals(1, r.vibrations.size)
        assertEquals(5, r.count(2))
    }

    @Test fun twoNotificationsTogetherStillCountAsLive() {
        val r = FakeRing(plan)
        r.connect(); r.tap(98)
        r.nowMs += 1000; r.ringCount += 2 // two taps arrive in one notification
        r.send(r.ringCount)
        assertEquals(1, r.vibrations.size)
    }

    @Test fun bigJumpWhileConnectedIsCatchUp() {
        val r = FakeRing(plan)
        r.connect(); r.tap(50)
        r.nowMs += 1000; r.ringCount += 60 // missed notifications
        r.send(r.ringCount)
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
        assertEquals(405, r.count(1)) // all connect readings lower: a hand reset, the 5 since the reset are credited
        assertEquals(5, r.core.day.lastRingCount)
        r.tap()
        assertEquals(406, r.count(1))
        val w = r.effects.filterIsInstance<Effect.Event>().last { it.kind == "warning" }
        assertTrue(w.note, w.note.startsWith("ring count went down: 400 to 5"))
    }

    // ---- the reported bug: 300 synced, 84 offline, reconnect must be 384 (was 684) ----

    private fun synced300(f: FakeRing): FakeRing { f.connect(); f.tap(300); assertEquals(300, f.total); return f }

    private fun offline84ThenReconnect(f: FakeRing): FakeRing {
        f.disconnect(); f.wait(5); f.tap(84); f.wait(5) // ring shows 384
        f.connect()
        return f
    }

    @Test fun bug300Plus84OfflineIs384() {
        val r = offline84ThenReconnect(synced300(FakeRing(astaghfirullah)))
        assertEquals(384, r.total)
        assertEquals(384, r.core.day.lastRingCount)
        val line = r.effects.filterIsInstance<Effect.Log>().map { it.text }.last { it.startsWith("lastRingCount=") }
        assertEquals("lastRingCount=300 ringNow=384 delta=84 credited=84 (connect reading, catch-up)", line)
        assertTrue(r.vibrations.isEmpty())
    }

    @Test fun bug384WhateverTheRingSendsAtConnect() {
        val cases = mapOf(
            "old history records" to FakeRing(astaghfirullah, replayHistory = true),
            "a 0x33 with count 0" to FakeRing(astaghfirullah, zeroFrameOnConnect = true),
            "a garbled 0x33" to FakeRing(astaghfirullah, garbageOnConnect = true),
            "old reset frames" to FakeRing(astaghfirullah, oldResetFrames = true),
            "ring adopts the 0x39 count" to FakeRing(astaghfirullah, takesTaskCount = true),
            "everything at once" to FakeRing(astaghfirullah, replayHistory = true, zeroFrameOnConnect = true, garbageOnConnect = true, takesTaskCount = true),
        )
        for ((name, f) in cases) {
            val r = offline84ThenReconnect(synced300(f))
            assertEquals(name, 384, r.total)
            r.tap(2)
            assertEquals(name, 386, r.total)
            assertTrue(name, r.vibrations.isEmpty())
        }
    }

    @Test fun bug384AfterTheAppWasKilledWhileOffline() {
        val r = synced300(FakeRing(astaghfirullah, replayHistory = true, zeroFrameOnConnect = true))
        r.disconnect(); r.tap(84); r.restartApp(); r.wait(3); r.connect()
        assertEquals(384, r.total)
    }

    @Test fun bug384WhenTheSavedRingTimeIsUnknown() {
        // upgrade from v0.4: no ring timestamp saved yet; the history replay still must not count twice
        val r = synced300(FakeRing(astaghfirullah, replayHistory = true))
        r.disconnect(); r.wait(5); r.tap(84); r.wait(5)
        r.core.load(r.core.plan, r.core.day.copy(lastRingTs = 0))
        r.connect()
        assertEquals(384, r.total)
    }

    @Test fun bug384WhenTheRingReplaysHistoryWithoutUsableTime() {
        // v0.5 gave 684 here: a replay 1, 2, 3, … looked like a reset followed by taps
        for (time in listOf("none", "counter")) for (gap in listOf(10L, 50L)) {
            val r = offline84ThenReconnect(synced300(FakeRing(astaghfirullah, replayHistory = true, ringTime = time, replayGapMs = gap)))
            assertEquals("time=$time gap=$gap", 384, r.total)
            assertEquals("time=$time gap=$gap", 384, r.core.day.lastRingCount)
            assertTrue(r.vibrations.isEmpty())
            r.tap(); assertEquals(385, r.total)
        }
    }

    @Test fun bug384WhenTwoLowReadingsComeFirst() {
        val r = synced300(FakeRing(astaghfirullah, replayOnConnect = false, ringTime = "none"))
        r.disconnect(); r.tap(84); r.connected = true
        r.take(r.core.connected())
        r.nowMs += 10; r.send(5); r.nowMs += 10; r.send(6); r.nowMs += 10; r.send(384); r.quiet()
        assertEquals(384, r.total)
    }

    @Test fun repeatedReconnectsWithNoTapsKeep300() {
        for (f in listOf(
            FakeRing(astaghfirullah),
            FakeRing(astaghfirullah, replayHistory = true, zeroFrameOnConnect = true, garbageOnConnect = true, takesTaskCount = true),
            FakeRing(astaghfirullah, replayHistory = true, ringTime = "none"),
            FakeRing(astaghfirullah, replayHistory = true, ringTime = "counter", replayGapMs = 50),
        )) {
            val r = synced300(f)
            repeat(10) { r.disconnect(); r.wait(1); r.connect() }
            r.restartApp()
            repeat(3) { r.disconnect(); r.restartApp(); r.connect() }
            assertEquals(300, r.total)
            assertEquals(300, r.core.day.lastRingCount)
        }
    }

    @Test fun zikrSwitchManualSetAndRolloverNeverMoveTheSavedCount() {
        val r = FakeRing(listOf(PlanItem(1, "Astaghfirullah", 250), PlanItem(2, "Durood", 1000)), takesTaskCount = true)
        synced300(r) // 250 + 50: switched zikr on the way
        assertEquals(300, r.core.day.lastRingCount)
        r.take(r.core.adjust(2, 10))
        assertEquals(300, r.core.day.lastRingCount)
        r.take(r.core.newDay("2026-12-05"))
        assertEquals(300, r.core.day.lastRingCount)
        assertEquals(300, r.ringCount) // the 0x39 writes carried the ring's own count, so even an adopting ring kept 300
        r.disconnect(); r.tap(84); r.connect()
        assertEquals(84, r.total) // new day: only the 84 new taps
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
        assertEquals(RingTask(2, 50, 250), r.tasks.last().task)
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

    // ---- Play: recite another zikr now ----

    @Test fun playSwitchesFromDuroodToAnotherZikrHalfWay() {
        val r = FakeRing(plan)
        r.connect(); r.tap(50) // Durood 50 / 100
        r.take(r.core.play(2)) // Play Alhamdulillah
        assertEquals(2L, r.tasks.last().task.zikrId) // the ring gets Alhamdulillah's task
        assertEquals(50, r.core.day.lastRingCount) // play never touches the saved ring count
        r.tap(10)
        assertEquals(50, r.count(1)) // Durood keeps its 50
        assertEquals(10, r.count(2))
        assertTrue(r.vibrations.isEmpty())
        r.tap(190) // Alhamdulillah reaches 200 live: one vibration, then back to plan order (Durood)
        assertEquals(1, r.vibrations.size)
        assertEquals(1L, r.tasks.last().task.zikrId)
        r.tap()
        assertEquals(51, r.count(1))
        assertEquals(251, r.total)
    }

    @Test fun playSurvivesRestartAndOfflineCountsGoToThePlayedZikr() {
        val r = FakeRing(plan)
        r.connect(); r.tap(50)
        r.take(r.core.play(3)) // Allahu 0 / 200
        r.disconnect(); r.restartApp(); r.tap(250); r.connect() // 250 offline
        assertEquals(200, r.count(3)) // the played zikr first
        assertEquals(100, r.count(1)) // then plan order: Durood 50 -> 100
        assertEquals(0, r.count(2)) // 200 + 50 = all 250 used
        assertEquals(300, r.total)
        assertTrue(r.vibrations.isEmpty())
    }

    @Test fun playIsClearedByTheNewDayAndIgnoredForFinishedZikr() {
        val r = FakeRing(plan)
        r.connect(); r.tap(100) // Durood done
        assertEquals(emptyList<Effect>(), r.core.play(1))
        r.take(r.core.play(3))
        assertEquals(3L, r.core.day.playing)
        r.take(r.core.newDay("2026-12-05"))
        assertEquals(-1L, r.core.day.playing)
    }

    // ---- 5 Dec 14:46:59: saved 3300, the ring was reset by hand and reads 60 at connect ----

    @Test fun handResetAwayRingReads60BaselineBecomes60AndRingIsNeverRewrittenTo3300() {
        val big = listOf(PlanItem(1, "Astaghfirullah", 5000), PlanItem(2, "Durood", 1000))
        val r = FakeRing(big, takesTaskCount = true, oldResetFrames = false)
        r.connect(); r.tap(3300)
        assertEquals(3300, r.core.day.lastRingCount)
        r.disconnect()
        r.ringCount = 0; r.tap(60) // long-press reset on the ring, then 60 taps away from the phone
        r.connect()
        assertEquals(60, r.core.day.lastRingCount) // the new baseline
        assertEquals(3360, r.total) // 3300 before the reset + 60 since
        assertEquals(60, r.ringCount) // the ring was not rewritten
        r.tap() // live tap: 61
        assertEquals(3361, r.total)
        assertEquals(61, r.ringCount)
        // every 0x39 after the reset carried the ring's own latest reading (60 or 61), never 3300
        val after = r.tasks.dropWhile { it.task.current != 60 }
        assertTrue(after.isNotEmpty())
        assertTrue(after.all { it.task.current in 60..61 })
        val log = r.effects.filterIsInstance<Effect.Log>().map { it.text }
        assertTrue(log.any { it.startsWith("lastRingCount=3300 ringNow=60 delta=-3240 credited=60") })
    }

    @Test fun noTaskIsWrittenBeforeAReadingInThisConnection() {
        val r = FakeRing(plan, replayOnConnect = false, oldResetFrames = false)
        r.connect(); r.tap(10)
        r.disconnect(); r.connect() // no reading yet
        val before = r.tasks.size
        r.take(r.core.play(3)); r.take(r.core.setLab(true)); r.take(r.core.setLab(false)); r.take(r.core.adjust(1, 99))
        assertEquals(before, r.tasks.size) // nothing written without a reading
        r.tap() // the first reading: now the task goes out with that reading
        assertEquals(11, r.tasks.last().task.current)
    }

    @Test fun resetFramesRightAfterOurTaskAreTheRingsReply() {
        val r = FakeRing(plan, oldResetFrames = false)
        r.connect(); r.tap(99)
        r.tap() // Durood 100: a task for Alhamdulillah is written now
        val fx = r.core.handResetBefore(100) + r.core.handResetAfter() // the ring's reply, within 3 s
        assertTrue(fx.all { it is Effect.Log && it.text.contains("not a hand reset") })
        assertEquals(100, r.core.day.lastRingCount)
        r.tap(); assertEquals(101, r.total)
    }

    @Test fun manualAdjustNeverWritesTheAppCountIntoTheRing() {
        val r = FakeRing(plan, takesTaskCount = true)
        r.connect(); r.tap(40)
        r.take(r.core.adjust(1, 100)) // Durood set to 100 by hand: active zikr changes
        assertEquals(40, r.tasks.last().task.current) // the ring's own reading, not 100
        assertEquals(40, r.ringCount)
        assertEquals(40, r.core.day.lastRingCount)
    }

    // ---- quick buttons ----

    @Test fun quickAdd100ThenUndo() {
        val r = FakeRing(listOf(PlanItem(1, "Astaghfirullah", 1000), PlanItem(2, "Durood", 1000)), takesTaskCount = true)
        r.connect(); r.tap(40)
        r.take(r.core.quickAdd(100))
        assertEquals(140, r.count(1))
        val ev = r.effects.filterIsInstance<Effect.Event>().last { it.kind == "manual_add" }
        assertEquals("+100: 40 -> 140", ev.note)
        r.take(r.core.undoQuick())
        assertEquals(40, r.count(1))
        assertEquals(40, r.core.day.lastRingCount)
        assertEquals(40, r.ringCount)
        assertTrue(r.vibrations.isEmpty())
        assertEquals(emptyList<Effect>(), r.core.undoQuick()) // nothing left to undo
        r.tap(); assertEquals(41, r.count(1)) // ring counting goes on normally
    }

    @Test fun completeFillsTheTargetExactlyAndSwitchesZikr() {
        val r = FakeRing(plan, takesTaskCount = true)
        r.connect(); r.tap(37) // Durood 37 / 100
        val tasks = r.tasks.size
        r.take(r.core.complete())
        assertEquals(100, r.count(1))
        assertEquals(0, r.count(2))
        assertEquals(1, ZikrLogic.activeIndex(plan, r.core.day)) // Alhamdulillah is next
        assertEquals(tasks + 1, r.tasks.size) // the ring gets the new zikr...
        assertEquals(RingTask(2, 37, 237), r.tasks.last().task) // ...with its own reading 37, never the app count
        assertEquals(37, r.ringCount)
        assertEquals(37, r.core.day.lastRingCount)
        assertTrue(r.vibrations.isEmpty())
        // Undo brings Durood back to 37 and the ring back to Durood
        r.take(r.core.undoQuick())
        assertEquals(37, r.count(1))
        assertEquals(RingTask(1, 37, 100), r.tasks.last().task)
        // a later live tap that reaches the target still vibrates once (round not used by the quick add)
        r.tap(63)
        assertEquals(1, r.vibrations.size)
    }

    @Test fun quickAddsNeverVibrateOrMoveTheSavedCount() {
        val r = FakeRing(plan)
        r.connect(); r.tap(10)
        listOf(1, 10, 100, 1000).forEach { r.take(r.core.quickAdd(it)) }
        r.take(r.core.complete()); r.take(r.core.undoQuick()); r.take(r.core.complete())
        assertTrue(r.vibrations.isEmpty())
        assertEquals(10, r.core.day.lastRingCount)
        r.disconnect(); r.connect()
        assertEquals(10, r.core.day.lastRingCount)
    }
}
