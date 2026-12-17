package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class V3GroupMembershipTest {
    @Test fun retiredSessionCannotCancelReplacementGroup() {
        val groups = V3GroupMembership<String>()
        val old = Any(); val fresh = Any()
        val oldRun = V3GroupRun(0)
        val newRun = V3GroupRun(1)
        groups.start(oldRun, mapOf(old to "old"))
        groups.clear()
        groups.start(newRun, mapOf(fresh to "new"))
        assertTrue(groups.cancelFrom(old).isEmpty())
        assertFalse(newRun.cancelled)
        assertTrue(groups.cancelFrom(fresh).isEmpty())
        assertTrue(newRun.cancelled)
    }
    @Test fun failureSnapshotCannotSwitchToNewMembersDuringReconnect() {
        val groups = V3GroupMembership<String>()
        val failed = Any(); val peer = Any()
        groups.start(V3GroupRun(0), mapOf(failed to "old-failed", peer to "old-peer"))
        val captured = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val targets = AtomicReference<List<String>>()
        val worker = Thread {
            val snapshot = groups.cancelFrom(failed)
            captured.countDown()
            if (resume.await(5, TimeUnit.SECONDS)) targets.set(snapshot)
        }
        worker.start()
        try {
            assertTrue(captured.await(5, TimeUnit.SECONDS))
            groups.clear()
            val fresh = V3GroupRun(1)
            groups.start(fresh, mapOf(Any() to "new-peer"))
            resume.countDown()
            worker.join(5000)
            assertFalse(worker.isAlive)
            assertEquals(listOf("old-peer"), targets.get())
            assertFalse(fresh.cancelled)
        } finally { resume.countDown(); worker.join(5000) }
    }
    @Test fun oneThroughSixCancelOnlyTheirOwnPeers() {
        for (count in 1..6) {
            val groups = V3GroupMembership<Int>()
            val tokens = (1..count).map { Any() }
            val members = tokens.withIndex().associate { it.value to it.index }
            val run = V3GroupRun(0)
            groups.start(run, members)
            assertEquals((1 until count).toList(), groups.cancelFrom(tokens.first()))
            assertTrue(run.cancelled)
            groups.clear()
            assertTrue(groups.cancelFrom(tokens.first()).isEmpty())
        }
    }
    @Test fun inputMapChangesAndUnknownFailuresCannotAffectMembership() {
        val groups = V3GroupMembership<String>()
        val token = Any(); val peer = Any()
        val input = mutableMapOf(token to "a", peer to "b")
        val run = V3GroupRun(0)
        groups.start(run, input)
        input.clear()
        assertTrue(groups.cancelFrom(Any()).isEmpty())
        assertFalse(run.cancelled)
        assertEquals(listOf("b"), groups.cancelFrom(token))
    }
}
