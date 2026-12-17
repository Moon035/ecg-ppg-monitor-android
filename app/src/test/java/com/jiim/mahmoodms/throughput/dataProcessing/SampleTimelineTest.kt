package com.jiim.mahmoodms.throughput.dataProcessing

import org.junit.Assert.*
import org.junit.Test

class SampleTimelineTest {
    private fun clock(rate: Int) = SampleTimeline().apply { reset(rate) }

    @Test fun ecgUsesTwoMillisecondsAt500Hz() {
        val clock = clock(500)
        val first = clock.accept(0, 20, 1.0, 0.0)
        val next = clock.accept(1, 20, 1.052, 0.0)
        assertEquals(0.962, first.firstTime, 1e-9)
        assertEquals(0.002, next.firstTime - (first.firstTime + 19 / 500.0), 1e-9)
    }

    @Test fun legacy24msBackstepDoesNotMoveTheNewTimeline() {
        val oldLast = 1.0 - 0.004
        val oldNext = 1.052 - 20 * 0.004
        assertEquals(-0.024, oldNext - oldLast, 1e-9)
        val clock = clock(250)
        val first = clock.accept(0, 20, 1.0, 0.0)
        val next = clock.accept(1, 20, 1.052, 0.0)
        assertEquals(0.004, next.firstTime - (first.firstTime + 19 * 0.004), 1e-9)
    }

    @Test fun ppgArrivalAndRttChangesDoNotRepeatSampleTimes() {
        val clock = clock(100)
        val first = clock.accept(0, 4, 1.0, 20.0)
        val next = clock.accept(1, 4, 1.030, 100.0)
        assertEquals(0.010, next.firstTime - (first.firstTime + 0.030), 1e-9)
    }

    @Test fun missingPacketLeavesASampleGap() {
        val clock = clock(500)
        clock.accept(10, 20, 1.0, 0.0)
        val next = clock.accept(12, 20, 1.1, 0.0)
        assertEquals(1, next.missingPackets)
        assertEquals(40L, next.firstIndex)
        assertEquals("estimated_gap", next.status)
    }

    @Test fun sequenceWrapIsContinuous() {
        val clock = clock(100)
        clock.accept(255, 4, 1.0, 0.0)
        val next = clock.accept(0, 4, 1.04, 0.0)
        assertEquals(4L, next.firstIndex)
        assertEquals(0, next.missingPackets)
    }

    @Test fun lossAcrossSequenceWrapIsCounted() {
        val clock = clock(100)
        clock.accept(254, 4, 1.0, 0.0)
        val next = clock.accept(1, 4, 1.12, 0.0)
        assertEquals(2, next.missingPackets)
        assertEquals(12L, next.firstIndex)
    }

    @Test fun ambiguousSequenceInvalidatesTimesUntilRestart() {
        val clock = clock(100)
        clock.accept(10, 4, 1.0, 0.0)
        assertTrue(clock.accept(10, 4, 1.1, 0.0).firstTime.isNaN())
        assertTrue(clock.accept(11, 4, 1.2, 0.0).firstTime.isNaN())
        clock.reset(100)
        assertTrue(clock.accept(0, 4, 2.0, 0.0).firstTime.isFinite())
    }

    @Test fun reverseOrLargeSequenceJumpIsNotInventedAsAGap() {
        val clock = clock(100)
        clock.accept(20, 4, 1.0, 0.0)
        assertTrue(clock.accept(19, 4, 1.1, 0.0).firstTime.isNaN())
    }

    @Test fun changedPacketSizeInvalidatesTheEstimate() {
        val clock = clock(100)
        clock.accept(0, 4, 1.0, 0.0)
        assertTrue(clock.accept(1, 8, 1.1, 0.0).firstTime.isNaN())
    }

    @Test(expected = IllegalArgumentException::class)
    fun zeroRateIsRejected() { clock(0) }

    @Test fun channelsHaveIndependentTimelines() {
        val a = clock(500)
        val b = clock(100)
        a.accept(0, 20, 1.0, 0.0)
        b.accept(0, 4, 1.0, 0.0)
        assertEquals(20L, a.accept(1, 20, 1.04, 0.0).firstIndex)
        assertEquals(4L, b.accept(1, 4, 1.04, 0.0).firstIndex)
    }
}
