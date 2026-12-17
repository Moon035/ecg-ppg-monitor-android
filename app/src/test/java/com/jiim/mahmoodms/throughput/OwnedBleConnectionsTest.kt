package com.jiim.mahmoodms.throughput

import org.junit.Assert.*
import org.junit.Test

class OwnedBleConnectionsTest {
    @Test fun unrelatedConnectionsCannotCompleteTheSelectedGroup() {
        val connections=OwnedBleConnections<String>()
        val expected=(1..5).map { "sensor$it" }
        (1..4).forEach {
            connections.register("handle$it","sensor$it")
            connections.update("handle$it",OwnedBleConnections.State.CONNECTED)
        }
        connections.update("other-app-handle",OwnedBleConnections.State.CONNECTED)
        assertEquals(4,connections.count())
        assertFalse(connections.allConnected(expected))
        connections.register("handle5","sensor5")
        assertTrue(connections.pending("handle5"))
        assertFalse(connections.allConnected(expected))
        connections.update("handle5",OwnedBleConnections.State.CONNECTED)
        assertTrue(connections.allConnected(expected))
    }
    @Test fun equalCountsDoNotSubstituteForMatchingAddresses() {
        val connections=OwnedBleConnections<String>()
        connections.register("h","different")
        connections.update("h",OwnedBleConnections.State.CONNECTED)
        assertFalse(connections.allConnected(listOf("selected")))
    }
    @Test fun disconnectAndLateCallbacksDoNotRestoreClosedConnections() {
        val connections=OwnedBleConnections<String>()
        connections.register("old","sensor")
        connections.update("old",OwnedBleConnections.State.CONNECTED)
        connections.update("old",OwnedBleConnections.State.DISCONNECTED)
        assertFalse(connections.connected("old"))
        connections.remove("old")
        connections.register("new","sensor")
        connections.update("old",OwnedBleConnections.State.CONNECTED)
        assertFalse(connections.allConnected(listOf("sensor")))
        connections.update("new",OwnedBleConnections.State.CONNECTED)
        assertTrue(connections.allConnected(listOf("sensor")))
    }
}
