package com.zikr.ring.logic

import com.zikr.ring.data.DayStateRow

/** Room row <-> [DayState]. Used by the engine and by the app-restart tests. */
fun DayState.toRow() = DayStateRow(
    0, date, ZikrLogic.encodeCounts(counts), extra, lastRingCount, needRingWrite, ringZikrId, ringTarget,
    writtenCount = -1, lastRingTime = lastRingTime, vibrated = ZikrLogic.encodeIds(vibrated),
    lastRingZikr = lastRingZikr, lastRingTs = lastRingTs, pendingLow = pendingLow, playing = playing, undo = ZikrLogic.encodeCredits(undo),
)

fun DayStateRow.toState() = DayState(
    date, ZikrLogic.decodeCounts(counts), extra, lastRingCount, needRingWrite, ringZikrId, ringTarget,
    lastRingTime, ZikrLogic.decodeIds(vibrated), lastRingZikr, lastRingTs, pendingLow, playing, ZikrLogic.decodeCredits(undo),
)
