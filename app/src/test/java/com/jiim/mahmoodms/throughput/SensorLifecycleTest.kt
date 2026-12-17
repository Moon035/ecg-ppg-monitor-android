package com.jiim.mahmoodms.throughput

import com.jiim.mahmoodms.throughput.protocol.V3GroupGate
import com.jiim.mahmoodms.throughput.protocol.V3Phase
import org.junit.Assert.*
import org.junit.Test

class SensorLifecycleTest {
    @Test fun oneThroughSixRequireEverySelectedDevice() {
        for (size in 1..6) {
            val ids = (1..size).map { "sensor-$it" }
            val registry = OwnedBleConnections<String>()
            val gate = V3GroupGate()
            assertTrue(SensorGroupPolicy.valid(ids))
            ids.forEach { registry.register(it, it) }
            assertFalse(registry.allConnected(ids))
            ids.dropLast(1).forEach { registry.update(it, OwnedBleConnections.State.CONNECTED) }
            assertFalse(registry.allConnected(ids))
            assertEquals(V3GroupGate.Action.WAIT, gate.decide(ids, ids.dropLast(1).map { it to V3Phase.READY }))
            registry.update(ids.last(), OwnedBleConnections.State.CONNECTED)
            assertTrue(registry.allConnected(ids))
            assertEquals(V3GroupGate.Action.START, gate.decide(ids, ids.map { it to V3Phase.READY }))
            gate.reset()
            assertEquals(V3GroupGate.Action.START, gate.decide(ids, ids.map { it to V3Phase.READY }))
        }
    }
    @Test fun rejectEmptyDuplicateAndOversizedSelections() {
        for (ids in listOf(emptyList(), listOf("a", "a"), listOf(""), (1..7).map { "$it" })) {
            assertFalse(SensorGroupPolicy.valid(ids))
            assertEquals(V3GroupGate.Action.WAIT, V3GroupGate().decide(ids, ids.map { it to V3Phase.READY }))
        }
    }
    @Test fun cancellationClosesConnectingAndConnectedHandlesOnce() {
        val registry = OwnedBleConnections<String>()
        val released = mutableListOf<String>()
        registry.register("connecting", "ECG")
        registry.register("connected", "PPG")
        registry.update("connected", OwnedBleConnections.State.CONNECTED)
        assertTrue(registry.active())
        assertTrue(registry.releaseAll { released.add(it) })
        assertTrue(registry.releaseAll { released.add(it) })
        assertEquals(setOf("connecting", "connected"), released.toSet())
        assertEquals(2, released.size)
        registry.update("connecting", OwnedBleConnections.State.CONNECTED)
        assertFalse(registry.active())
        assertFalse(registry.contains("connecting"))
    }
    @Test fun cleanupFailureDoesNotSkipOtherHandles() {
        val registry = OwnedBleConnections<String>()
        val attempted = mutableSetOf<String>()
        (1..6).forEach { registry.register("$it", "$it") }
        assertFalse(registry.releaseAll { attempted.add(it); if (it == "2") error("close failed") })
        assertEquals(6, attempted.size)
        assertTrue(registry.handles().isEmpty())
    }
}
