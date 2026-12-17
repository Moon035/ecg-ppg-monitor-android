package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test

class V3LiveBufferTest {
    @Test fun fiveSecondWindowAt500HzIsRetained() {
        val buffer = V3LiveBuffer()
        for (i in 0..3000) buffer.append(block(i * 2000L), i.toLong())
        val points = buffer.snapshot().points
        assertEquals(2501, points.size)
        assertEquals(1_000_000L, points.first().tickUs)
        assertEquals(6_000_000L, points.last().tickUs)
    }
    private fun block(tick: Long, value: Int = 7) = V3SampleBlock(0,1,0,0,tick,1,1,listOf(DeviceSample(0,value)))
    @Test fun boundedHistoryKeepsOrderAndTotal() {
        val buffer = V3LiveBuffer(4)
        for(i in 0..9) buffer.append(block(i.toLong()),i.toLong())
        val result=buffer.snapshot()
        assertEquals(listOf(6L,7L,8L,9L),result.points.map { it.tickUs })
        assertEquals(10L,result.total); assertEquals(9L,result.receivedNs)
    }
    @Test fun windowDoesNotModifyPreviouslyReturnedSnapshot() {
        val buffer=V3LiveBuffer()
        buffer.append(block(1),3)
        val old=buffer.snapshot()
        buffer.append(block(6_000_002),4)
        assertEquals(listOf(6_000_002L),buffer.snapshot().points.map { it.tickUs })
        assertEquals(1L,old.points.single().tickUs)
    }
    @Test fun fiveDevicesHaveIndependentHistories() {
        val buffers=List(5) { V3LiveBuffer() }
        buffers.forEachIndexed { i,b -> b.append(block(100L+i,i),5) }
        assertEquals((0..4).toList(),buffers.map { it.snapshot().points.single().value })
    }
    @Test fun concurrentSnapshotsDoNotLoseProducerSamples() {
        val buffer=V3LiveBuffer(32)
        val producer=Thread { for(i in 0..9999) buffer.append(block(i.toLong()),i.toLong()) }
        producer.start()
        repeat(1000) {
            val points=buffer.snapshot().points
            assertTrue(points.zipWithNext().all { (a,b) -> b.tickUs > a.tickUs })
        }
        producer.join()
        assertEquals(10_000L,buffer.snapshot().total)
    }
    @Test fun emptyBufferIsExplicit() { assertTrue(V3LiveBuffer().snapshot().points.isEmpty()) }
}
