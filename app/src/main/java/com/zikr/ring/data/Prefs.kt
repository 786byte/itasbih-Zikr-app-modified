package com.zikr.ring.data

import android.content.Context

/** Small settings. Nothing account-related is stored. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var deviceAddress: String?
        get() = sp.getString("address", null)
        set(v) = sp.edit().putString("address", v).apply()
    /** The ring the saved lastRingCount belongs to. Not cleared by "Forget ring", so choosing it again keeps the count. */
    var countRingAddress: String?
        get() = sp.getString("countRingAddress", null)
        set(v) = sp.edit().putString("countRingAddress", v).apply()
    /** Quick button amounts on Home and the widget, e.g. "1,10,100". */
    var quickAmounts: List<Int>
        get() = (sp.getString("quickAmounts", null) ?: "1,10,100").split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }.ifEmpty { listOf(1, 10, 100) }
        set(v) = sp.edit().putString("quickAmounts", v.joinToString(",")).apply()
    /** Last ring battery % seen (shown on the widget when the app is closed); -1 = unknown. */
    var lastBattery: Int
        get() = sp.getInt("lastBattery", -1)
        set(v) = sp.edit().putInt("lastBattery", v).apply()
    /** Hijri date adjustment for the local moon sighting, −2..+2 days. */
    var hijriOffset: Int
        get() = sp.getInt("hijriOffset", 0)
        set(v) = sp.edit().putInt("hijriOffset", v.coerceIn(-2, 2)).apply()
    var deviceName: String?
        get() = sp.getString("name", null)
        set(v) = sp.edit().putString("name", v).apply()
    /** Number of vibrations of the find-ring command at target. */
    var vibrations: Int
        get() = sp.getInt("vibrations", 20)
        set(v) = sp.edit().putInt("vibrations", v).apply()
    /** LED level, -1 = never set (do not send at connect). */
    var brightness: Int
        get() = sp.getInt("brightness", -1)
        set(v) = sp.edit().putInt("brightness", v).apply()
    /** vib byte of the 0x39 task in normal use (GUESS: vibrate every N counts; 0 hopefully = off). */
    var taskVib: Int
        get() = sp.getInt("taskVib", 0)
        set(v) = sp.edit().putInt("taskVib", v).apply()
    var sendBindToken: Boolean
        get() = sp.getBoolean("bind", false)
        set(v) = sp.edit().putBoolean("bind", v).apply()

    // ---- v0.3 ----
    private fun str(k: String) = sp.getString(k, null)
    private fun put(k: String, v: String?) = sp.edit().putString(k, v).apply()

    /** Evening reminder if the Today checklist is not complete. */
    var reminderOn: Boolean
        get() = sp.getBoolean("reminderOn", false)
        set(v) = sp.edit().putBoolean("reminderOn", v).apply()
    /** Minutes after midnight, local time. */
    var reminderMinutes: Int
        get() = sp.getInt("reminderMinutes", 21 * 60)
        set(v) = sp.edit().putInt("reminderMinutes", v).apply()

    /** When all of today's targets are done, extra ring counts pay the oldest debt. */
    var countExtraToDebt: Boolean
        get() = sp.getBoolean("extraToDebt", true)
        set(v) = sp.edit().putBoolean("extraToDebt", v).apply()
    /** Days before this date never create debt. Set to the first day the app runs. */
    var debtStart: String?
        get() = str("debtStart")
        set(v) = put("debtStart", v)
    /** Last day whose shortfall was turned into debt. */
    var lastClosedDay: String?
        get() = str("lastClosed")
        set(v) = put("lastClosed", v)
    /** Pay-debt mode: ring counts go to this zikr's debt (-1 = off). */
    var payDebtZikrId: Long
        get() = sp.getLong("payDebt", -1)
        set(v) = sp.edit().putLong("payDebt", v).apply()

    /** Backup target chosen with the system picker (a file or a folder). */
    var backupUri: String?
        get() = str("backupUri")
        set(v) = put("backupUri", v)
    var backupIsFolder: Boolean
        get() = sp.getBoolean("backupFolder", false)
        set(v) = sp.edit().putBoolean("backupFolder", v).apply()
    var lastBackupTime: Long
        get() = sp.getLong("backupTime", 0)
        set(v) = sp.edit().putLong("backupTime", v).apply()
    var lastBackupMsg: String?
        get() = str("backupMsg")
        set(v) = put("backupMsg", v)
    var lastBackupOk: Boolean
        get() = sp.getBoolean("backupOk", false)
        set(v) = sp.edit().putBoolean("backupOk", v).apply()

    var seeded: Boolean
        get() = sp.getBoolean("seededV3", false)
        set(v) = sp.edit().putBoolean("seededV3", v).apply()

    /** Settings that go into the backup JSON (no device address, nothing personal). */
    fun exportable(): Map<String, Any?> = mapOf(
        "vibrations" to vibrations, "brightness" to brightness, "taskVib" to taskVib,
        "reminderOn" to reminderOn, "reminderMinutes" to reminderMinutes,
        "countExtraToDebt" to countExtraToDebt, "debtStart" to debtStart, "lastClosedDay" to lastClosedDay,
        "quickAmounts" to quickAmounts.joinToString(","), "hijriOffset" to hijriOffset,
    )

    fun import(m: Map<String, Any?>) {
        (m["vibrations"] as? Number)?.let { vibrations = it.toInt() }
        (m["brightness"] as? Number)?.let { brightness = it.toInt() }
        (m["taskVib"] as? Number)?.let { taskVib = it.toInt() }
        (m["reminderOn"] as? Boolean)?.let { reminderOn = it }
        (m["reminderMinutes"] as? Number)?.let { reminderMinutes = it.toInt() }
        (m["countExtraToDebt"] as? Boolean)?.let { countExtraToDebt = it }
        (m["debtStart"] as? String)?.let { debtStart = it }
        (m["lastClosedDay"] as? String)?.let { lastClosedDay = it }
        (m["hijriOffset"] as? Number)?.let { hijriOffset = it.toInt() }
        (m["quickAmounts"] as? String)?.let { q -> quickAmounts = q.split(',').mapNotNull { it.trim().toIntOrNull() } }
    }
}
