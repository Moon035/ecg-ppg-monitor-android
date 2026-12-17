package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test

class V3StopPolicyTest {
    @Test fun queuedAndStartingPeersAreCancelled() {
        for (p in listOf(V3Phase.READY,V3Phase.START,V3Phase.CONFIRM,V3Phase.CLOCK_WRITE,V3Phase.CLOCK_READ))
            assertEquals(V3StopPolicy.Action.ABORT_START,V3StopPolicy.decide(p,V3Phase.START))
    }
    @Test fun runningPeersDrainWithoutOverlappingGattRequests() {
        assertEquals(V3StopPolicy.Action.SEND_STOP,V3StopPolicy.decide(V3Phase.RUN,V3Phase.RUN))
        assertEquals(V3StopPolicy.Action.DEFER_UNTIL_IDLE,V3StopPolicy.decide(V3Phase.HEALTH,V3Phase.RUN))
        assertTrue(V3Phase.HEALTH.active)
        for (p in listOf(V3Phase.CLOCK_WRITE,V3Phase.CLOCK_READ))
            assertEquals(V3StopPolicy.Action.DEFER_UNTIL_IDLE,V3StopPolicy.decide(p,V3Phase.RUN))
        for (p in listOf(V3Phase.STOP,V3Phase.DRAIN,V3Phase.AUDIT,V3Phase.CLOSED,V3Phase.FAILED))
            assertEquals(V3StopPolicy.Action.NONE,V3StopPolicy.decide(p,V3Phase.RUN))
    }
}
