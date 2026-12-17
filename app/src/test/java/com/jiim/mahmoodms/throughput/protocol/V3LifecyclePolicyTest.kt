package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test

class V3LifecyclePolicyTest {
    @Test fun missingSamplesExpireEvenWhenClockExchangeKeepsWorking() {
        val watchdog = V3SampleWatchdog()
        assertFalse(watchdog.expired(5000))
        watchdog.received(100)
        assertFalse(watchdog.expired(2099)); assertTrue(watchdog.expired(2100))
        watchdog.received(2100); assertFalse(watchdog.expired(2101))
    }
    @Test fun disposalDoesNotRequireLiveRecorderWorker() {
        val events = mutableListOf<String>()
        val owner = V3ConnectionOwner({ events.add("disconnect") }, { events.add("close") })
        // Recording may already be CLOSED; connection ownership remains separate.
        owner.release(); owner.release()
        assertEquals(listOf("disconnect", "close"), events)
    }
    @Test fun closeRunsEvenWhenDisconnectThrows() {
        var closed = 0
        val owner = V3ConnectionOwner({ throw IllegalStateException("adapter off") }, { closed++ })
        try { owner.release(); fail() } catch (_: IllegalStateException) {}
        owner.release(); assertEquals(1, closed)
    }
    @Test fun durationDeadlineIsNotResetByClockExchange() {
        val deadline = V3RecordingDeadline()
        assertFalse(deadline.expired(Long.MAX_VALUE))
        deadline.start(100); deadline.start(10000)
        assertFalse(deadline.expired(99))
        assertFalse(deadline.expired(100 + V3RecordingPolicy.MAX_DURATION_MS - 1))
        assertTrue(deadline.expired(100 + V3RecordingPolicy.MAX_DURATION_MS))
    }
    @Test fun hourFitsBothExportBudgets() {
        assertTrue(V3RecordingPolicy.MAX_DURATION_MS / 1000 * 250 + 250 < V3RecordingPolicy.MAX_SAMPLES)
        assertTrue(V3RecordingPolicy.MAX_DURATION_MS / 10000 + 3 < V3RecordingPolicy.MAX_CLOCK_EXCHANGES)
    }
    @Test fun terminalPhasesAreNotActive() {
        assertTrue(V3Phase.CLOSED.terminal); assertTrue(V3Phase.FAILED.terminal)
        assertFalse(V3Phase.CLOSED.active); assertFalse(V3Phase.FAILED.active)
        assertTrue(V3Phase.CLOCK_READ.active); assertTrue(V3Phase.DRAIN.active)
        assertFalse(V3Phase.READY.active)
    }
}
