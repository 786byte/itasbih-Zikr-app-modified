package com.zikr.ring.data

import org.json.JSONArray
import org.json.JSONObject

/** Everything the app stores (except the ring's Bluetooth address). */
data class BackupData(
    val version: Int = VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val zikr: List<Zikr> = emptyList(),
    val dayState: DayStateRow? = null,
    val zikrDays: List<ZikrDay> = emptyList(),
    val debts: List<DebtRow> = emptyList(),
    val prayers: List<PrayerDay> = emptyList(),
    val todoItems: List<TodoItem> = emptyList(),
    val todoChecks: List<TodoCheck> = emptyList(),
    val duas: List<Dua> = emptyList(),
    val duaChecks: List<DuaCheck> = emptyList(),
    val events: List<CountLog> = emptyList(),
    val settings: Map<String, Any?> = emptyMap(),
) {
    companion object { const val VERSION = 1 }
}

/** JSON and CSV for backups. Uses org.json (part of Android); plain JVM in tests. */
object BackupCodec {
    private fun <T> arr(list: List<T>, f: (T) -> JSONObject) = JSONArray().apply { list.forEach { put(f(it)) } }
    private fun <T> JSONObject.list(key: String, f: (JSONObject) -> T): List<T> =
        optJSONArray(key)?.let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } } ?: emptyList()
    private fun JSONObject.str(k: String): String? = if (isNull(k) || !has(k)) null else getString(k)
    private fun JSONObject.int(k: String): Int? = if (isNull(k) || !has(k)) null else getInt(k)
    private fun JSONObject.long(k: String): Long? = if (isNull(k) || !has(k)) null else getLong(k)
    private fun JSONObject.n(k: String, v: Any?) = put(k, v ?: JSONObject.NULL)

    fun toJson(d: BackupData): String = JSONObject().apply {
        put("app", "Zikr Ring"); put("version", d.version); put("exportedAt", d.exportedAt)
        put("zikr", arr(d.zikr) { JSONObject().put("id", it.id).put("name", it.name).put("target", it.target).put("position", it.position).put("arabic", it.arabic) })
        d.dayState?.let {
            put("dayState", JSONObject().put("date", it.date).put("counts", it.counts).put("extra", it.extra).put("lastRingCount", it.lastRingCount)
                .put("needRingWrite", it.needRingWrite).put("ringZikrId", it.ringZikrId).put("ringTarget", it.ringTarget).put("writtenCount", it.writtenCount)
                .put("lastRingTime", it.lastRingTime).put("vibrated", it.vibrated)
                .put("lastRingZikr", it.lastRingZikr).put("lastRingTs", it.lastRingTs).put("pendingLow", it.pendingLow).put("playing", it.playing).put("undo", it.undo))
        }
        put("zikrDays", arr(d.zikrDays) { JSONObject().put("day", it.day).put("zikrId", it.zikrId).put("name", it.name).put("done", it.done).put("target", it.target) })
        put("debts", arr(d.debts) {
            JSONObject().put("id", it.id).put("zikrId", it.zikrId).put("zikrName", it.zikrName).put("day", it.day).put("amount", it.amount)
                .put("kind", it.kind).put("time", it.time).n("note", it.note)
        })
        put("prayers", arr(d.prayers) {
            JSONObject().put("day", it.day).put("fajr", it.fajr).put("dhuhr", it.dhuhr).put("asr", it.asr).put("maghrib", it.maghrib).put("isha", it.isha)
                .put("quran", it.quran).n("quranPages", it.quranPages).n("quranMinutes", it.quranMinutes)
        })
        put("todoItems", arr(d.todoItems) { JSONObject().put("id", it.id).put("name", it.name).put("position", it.position) })
        put("todoChecks", arr(d.todoChecks) { JSONObject().put("day", it.day).put("itemId", it.itemId) })
        put("duas", arr(d.duas) {
            JSONObject().put("id", it.id).put("title", it.title).put("text", it.text).put("source", it.source).put("note", it.note)
                .put("schedule", it.schedule).put("days", it.days).put("created", it.created)
        })
        put("duaChecks", arr(d.duaChecks) { JSONObject().put("day", it.day).put("duaId", it.duaId) })
        put("events", arr(d.events) {
            JSONObject().put("id", it.id).put("time", it.time).put("day", it.day).put("kind", it.kind).n("ringCount", it.ringCount)
                .n("zikrId", it.zikrId).n("zikrName", it.zikrName).put("amount", it.amount).n("note", it.note)
        })
        put("settings", JSONObject().apply { d.settings.forEach { (k, v) -> n(k, v) } })
    }.toString(1)

    fun fromJson(text: String): BackupData {
        val o = JSONObject(text)
        require(o.optString("app") == "Zikr Ring") { "Not a Zikr Ring backup file" }
        val settings = o.optJSONObject("settings")?.let { s -> s.keys().asSequence().associateWith { k -> if (s.isNull(k)) null else s.get(k) } } ?: emptyMap()
        return BackupData(
            version = o.optInt("version", 1),
            exportedAt = o.optLong("exportedAt"),
            zikr = o.list("zikr") { Zikr(it.getLong("id"), it.getString("name"), it.getInt("target"), it.getInt("position"), it.optString("arabic", "")) },
            dayState = o.optJSONObject("dayState")?.let {
                DayStateRow(0, it.getString("date"), it.getString("counts"), it.getInt("extra"), it.getInt("lastRingCount"),
                    it.getBoolean("needRingWrite"), it.getLong("ringZikrId"), it.getInt("ringTarget"), it.optInt("writtenCount", -1),
                    it.optLong("lastRingTime", 0), it.optString("vibrated", ""),
                    it.optLong("lastRingZikr", -1), it.optLong("lastRingTs", 0), it.optInt("pendingLow", -1), it.optLong("playing", -1), it.optString("undo", ""))
            },
            zikrDays = o.list("zikrDays") { ZikrDay(it.getString("day"), it.getLong("zikrId"), it.getString("name"), it.getInt("done"), it.getInt("target")) },
            debts = o.list("debts") {
                DebtRow(it.getLong("id"), it.getLong("zikrId"), it.getString("zikrName"), it.getString("day"), it.getInt("amount"), it.getString("kind"), it.getLong("time"), it.str("note"))
            },
            prayers = o.list("prayers") {
                PrayerDay(it.getString("day"), it.getInt("fajr"), it.getInt("dhuhr"), it.getInt("asr"), it.getInt("maghrib"), it.getInt("isha"),
                    it.getBoolean("quran"), it.int("quranPages"), it.int("quranMinutes"))
            },
            todoItems = o.list("todoItems") { TodoItem(it.getLong("id"), it.getString("name"), it.getInt("position")) },
            todoChecks = o.list("todoChecks") { TodoCheck(it.getString("day"), it.getLong("itemId")) },
            duas = o.list("duas") {
                Dua(it.getLong("id"), it.getString("title"), it.getString("text"), it.getString("source"), it.getString("note"),
                    it.getInt("schedule"), it.getInt("days"), it.getLong("created"))
            },
            duaChecks = o.list("duaChecks") { DuaCheck(it.getString("day"), it.getLong("duaId")) },
            events = o.list("events") {
                CountLog(it.getLong("id"), it.getLong("time"), it.getString("day"), it.getString("kind"), it.int("ringCount"),
                    it.long("zikrId"), it.str("zikrName"), it.getInt("amount"), it.str("note"))
            },
            settings = settings,
        )
    }

    /**
     * Count log CSV: time, day, kind, ring_count, zikr, amount, note. The dated debt ledger follows the events,
     * one line per debt row with kind "debt_<kind>" (debt_shortfall, debt_payment, …) and the day it is for.
     */
    fun csv(events: List<CountLog>, debts: List<DebtRow> = emptyList(), hijriOffset: Int = 0, formatTime: (Long) -> String): String = buildString {
        fun h(day: String) = q(com.zikr.ring.logic.Hijri.of(day, hijriOffset)?.label() ?: "")
        appendLine("time,hijri_date,day,kind,ring_count,zikr,amount,note")
        events.forEach {
            appendLine(listOf(formatTime(it.time), h(it.day), it.day, it.kind, it.ringCount?.toString() ?: "", q(it.zikrName ?: ""), it.amount.toString(), q(it.note ?: "")).joinToString(","))
        }
        debts.forEach {
            appendLine(listOf(formatTime(it.time), h(it.day), it.day, "debt_${it.kind}", "", q(it.zikrName), it.amount.toString(), q(it.note ?: "")).joinToString(","))
        }
    }

    private fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
}
