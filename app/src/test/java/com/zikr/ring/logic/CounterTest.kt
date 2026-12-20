package com.zikr.ring.logic

import org.junit.Assert.assertEquals
import org.junit.Test

class CounterTest {
    @Test fun higherCreditsTheDifference() = assertEquals(Counter.Step(384, 300, 84, 384, false), Counter.read(300, 384))
    @Test fun sameCreditsNothing() = assertEquals(0, Counter.read(300, 300).credit)
    @Test fun lowerIsAResetAndCreditsTheReading() = assertEquals(Counter.Step(60, 3300, 60, 60, true), Counter.read(3300, 60))
    @Test fun unknownBaselineCreditsNothing() = assertEquals(Counter.Step(57, -1, 0, 57, false), Counter.read(-1, 57))
    @Test fun zeroAfterResetCreditsNothing() = assertEquals(Counter.Step(0, 40, 0, 0, true), Counter.read(40, 0))
}
