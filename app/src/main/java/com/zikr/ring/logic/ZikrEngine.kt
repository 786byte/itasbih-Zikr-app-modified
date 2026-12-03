package com.zikr.ring.logic

import com.zikr.ring.ble.ConnState
import com.zikr.ring.ble.Frame
import com.zikr.ring.ble.Protocol
import com.zikr.ring.ble.Protocol.Cmd
import com.zikr.ring.ble.RingConnection
import com.zikr.ring.data.AppDb
import com.zikr.ring.data.CountLog
import com.zikr.ring.data.DayStateRow
import com.zikr.ring.data.Prefs
import com.zikr.ring.data.RingLog
import com.zikr.ring.data.Zikr
import com.zikr.ring.data.Dua
import com.zikr.ring.data.TodoItem
import com.zikr.ring.data.ZikrDay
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
)

/**
 * Applies the daily plan to what the ring reports (behaviour A and B of the spec).
 * The ring is never written before we have seen its current count after a connect,
 * so counts made while the phone was away are not overwritten.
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
    private var plan: List<PlanItem> = emptyList()
    private var day = DayState(date = today())
    /** True once a count was received since the last connect. */
    private var synced = false
    private var jobs = emptyList<Job>()

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home

    /** Lab mode: counts are shown but not credited to the plan. */
    private val _labMode = MutableStateFlow(false)
    val labMode: StateFlow<Boolean> = _labMode
    private val _labCount = MutableStateFlow<Int?>(null)
    val labCount: StateFlow<Int?> = _labCount

    /** Pay-debt mode: ring counts go to this zikr's debt (-1 = off). */
    /** Called after the day changed (used to start a backup). */
    var onNewDay: (() -> Unit)? = null

    private val _payMode = MutableStateFlow(prefs.payDebtZikrId)
    val payMode: StateFlow<Long> = _payMode

    fun start() {
        if (jobs.isNotEmpty()) return
        jobs = listOf(
            scope.launch { load(); dao.planFlow().collect { onPlan(it) } },
            scope.launch { conn.frames.collect { onFrame(it) } },
            scope.launch { conn.state.collect { onConnState(it) } },
            scope.launch { midnightLoop() },
        )
    }

    fun stop() { jobs.forEach { it.cancel() }; jobs = emptyList() }

    private suspend fun load() = lock.withLock {
        if (dao.plan().isEmpty()) {
            AppDb.DEFAULT_PLAN.forEachIndexed { i, (n, t) -> dao.insert(Zikr(name = n, target = t, position = i)) }
        }
        seedOnce()
        plan = dao.plan().map { PlanItem(it.id, it.name, it.target) }
        dao.dayState()?.let {
            day = DayState(it.date, ZikrLogic.decodeCounts(it.counts), it.extra, it.lastRingCount, it.needRingWrite, it.ringZikrId, it.ringTarget, it.writtenCount)
        }
        ensureToday()
        publish()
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
        plan = list.map { PlanItem(it.id, it.name, it.target) }
        day = ZikrLogic.planChanged(plan, day)
        writeRingIfNeeded()
        save(); publish()
    }

    private suspend fun onConnState(s: ConnState) {
        if (s != ConnState.Ready) { synced = false; publish(); return }
        synced = false
        log.add("Ring ready: sending connect commands (no 0x39, so the ring's count is kept)")
        if (prefs.sendBindToken) conn.send(Cmd.BIND, Protocol.BIND_TOKEN)
        for ((cmd, payload) in Protocol.initCommands(System.currentTimeMillis() / 1000)) conn.send(cmd, payload)
        if (prefs.brightness >= 0) conn.send(Cmd.BRIGHTNESS, Protocol.brightnessPayload(prefs.brightness))
        log.add("Waiting for the next tap (0x33) to read the ring's count")
    }

    private suspend fun onFrame(f: Frame) {
        when (f.cmd) {
            Cmd.TAP -> Protocol.tapCount(f.payload)?.let { onCount(it) }
            Cmd.RESET_BEFORE -> onHandReset(Protocol.resetCount(f.payload))
            Cmd.RESET_AFTER -> lock.withLock {
                if (!_labMode.value) { day = day.copy(lastRingCount = 0, writtenCount = -1); save() }
            }
        }
    }

    private suspend fun onCount(ringCount: Int) = lock.withLock {
        synced = true
        if (_labMode.value) {
            _labCount.value = ringCount
            day = day.copy(lastRingCount = ringCount, writtenCount = -1) // a real count from the ring
            save(); return@withLock
        }
        ensureToday()
        val d = ZikrLogic.ringDelta(day, ringCount)
        val credit = d.delta - payDebt(d)
        val out = ZikrLogic.applyRing(plan, day, ringCount, d, credit)
        val prevLast = day.lastRingCount
        when (out.writeTaken) {
            true -> log.add("Ring count $ringCount: ring TOOK the 0x39 count ${day.writtenCount}")
            false -> log.add("Ring count $ringCount: ring KEPT its own count (last $prevLast), 0x39 count ${day.writtenCount} not used")
            null -> if (prevLast >= 0 && ringCount < prevLast) log.add("Ring count $ringCount < last $prevLast: ring was reset, crediting $ringCount")
        }
        if (out.delta > 1) log.add("Ring count $ringCount: ${out.delta} new counts distributed")
        if (out.ignored) log.add("Ring count $ringCount looks wrong (jump too big), ignored")
        day = out.state
        record(out, ringCount)
        val extra = out.credits.filter { it.zikrId == null }.sumOf { it.amount }
        if (extra > 0 && prefs.countExtraToDebt) {
            val used = debts.payExtra(extra)
            if (used > 0) log.add("$used extra counts paid the oldest debt")
        }
        if (out.completed.isNotEmpty()) {
            val names = out.completed.joinToString { id -> plan.firstOrNull { it.id == id }?.name ?: "?" }
            log.add("Target reached: $names${if (out.finishedNow) " (all done for today)" else ""}")
            conn.send(Cmd.FIND_RING, Protocol.findRingPayload(prefs.vibrations))
        }
        writeRingIfNeeded()
        save(); publish()
    }

    private suspend fun onHandReset(before: Int?) = lock.withLock {
        if (_labMode.value) return@withLock
        ensureToday()
        log.add("Ring was reset by hand (count before: ${before ?: "?"})")
        val out = ZikrLogic.onHandReset(plan, day, before)
        day = out.state
        record(out, before, note = "hand reset")
        if (out.completed.isNotEmpty()) conn.send(Cmd.FIND_RING, Protocol.findRingPayload(prefs.vibrations))
        writeRingIfNeeded()
        save(); publish()
    }

    /** Must hold [lock]. */
    private suspend fun writeRingIfNeeded() {
        if (!day.needRingWrite || !synced || _labMode.value || conn.state.value != ConnState.Ready) return
        val t = ZikrLogic.ringTask(plan, day) ?: return
        if (conn.send(Cmd.TASK, Protocol.taskPayload(t.current, t.target, prefs.taskVib))) {
            day = ZikrLogic.afterRingWrite(day, t)
            log.add("0x39 sent: current ${t.current}, target ${t.target}. Ring count still taken as ${day.lastRingCount} until the next tap shows what the ring did")
        }
    }

    /** Pay-debt mode: part of the new counts pays the chosen zikr's debt. Returns the counts used. Must hold [lock]. */
    private suspend fun payDebt(d: ZikrLogic.Delta): Int {
        val id = _payMode.value
        if (id < 0 || d.ignored || d.delta <= 0) return 0
        val name = plan.firstOrNull { it.id == id }?.name ?: "?"
        val used = debts.pay(id, name, d.delta, kind = "pay_mode")
        if ((debts.totals()[id] ?: 0) == 0) {
            log.add("Debt of $name is paid off: pay-debt mode off")
            setPayModeLocked(-1)
            conn.send(Cmd.FIND_RING, Protocol.findRingPayload(prefs.vibrations))
        }
        return used
    }

    /** Must hold [lock]. Closes finished days (shortfall to debt), then starts the new day. */
    private suspend fun ensureToday() {
        val d = today()
        if (day.date != d) {
            save() // final snapshot of the old day
            log.add("New day $d: back to zikr 1")
            day = ZikrLogic.rollover(day, d)
            dao.log(listOf(CountLog(time = System.currentTimeMillis(), day = d, kind = "event", note = "day start")))
            writeRingIfNeeded()
            save()
            if (plan.isNotEmpty()) debts.closeDays(plan, d)
            onNewDay?.invoke()
        }
        if (plan.isNotEmpty() && prefs.lastClosedDay != LocalDate.parse(d).minusDays(1).toString()) debts.closeDays(plan, d)
    }

    private suspend fun midnightLoop() {
        while (true) {
            val now = ZonedDateTime.now(DHAKA)
            val next = LocalDate.now(DHAKA).plusDays(1).atStartOfDay(DHAKA)
            delay(Duration.between(now, next).toMillis() + 1000)
            lock.withLock { ensureToday(); publish() }
        }
    }

    private suspend fun record(out: Outcome, ringCount: Int?, note: String? = null) {
        val now = System.currentTimeMillis()
        val rows = out.credits.map { c ->
            CountLog(
                time = now, day = day.date, kind = "count", ringCount = ringCount, zikrId = c.zikrId,
                zikrName = c.zikrId?.let { id -> plan.firstOrNull { it.id == id }?.name } ?: "(extra)",
                amount = c.amount, note = note,
            )
        }.ifEmpty { if (note != null) listOf(CountLog(time = now, day = day.date, kind = "event", ringCount = ringCount, note = note)) else emptyList() }
        if (rows.isNotEmpty()) dao.log(rows)
    }

    // ---- actions from the UI ----

    fun setLabMode(on: Boolean) {
        scope.launch {
            lock.withLock {
                if (_labMode.value == on) return@withLock
                _labMode.value = on
                log.add(if (on) "Lab mode ON: counts are not credited" else "Lab mode OFF: restoring ring task")
                if (!on) { day = day.copy(needRingWrite = true); writeRingIfNeeded(); save(); publish() }
            }
        }
    }

    /** Manual adjust from Home: set today's count of one zikr (the ring is not touched). */
    fun adjust(zikrId: Long, value: Int) {
        scope.launch {
            lock.withLock {
                ensureToday()
                val old = day.countOf(zikrId)
                val name = plan.firstOrNull { it.id == zikrId }?.name ?: "?"
                day = ZikrLogic.setCount(plan, day, zikrId, value)
                val new = day.countOf(zikrId)
                if (new == old) return@withLock
                dao.log(listOf(CountLog(
                    time = System.currentTimeMillis(), day = day.date, kind = "manual_adjust", ringCount = day.lastRingCount,
                    zikrId = zikrId, zikrName = name, amount = new - old, note = "$old -> $new",
                )))
                log.add("Manual adjust $name: $old -> $new")
                writeRingIfNeeded(); save(); publish()
            }
        }
    }

    fun setPayMode(zikrId: Long) { scope.launch { lock.withLock { setPayModeLocked(zikrId) } } }

    private fun setPayModeLocked(zikrId: Long) {
        prefs.payDebtZikrId = zikrId
        _payMode.value = zikrId
        log.add(if (zikrId < 0) "Pay-debt mode off" else "Pay-debt mode on for zikr $zikrId")
    }

    fun resetToday() {
        scope.launch {
            lock.withLock {
                log.add("Today reset by user")
                day = DayState(date = today(), lastRingCount = day.lastRingCount, needRingWrite = true, writtenCount = day.writtenCount)
                dao.log(listOf(CountLog(time = System.currentTimeMillis(), day = day.date, kind = "event", note = "reset today by user")))
                writeRingIfNeeded(); save(); publish()
            }
        }
    }

    /** New ring chosen: its count is unknown. */
    fun ringChanged() {
        scope.launch { lock.withLock { day = day.copy(lastRingCount = -1, writtenCount = -1, needRingWrite = true); synced = false; save() } }
    }

    private suspend fun save() {
        dao.saveDayState(
            DayStateRow(0, day.date, ZikrLogic.encodeCounts(day.counts), day.extra, day.lastRingCount, day.needRingWrite, day.ringZikrId, day.ringTarget, day.writtenCount)
        )
        // daily totals for Debt and Analysis
        if (plan.isNotEmpty()) db.worship().saveZikrDays(plan.map { ZikrDay(day.date, it.id, it.name, day.countOf(it.id), it.target) })
    }

    private fun publish() { _home.value = HomeState(plan, day, synced) }
}
