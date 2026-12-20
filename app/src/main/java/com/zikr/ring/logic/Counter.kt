package com.zikr.ring.logic

/**
 * THE counting rule, and nothing else. Pure: no Bluetooth, no UI, no time.
 *
 * For every ring count reading R against the saved lastRingCount L:
 * - R > L: credit R − L, L = R
 * - R == L: nothing
 * - R < L: the ring was reset by hand: credit R, L = R
 * - L unknown (−1, a new ring or a fresh start): L = R, credit 0
 */
object Counter {
    data class Step(val ringCount: Int, val last: Int, val credit: Int, val newLast: Int, val wentDown: Boolean) {
        val delta get() = ringCount - last
    }

    fun read(last: Int, ringCount: Int): Step = when {
        ringCount < 0 -> Step(ringCount, last, 0, last, false)
        last < 0 -> Step(ringCount, last, 0, ringCount, false)
        ringCount >= last -> Step(ringCount, last, ringCount - last, ringCount, false)
        else -> Step(ringCount, last, ringCount, ringCount, true)
    }
}
