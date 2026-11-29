package com.zikr.ring.data

import android.content.Context

/** Small settings. Nothing account-related is stored. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var deviceAddress: String?
        get() = sp.getString("address", null)
        set(v) = sp.edit().putString("address", v).apply()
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
}
