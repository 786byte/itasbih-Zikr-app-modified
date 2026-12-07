package com.zikr.ring.logic

import com.zikr.ring.ble.ConnState
import com.zikr.ring.ble.Frame
import com.zikr.ring.ble.Protocol
import com.zikr.ring.ble.Protocol.Cmd
import com.zikr.ring.ble.RingConnection
import com.zikr.ring.data.AppDb
import com.zikr.ring.data.CountLog
import com.zikr.ring.data.Prefs
import com.zikr.ring.data.RingLog
import com.zikr.ring.data.Zikr
import com.zikr.ring.data.Dua
import com.zikr.ring.data.TodoItem
import com.zikr.ring.data.ZikrDay
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

data class HomeState(
    val plan: List<PlanItem> = emptyList(),
    val day: DayState = DayState(date = today()),
    val synced: Boolean = false,
    /** Last catch-up summary ("Offline: … credited"), until dismissed. */
    val notice: String? = null,
)

/**
 * Connects [RingCore] (the counting and vibration rules) to the ring, Room and the debt ledger.
 * Every ring frame and UI action goes through the core under one lock; the core's effects are applied here.
 * The day state is saved after every change, so it survives disconnects, app kills and reboots.
 */
class ZikrEngine(
    private val db: AppDb,
    private val prefs: Prefs,
    private val conn: RingConnection,
    private val log: RingLog,
    private val scope: CoroutineScope,
    private val debts: DebtRepo,
) {
    private val dao = db.dao()
    private val lock = Mutex()
    private val core = RingCore()
    private var jobs = emptyList<Job>()
    /** Completes once the saved state is loaded; every action waits for it (a widget tap can start the app cold). */
    private val loaded = kotlinx.coroutines.CompletableDeferred<Unit>()

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home
    private var notice: String? = null

    /** Lab mode: counts are shown but not credited to the plan. */
    private val _labMode = MutableStateFlow(false)
    val labMode: StateFlow<Boolean> = _labMode
    private val _labCount = MutableStateFlow<Int?>(null)
    val labCount: StateFlow<Int?> = _labCount

    /** Called after the day changed (used to start a backup). */
    var onNewDay: (() -> Unit)? = null
    /** Called with a catch-up summary (used for a notification when the app is in the background). */
    var onCatchUp: ((String) -> Unit)? = null

    /** Pay-debt mode: ring counts go to this zikr's debt (-1 = off). */
    private val _payMode = MutableStateFlow(prefs.payDebtZikrId)
    val payMode: StateFlow<Long> = _payMode

    fun start() {
        if (jobs.isNotEmpty()) return
        // Load the saved state BEFORE any ring frame is handled, so a frame never meets an empty state.
        jobs = listOf(scope.launch {
            load()
            launch { dao.planFlow().collect { onPlan(it) } } // children: cancelled with this job
            launch { conn.frames.collect { onFrame(it) } }
            launch { conn.state.collect { onConnState(it) } }
            launch { midnightLoop() }
        })
    }

    fun stop() { jobs.forEach { it.cancel() }; jobs = emptyList() }

    private suspend fun load() = lock.withLock {
        if (dao.plan().isEmpty()) {
            AppDb.DEFAULT_PLAN.forEachIndexed { i, (n, t) -> dao.insert(Zikr(name = n, target = t, position = i)) }
        }
        seedOnce()
        val plan = dao.plan().map { PlanItem(it.id, it.name, it.target) }
        val day = dao.dayState()?.toState() ?: DayState(date = today())
        core.load(plan, day)
        log.add("Loaded: saved ring count ${day.lastRingCount}")
        ensureToday()
        publish()
        loaded.complete(Unit)
    }

    /** v0.3 first run (also after an update): example to-dos, one example dua, debt starts today. */
    private suspend fun seedOnce() {
        if (prefs.seeded) return
        val w = db.worship()
        if (w.todos().isEmpty()) AppDb.DEFAULT_TODOS.forEachIndexed { i, n -> w.insertTodo(TodoItem(name = n, position = i)) }
        if (w.duas().isEmpty()) w.insertDua(
            Dua(title = "Surah Al-Mulk", text = "Surah 67 (Al-Mulk)", schedule = 2, days = Checklist.bit(java.time.DayOfWeek.FRIDAY), note = "Example: edit or delete it.")
        )
        val t = today()
        if (prefs.debtStart == null) prefs.debtStart = t
        if (prefs.lastClosedDay == null) prefs.lastClosedDay = LocalDate.parse(t).minusDays(1).toString()
        prefs.seeded = true
    }

    private suspend fun onPlan(list: List<Zikr>) = lock.withLock {
        apply(core.setPlan(list.map { PlanItem(it.id, it.name, it.target) }))
        save(); publish()
    }

    private suspend fun onConnState(s: ConnState) {
        if (s != ConnState.Ready) { lock.withLock { core.disconnected(); publish() }; return }
        lock.withLock { apply(core.connected()); publish() }
        if (prefs.sendBindToken) conn.send(Cmd.BIND, Protocol.BIND_TOKEN)
        for ((cmd, payload) in Protocol.initCommands(System.currentTimeMillis() / 1000)) conn.send(cmd, payload)
        if (prefs.brightness >= 0) conn.send(Cmd.BRIGHTNESS, Protocol.brightnessPayload(prefs.brightness))
        log.add("Connect commands sent (no 0x39, no 0x04). Waiting for the ring's count (next 0x33)")
    }

    private suspend fun onFrame(f: Frame) {
        when (f.cmd) {
            Cmd.TAP -> Protocol.tapCount(f.payload)?.let { onCount(it, Protocol.tapTime(f.payload)) }
            Cmd.RESET_BEFORE -> lock.withLock { apply(core.handResetBefore(Protocol.resetCount(f.payload))); save(); publish() }
            Cmd.RESET_AFTER -> lock.withLock { apply(core.handResetAfter()) }
        }
    }

    private suspend fun payMode(): PayMode? = _payMode.value.takeIf { it >= 0 }?.let { id ->
        PayMode(id, core.plan.firstOrNull { it.id == id }?.name ?: "?", debts.totals()[id] ?: 0)
    }

    private suspend fun onCount(ringCount: Int, ts: Long) {
        lock.withLock {
            if (!core.labMode) ensureToday()
            core.countExtraToDebt = prefs.countExtraToDebt
            apply(core.ringCount(ringCount, payMode(), ts))
            _labCount.value = core.labCount
            save(); publish()
        }
        if (core.inWindow) scheduleSettle()
    }

    private var settleJob: Job? = null

    /** Connect window: when the ring is quiet, use only its highest reading. */
    private fun scheduleSettle() {
        if (settleJob?.isActive == true) return
        settleJob = scope.launch {
            while (true) {
                delay(250)
                val done = lock.withLock {
                    when {
                        !core.inWindow -> true
                        core.settleDue() -> { apply(core.settle(payMode())); save(); publish(); true }
                        else -> false
                    }
                }
                if (done) break
            }
        }
    }

    /** Applies the core's effects in order. Must hold [lock]. */
    private suspend fun apply(effects: List<Effect>) {
        for (e in effects) when (e) {
            is Effect.Log -> log.add(e.text)
            is Effect.Vibrate -> {
                log.add("VIBRATE: ${e.reason} (find ring x${prefs.vibrations})")
                conn.send(Cmd.FIND_RING, Protocol.findRingPayload(prefs.vibrations))
            }
            is Effect.Task -> {
                val t = e.task
                if (conn.send(Cmd.TASK, Protocol.taskPayload(t.current, t.target, vib = 0))) {
                    log.add("0x39 SENT currentCount=${t.current} (the ring's latest reading) target=${t.target} zikr=${core.plan.firstOrNull { it.id == t.zikrId }?.name} vib=0")
                } else core.taskFailed()
            }
            is Effect.Credited -> record(e)
            is Effect.Event -> dao.log(listOf(CountLog(
                time = System.currentTimeMillis(), day = core.day.date, kind = e.kind, ringCount = e.ringCount,
                zikrId = e.zikrId, zikrName = e.zikrName, amount = e.amount, note = e.note,
            )))
            is Effect.PayDebt -> debts.pay(e.zikrId, e.name, e.amount, kind = "pay_mode")
            Effect.PayModeOff -> setPayModeLocked(-1)
            is Effect.PayExtra -> debts.payExtra(e.amount).let { if (it > 0) log.add("$it extra counts paid the oldest debt") }
            is Effect.CatchUp -> { log.add(e.summary); notice = e.summary; onCatchUp?.invoke(e.summary) }
        }
    }

    /** Must hold [lock]. Closes finished days (shortfall to debt), then starts the new day. */
    private suspend fun ensureToday() {
        val d = today()
        if (core.day.date != d) {
            save() // final snapshot of the old day
            apply(core.newDay(d))
            save()
            if (core.plan.isNotEmpty()) debts.closeDays(core.plan, d)
            onNewDay?.invoke()
        }
        if (core.plan.isNotEmpty() && prefs.lastClosedDay != LocalDate.parse(d).minusDays(1).toString()) debts.closeDays(core.plan, d)
    }

    private suspend fun midnightLoop() {
        while (true) {
            val now = ZonedDateTime.now(DHAKA)
            val next = LocalDate.now(DHAKA).plusDays(1).atStartOfDay(DHAKA)
            delay(Duration.between(now, next).toMillis() + 1000)
            lock.withLock { ensureToday(); publish() }
        }
    }

    private suspend fun record(e: Effect.Credited) {
        val now = System.currentTimeMillis()
        val rows = e.credits.map { c ->
            CountLog(
                time = now, day = core.day.date, kind = "count", ringCount = e.ringCount, zikrId = c.zikrId,
                zikrName = c.zikrId?.let { id -> core.plan.firstOrNull { it.id == id }?.name } ?: "(extra)",
                amount = c.amount, note = e.note,
            )
        }
        if (rows.isNotEmpty()) dao.log(rows)
    }

    private fun act(block: suspend () -> List<Effect>) {
        scope.launch { run(block) }
    }

    /** Runs an action under the lock once loaded; returns when it is saved. */
    private suspend fun run(block: suspend () -> List<Effect>) {
        start(); loaded.await()
        lock.withLock { apply(block()); save(); publish() }
    }

    // ---- quick buttons (Home and the widget). Never touch lastRingCount, never vibrate ----

    suspend fun quickAdd(amount: Int) = run { ensureToday(); core.quickAdd(amount) }
    suspend fun complete() = run { ensureToday(); core.complete() }
    suspend fun undoQuick() = run { ensureToday(); core.undoQuick() }

    /** What Complete would add now (for the confirm dialog). */
    suspend fun remaining(): Int { start(); loaded.await(); return lock.withLock { ZikrLogic.remaining(core.plan, core.day) } }

    // ---- actions from the UI ----

    fun setLabMode(on: Boolean) = act {
        _labMode.value = on
        core.setLab(on)
    }

    /** Manual adjust from Home: set today's count of one zikr (the ring and its saved count are not touched). */
    fun adjust(zikrId: Long, value: Int) = act { ensureToday(); core.adjust(zikrId, value) }

    /** Play button: recite this zikr now. */
    fun play(zikrId: Long) = act { ensureToday(); core.play(zikrId) }

    fun resetToday() = act { core.resetToday(today()) }

    /** A ring was chosen in Settings. Only a DIFFERENT ring clears the saved count; the same ring keeps it. */
    fun ringChanged(sameRing: Boolean) = act { if (sameRing) listOf(Effect.Log("Same ring chosen again: lastRingCount ${core.day.lastRingCount} kept")) else core.ringChanged() }

    fun dismissNotice() { notice = null; publish() }

    /** Saves a new zikr order (drag and drop). Counts are kept; the ring gets the new active zikr's task. */
    fun reorder(ids: List<Long>) {
        scope.launch { db.withTransaction { ids.forEachIndexed { i, id -> dao.setPosition(id, i) } } }
    }

    /** Find ring asked for by the user (Settings / Lab test). Logged with its reason. */
    fun vibrateTest(n: Int, reason: String) {
        scope.launch {
            log.add("VIBRATE: $reason (find ring x$n)")
            conn.send(Cmd.FIND_RING, Protocol.findRingPayload(n))
        }
    }

    fun setPayMode(zikrId: Long) { scope.launch { lock.withLock { setPayModeLocked(zikrId) } } }

    private fun setPayModeLocked(zikrId: Long) {
        prefs.payDebtZikrId = zikrId
        _payMode.value = zikrId
        log.add(if (zikrId < 0) "Pay-debt mode off" else "Pay-debt mode on for zikr $zikrId")
    }

    private suspend fun save() {
        val day = core.day
        dao.saveDayState(day.toRow())
        // daily totals for Debt and Analysis
        if (core.plan.isNotEmpty()) db.worship().saveZikrDays(core.plan.map { ZikrDay(day.date, it.id, it.name, day.countOf(it.id), it.target) })
    }

    private fun publish() { _home.value = HomeState(core.plan, core.day, core.synced, notice) }
}
