package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch

class V3GroupRunTest {
    @Test fun cancellationDoesNotWaitForInFlightWork() {
        val run = V3GroupRun(1)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val worker = Thread { run.whileActive { entered.countDown(); release.await() } }
        worker.start()
        try {
            assertTrue(entered.await(2, java.util.concurrent.TimeUnit.SECONDS))
            Thread { run.cancel(); cancelled.countDown() }.start()
            assertTrue(cancelled.await(1, java.util.concurrent.TimeUnit.SECONDS))
            assertFalse(run.whileActive { fail("Queued start executed") })
        } finally { release.countDown(); worker.join(2000) }
    }
    @Test fun cancellationRejectsQueuedStarts() {
        val run = V3GroupRun(1)
        var starts = 0
        val queued = { run.whileActive { starts++ } }
        run.cancel()
        assertFalse(queued())
        assertEquals(0, starts)
    }
    @Test fun failureDuringFirstStartCancelsRemainingStarts() {
        val run = V3GroupRun(1)
        run.whileActive { run.cancel() }
        assertFalse(run.whileActive { fail("Peer started after group failure") })
    }
    @Test fun cancellationIsVisibleAcrossWorkers() {
        val run = V3GroupRun(1)
        val ready = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        var started = true
        val peer = Thread { ready.countDown(); cancelled.await(); started = run.whileActive {} }
        peer.start(); ready.await(); run.cancel(); cancelled.countDown(); peer.join()
        assertFalse(started)
    }
}
