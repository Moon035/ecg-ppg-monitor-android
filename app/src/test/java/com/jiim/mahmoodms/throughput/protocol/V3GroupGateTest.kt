package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class V3GroupGateTest {
    @Test fun requiresEverySelectedDeviceReady() {
        val gate = V3GroupGate()
        assertEquals(V3GroupGate.Action.WAIT, gate.decide(listOf("a", "b"), listOf("a" to V3Phase.READY)))
        assertEquals(V3GroupGate.Action.WAIT, gate.decide(listOf("a", "b"), listOf("a" to V3Phase.READY, "b" to V3Phase.MTU)))
        assertEquals(V3GroupGate.Action.START, gate.decide(listOf("a", "b"), listOf("a" to V3Phase.READY, "b" to V3Phase.READY)))
        assertEquals(V3GroupGate.Action.STOP, gate.decide(listOf("a", "b"), listOf("a" to V3Phase.READY, "b" to V3Phase.READY)))
    }
    @Test fun mixedActiveStatesStopWithoutStartingIdlePeers() {
        assertEquals(V3GroupGate.Action.STOP, V3GroupGate().decide(listOf("a", "b"), listOf("a" to V3Phase.RUN, "b" to V3Phase.FAILED)))
        assertEquals(V3GroupGate.Action.STOP, V3GroupGate().decide(listOf("a", "b"), listOf("a" to V3Phase.START, "b" to V3Phase.READY)))
    }
    @Test fun supportsFiveAndRejectsDuplicatesOrWrongMembers() {
        val ids = (1..5).map { "$it" }
        assertEquals(V3GroupGate.Action.START, V3GroupGate().decide(ids, ids.map { it to V3Phase.READY }))
        assertEquals(V3GroupGate.Action.WAIT, V3GroupGate().decide(listOf("a", "a"), listOf("a" to V3Phase.READY, "a" to V3Phase.READY)))
        assertEquals(V3GroupGate.Action.WAIT, V3GroupGate().decide(listOf("a"), listOf("b" to V3Phase.READY)))
    }
}
