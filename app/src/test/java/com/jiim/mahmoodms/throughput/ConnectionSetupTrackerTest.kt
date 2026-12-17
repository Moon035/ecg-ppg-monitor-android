package com.jiim.mahmoodms.throughput

import org.junit.Assert.*
import org.junit.Test

class ConnectionSetupTrackerTest {
    @Test fun connectionTimesOutOnceAtItsDeadline() {
        val tracker = ConnectionSetupTracker<String>()
        val ticket = tracker.begin("a", 100)
        assertEquals(15_100L, ticket.deadlineMs)
        assertFalse(tracker.expire(ticket, 15_099))
        assertTrue(tracker.expire(ticket, 15_100))
        assertFalse(tracker.expire(ticket, 15_101))
        assertNull(tracker.connected("a", 15_102))
    }
    @Test fun discoveryHasAnIndependentDeadlineAndInvalidatesConnectionTimer() {
        val tracker = ConnectionSetupTracker<String>()
        val connection = tracker.begin("a", 0)
        val discovery = tracker.connected("a", 14_000)!!
        assertEquals(24_000L, discovery.deadlineMs)
        assertFalse(tracker.expire(connection, 15_000))
        assertNull(tracker.connected("a", 20_000))
        assertFalse(tracker.expire(discovery, 23_999))
        assertTrue(tracker.expire(discovery, 24_000))
        assertFalse(tracker.discovered("a", 24_001))
    }
    @Test fun completedDiscoveryIgnoresDuplicateCallbacksAndTimers() {
        val tracker = ConnectionSetupTracker<String>()
        val connection = tracker.begin("a", 0)
        assertFalse(tracker.discovered("a", 1))
        val discovery = tracker.connected("a", 2)!!
        assertTrue(tracker.discovered("a", 3))
        assertFalse(tracker.discovered("a", 4))
        assertFalse(tracker.expire(connection, 100_000))
        assertFalse(tracker.expire(discovery, 100_000))
    }
    @Test fun expiredCallbacksCannotExtendEitherDeadline() {
        val tracker = ConnectionSetupTracker<String>()
        val connection = tracker.begin("a", 0)
        assertNull(tracker.connected("a", 15_000))
        assertTrue(tracker.expire(connection, 15_000))
        tracker.begin("a", 20_000)
        val discovery = tracker.connected("a", 21_000)!!
        assertFalse(tracker.discovered("a", 31_000))
        assertTrue(tracker.expire(discovery, 31_000))
    }
    @Test fun cancelledOrReplacedTicketsCannotCloseNewConnections() {
        val tracker = ConnectionSetupTracker<String>()
        val old = tracker.begin("a", 0)
        tracker.cancel("a")
        val replacement = tracker.begin("a", 0)
        assertFalse(tracker.expire(old, 15_000))
        assertTrue(tracker.expire(replacement, 15_000))
        val pending = tracker.begin("b", 0)
        tracker.cancel("b")
        tracker.cancel("b")
        assertFalse(tracker.expire(pending, 15_000))
    }
    @Test fun eachOfSixDevicesHasIndependentSetupState() {
        for (count in 1..6) {
            val tracker = ConnectionSetupTracker<Int>()
            val tickets = (1..count).map { tracker.begin(it, 0) }
            (2..count).forEach { handle ->
                val discovery = tracker.connected(handle, 100)!!
                assertTrue(tracker.discovered(handle, 200))
                assertFalse(tracker.expire(discovery, 100_000))
            }
            assertTrue(tracker.expire(tickets.first(), 15_000))
        }
    }
}
