package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test

class V3ClockBoundsTest {
    @Test fun retainsAsymmetricDelayUncertainty() {
        val bounds = V3ClockBounds.estimate(1_000_000, 100, 200, 1_500_000)!!
        assertEquals(900_000L, bounds.earliestOffsetNs)
        assertEquals(1_300_000L, bounds.latestOffsetNs)
    }
    @Test fun negativeOffsetIsValid() {
        val bounds = V3ClockBounds.estimate(100, 10, 10, 200)!!
        assertEquals(-9900L, bounds.earliestOffsetNs)
        assertEquals(-9800L, bounds.latestOffsetNs)
    }
    @Test fun rejectsImpossibleOrderAndOverflow() {
        assertNull(V3ClockBounds.estimate(200, 1, 1, 100))
        assertNull(V3ClockBounds.estimate(0, 2, 1, 10000))
        assertNull(V3ClockBounds.estimate(0, 1, 10, 1000))
        assertNull(V3ClockBounds.estimate(0, Long.MAX_VALUE, Long.MAX_VALUE, 1000))
    }
}
