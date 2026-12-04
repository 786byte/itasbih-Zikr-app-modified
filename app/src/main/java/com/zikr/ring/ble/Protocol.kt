package com.zikr.ring.ble

import java.util.UUID

/**
 * iTasbeeh Salam ring protocol, decoded from an HCI log.
 * Frame (little-endian): FE FC | cmd u16 | 01 00 | 01 00 | length u16 | payload
 */
object Protocol {
    private fun uuid16(short: String): UUID = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")

    val SERVICE: UUID = uuid16("56ff")
    val WRITE_CHAR: UUID = uuid16("33f3")
    val NOTIFY_CHAR: UUID = uuid16("33f4")
    val CCCD: UUID = uuid16("2902")
    val BATTERY_SERVICE: UUID = uuid16("180f")
    val BATTERY_LEVEL: UUID = uuid16("2a19")
    /** Firmware update service. Never written to. */
    val OTA_SERVICE: UUID = uuid16("fef5")

    const val HEADER_SIZE = 10

    object Cmd {
        const val SET_TIME = 0x01
        const val C03 = 0x03
        const val FIND_RING = 0x04
        /** Ring to phone, 2 bytes, e.g. 55 00. GUESS: first byte = battery % (0x55 = 85). Check with the ring's own screen. */
        const val BATTERY = 0x06
        const val BRIGHTNESS = 0x0D
        const val BIND = 0x1A
        const val HEALTH = 0x1D
        const val C25 = 0x25
        const val HISTORY = 0x2F
        const val C31 = 0x31
        const val TAP = 0x33
        const val C35 = 0x35
        const val C37 = 0x37
        /** GUESS: alternative task command, tested in Lab. */
        const val C38 = 0x38
        const val TASK = 0x39
        const val RESET_BEFORE = 0x3B
        const val RESET_AFTER = 0x3C
        const val C3D = 0x3D
        const val C45 = 0x45
    }

    /** Task id used by the original app (GUESS: any 0-255 works). */
    const val TASK_ID = 7

    /** GUESS: looks like a bind token. Only sent when enabled in Lab. */
    val BIND_TOKEN = hex("00 8d 49 c2 d7 a7 f2 a0 a6 f1 1e 86 89")

    fun frame(cmd: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val out = ByteArray(HEADER_SIZE + payload.size)
        out[0] = 0xFE.toByte(); out[1] = 0xFC.toByte()
        putU16(out, 2, cmd)
        putU16(out, 4, 1)
        putU16(out, 6, 1)
        putU16(out, 8, payload.size)
        payload.copyInto(out, HEADER_SIZE)
        return out
    }

    /** 0x39 payload: 00 b1 b2 vib taskId currentCount(u32) target(u32). b1 b2 = 00 01 means custom vib. */
    fun taskPayload(current: Int, target: Int, vib: Int, taskId: Int = TASK_ID): ByteArray {
        val p = ByteArray(13)
        p[0] = 0; p[1] = 0; p[2] = 1
        p[3] = vib.coerceIn(0, 255).toByte()
        p[4] = taskId.coerceIn(0, 255).toByte()
        putU32(p, 5, current.toLong())
        putU32(p, 9, target.toLong())
        return p
    }

    fun timePayload(epochSeconds: Long): ByteArray =
        ByteArray(7).also { putU32(it, 0, epochSeconds) }

    /** Same shape the ring sends after a hand reset: time u32 | 00 00 00 00 00 00 07 00 00 00 00 00. */
    fun resetPayload(epochSeconds: Long): ByteArray =
        ByteArray(4).also { putU32(it, 0, epochSeconds) } + hex("00 00 00 00 00 00 07 00 00 00 00 00")

    /** GUESS: battery percent = first payload byte of 0x06. */
    fun batteryPercent(payload: ByteArray): Int? = payload.firstOrNull()?.let { it.toInt() and 0xFF }?.takeIf { it in 0..100 }

    fun findRingPayload(vibrations: Int) = byteArrayOf(vibrations.coerceIn(1, 255).toByte())

    fun brightnessPayload(level: Int): ByteArray =
        hex("01 01 00 00 00 16 00 08 00 00 00 00") + byteArrayOf(level.coerceIn(0, 255).toByte())

    /** Commands the original app sent at connect (except 0x39, which would overwrite the ring's count, and 0x1A). */
    fun initCommands(nowEpochSeconds: Long): List<Pair<Int, ByteArray>> = listOf(
        Cmd.C25 to ByteArray(0),
        Cmd.C45 to byteArrayOf(3),
        Cmd.SET_TIME to timePayload(nowEpochSeconds),
        Cmd.C03 to byteArrayOf(0, 0),
        Cmd.C31 to ByteArray(10),
        Cmd.C35 to ByteArray(0),
        Cmd.C37 to ByteArray(0),
        Cmd.HISTORY to byteArrayOf(0),
        Cmd.C3D to byteArrayOf(1),
    )

    /** 0x33 payload: ts u32 | 00 00 | count u32 | taskId u8. Returns the ring's running count. */
    fun tapCount(payload: ByteArray): Int? =
        if (payload.size >= 10) u32(payload, 6).toInt() else null

    /** 0x33 payload: the ring's timestamp (u32 at offset 0, epoch seconds as set by 0x01). 0 = none. */
    fun tapTime(payload: ByteArray): Long = if (payload.size >= 10) u32(payload, 0) else 0L

    /** 0x3B payload: count before a hand reset. GUESS: same layout as 0x33, else a bare u32. */
    fun resetCount(payload: ByteArray): Int? = when {
        payload.size >= 10 -> u32(payload, 6).toInt()
        payload.size >= 4 -> u32(payload, 0).toInt()
        else -> null
    }

    // ---- byte helpers ----
    fun putU16(b: ByteArray, at: Int, v: Int) {
        b[at] = (v and 0xFF).toByte(); b[at + 1] = ((v shr 8) and 0xFF).toByte()
    }

    fun putU32(b: ByteArray, at: Int, v: Long) {
        for (i in 0..3) b[at + i] = ((v shr (8 * i)) and 0xFF).toByte()
    }

    fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

    fun u32(b: ByteArray, at: Int): Long {
        var v = 0L
        for (i in 0..3) v = v or ((b[at + i].toLong() and 0xFF) shl (8 * i))
        return v
    }

    fun hex(s: String): ByteArray {
        val clean = s.filter { it.isLetterOrDigit() }
        require(clean.length % 2 == 0) { "odd hex length" }
        return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}

class Frame(val cmd: Int, val payload: ByteArray, val raw: ByteArray)

/**
 * Joins notifications into frames. Long replies (history, records) arrive in several parts:
 * the first part has the header with the full length, the following parts are bare data.
 */
class FrameAssembler {
    private var buf = ByteArray(0)

    fun feed(chunk: ByteArray): List<Frame> {
        val startsFrame = chunk.size >= 2 && chunk[0] == 0xFE.toByte() && chunk[1] == 0xFC.toByte()
        buf = if (buf.isEmpty() || startsFrame) chunk.copyOf() else buf + chunk
        val out = mutableListOf<Frame>()
        while (buf.size >= Protocol.HEADER_SIZE) {
            if (buf[0] != 0xFE.toByte() || buf[1] != 0xFC.toByte()) { buf = ByteArray(0); break }
            val len = Protocol.u16(buf, 8)
            val total = Protocol.HEADER_SIZE + len
            if (buf.size < total) break
            out += Frame(Protocol.u16(buf, 2), buf.copyOfRange(Protocol.HEADER_SIZE, total), buf.copyOfRange(0, total))
            buf = buf.copyOfRange(total, buf.size)
        }
        return out
    }
}
