package com.jiim.mahmoodms.throughput.protocol

import com.jiim.mahmoodms.throughput.v3ui.V3RecordingState
import org.junit.Assert.*
import org.junit.Test

class V3RecordingStateTest {
    @Test fun oneThroughSixReadySensorsCanStartWithoutRateInput() {
        for (count in 1..6) {
            val addresses = (1..count).map { "sensor-$it" }
            val ui = V3RecordingState.from(addresses, addresses.associateWith { V3Phase.READY }, true)
            assertTrue(ui.recordEnabled)
            assertEquals("Start recording", ui.recordLabel)
        }
    }
    @Test fun partialOrUnexpectedGroupsCannotStart() {
        val expected = listOf("ECG", "PPG")
        assertFalse(V3RecordingState.from(expected, mapOf("ECG" to V3Phase.READY), true).recordEnabled)
        assertFalse(V3RecordingState.from(expected, mapOf("ECG" to V3Phase.READY,
            "PPG" to V3Phase.READY, "extra" to V3Phase.READY), true).recordEnabled)
    }
    @Test fun requestedStartCannotBeSentAgainBeforeWorkerRuns() {
        val ui = V3RecordingState.from(listOf("ECG"), mapOf("ECG" to V3Phase.READY), true, requested = true)
        assertEquals("Stop", ui.recordLabel)
        assertTrue(ui.recordEnabled)
        assertFalse(ui.connectionEnabled)
    }
    @Test fun finishingProtectsRecordingFromDisconnectAndDuplicateStop() {
        for (phase in listOf(V3Phase.STOP, V3Phase.DRAIN, V3Phase.AUDIT)) {
            val ui = V3RecordingState.from(listOf("ECG"), mapOf("ECG" to phase), true, requested = true)
            assertFalse(ui.recordEnabled)
            assertFalse(ui.connectionEnabled)
            assertEquals("Finishing…", ui.status)
        }
    }
    @Test fun stoppedAndFailedSessionsOfferReconnect() {
        for (phase in listOf(V3Phase.CLOSED, V3Phase.FAILED)) {
            val ui = V3RecordingState.from(listOf("ECG"), mapOf("ECG" to phase), true, requested = true)
            assertFalse(ui.recordEnabled)
            assertTrue(ui.connectionEnabled)
            assertTrue(ui.reconnect)
            assertEquals("Reconnect", ui.connectionLabel)
        }
    }
    @Test fun setupFailureOffersRecoveryAndBlocksStart() {
        val ui = V3RecordingState.from(listOf("ECG"), emptyMap(), false, attention = true)
        assertFalse(ui.recordEnabled)
        assertEquals("Reconnect", ui.connectionLabel)
        assertEquals("Needs attention", ui.status)
    }
}
