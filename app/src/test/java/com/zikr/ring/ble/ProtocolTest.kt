package com.zikr.ring.ble

import com.zikr.ring.ble.Protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocolTest {
    @Test fun taskFrameMatchesCapture() {
        val f = Protocol.frame(Protocol.Cmd.TASK, Protocol.taskPayload(current = 0, target = 10, vib = 10))
        assertEquals("FE FC 39 00 01 00 01 00 0D 00 00 00 01 0A 07 00 00 00 00 0A 00 00 00", f.toHex())
    }

    @Test fun target1000FitsU32() {
        val p = Protocol.taskPayload(300, 1000, 0)
        assertEquals(300L, Protocol.u32(p, 5))
        assertEquals(1000L, Protocol.u32(p, 9))
    }

    @Test fun tapCountParsed() {
        // ts | 00 00 | count=1001 | taskId 7
        val payload = Protocol.hex("11 22 33 44 00 00 E9 03 00 00 07")
        assertEquals(1001, Protocol.tapCount(payload))
    }

    @Test fun assemblerSplitsAndJoins() {
        val a = FrameAssembler()
        val tap = Protocol.frame(Protocol.Cmd.TAP, Protocol.hex("11 22 33 44 00 00 05 00 00 00 07"))
        val long = Protocol.frame(Protocol.Cmd.HISTORY, ByteArray(30) { it.toByte() })
        assertEquals(1, a.feed(tap).size)
        assertEquals(0, a.feed(long.copyOfRange(0, 20)).size)
        val done = a.feed(long.copyOfRange(20, long.size))
        assertEquals(1, done.size)
        assertEquals(Protocol.Cmd.HISTORY, done[0].cmd)
        assertEquals(30, done[0].payload.size)
        assertEquals(2, a.feed(tap + tap).size)
    }

    @Test fun brightnessAndFind() {
        assertEquals("01 01 00 00 00 16 00 08 00 00 00 00 14", Protocol.brightnessPayload(20).toHex())
        assertEquals("0A", Protocol.findRingPayload(10).toHex())
    }

    @Test fun resetFrameShape() {
        val f = Protocol.frame(Protocol.Cmd.RESET_AFTER, Protocol.resetPayload(0x44332211))
        assertEquals("FE FC 3C 00 01 00 01 00 10 00 11 22 33 44 00 00 00 00 00 00 07 00 00 00 00 00", f.toHex())
    }

    @Test fun taskIdIsByte4() {
        assertEquals(3, Protocol.taskPayload(0, 20, 0, taskId = 3)[4].toInt())
    }
}
