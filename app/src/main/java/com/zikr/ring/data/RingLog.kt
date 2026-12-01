package com.zikr.ring.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Hex/event log: last lines in memory for the Lab screen, everything in a shareable file. */
class RingLog(ctx: Context) {
    private val dir = File(ctx.filesDir, "logs").apply { mkdirs() }
    val file = File(dir, "ring-log.txt")
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    /** Every line (all TX/RX hex included) goes to the file. */
    @Synchronized
    fun add(msg: String) {
        val line = "${LocalDateTime.now().format(fmt)} $msg"
        _lines.value = (_lines.value + line).takeLast(MAX_LINES)
        runCatching {
            if (file.length() > MAX_FILE) file.renameTo(File(dir, "ring-log.1.txt"))
            file.appendText(line + "\n")
        }
    }

    @Synchronized
    fun clear() {
        _lines.value = emptyList()
        runCatching { file.delete() }
    }

    private companion object {
        const val MAX_LINES = 600
        const val MAX_FILE = 8L * 1024 * 1024 // 0x1D comes ~1/s, so about 1-2 days per file
    }
}
