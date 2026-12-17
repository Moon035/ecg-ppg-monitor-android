package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class V3IngressGateTest {
    @Test fun preConfirmationPacketsRemainBudgeted() {
        val gate=V3IngressGate(2)
        assertEquals(V3IngressGate.Result.ACCEPT,gate.reserve(82))
        assertEquals(V3IngressGate.Result.ACCEPT,gate.reserve(82))
        assertEquals(V3IngressGate.Result.OVERFLOW,gate.reserve(82))
        gate.release()
        assertEquals(V3IngressGate.Result.CLOSED,gate.reserve(82))
    }
    @Test fun consumedPacketsFreeCapacity() {
        val gate=V3IngressGate(1)
        repeat(10000) {
            assertEquals(V3IngressGate.Result.ACCEPT,gate.reserve(82)); gate.release()
        }
        gate.close(); assertEquals(V3IngressGate.Result.CLOSED,gate.reserve(82))
    }
    @Test fun concurrentOffersProduceOneOverflow() {
        val gate=V3IngressGate(256); val accepted=AtomicInteger(); val overflow=AtomicInteger()
        val threads=(1..8).map { Thread {
            repeat(1000) { when(gate.reserve(82)) {
                V3IngressGate.Result.ACCEPT -> accepted.incrementAndGet()
                V3IngressGate.Result.OVERFLOW -> overflow.incrementAndGet()
                else -> Unit
            } }
        }.apply { start() } }
        threads.forEach { it.join() }
        assertEquals(256,accepted.get()); assertEquals(1,overflow.get())
    }
    @Test fun malformedLengthClosesGate() {
        for(size in listOf(0,245)) {
            val gate=V3IngressGate()
            assertEquals(V3IngressGate.Result.OVERFLOW,gate.reserve(size))
            assertEquals(V3IngressGate.Result.CLOSED,gate.reserve(82))
        }
    }
}
