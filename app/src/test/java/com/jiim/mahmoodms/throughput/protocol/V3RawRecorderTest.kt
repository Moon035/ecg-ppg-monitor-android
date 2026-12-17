package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.StringWriter
import java.io.Writer

class V3RawRecorderTest {
    private fun ppgPacket(sequence: Int = 0, index: Int = 0, tick: Int = 100): ByteArray {
        return packet(sequence, index, tick).copyOf(36).apply { this[27] = 2 }
    }
    @Test fun acceptsPpgAndLocksItsFormat() {
        val rows = StringWriter()
        val r = V3RawRecorder(StringWriter(), rows, format = 0)
        assertNull(r.sampleFormat)
        assertTrue(r.confirmStart())
        assertTrue(r.receive(ppgPacket(), 1))
        assertTrue(r.receive(ppgPacket(1, 1, 10100), 2))
        assertEquals(2, r.sampleFormat)
        assertTrue(rows.toString().contains("\t-1\t10100\t"))
        assertFalse(r.receive(packet(2, 2, 20100), 3))
        assertEquals("unexpected-channel-format", r.failure)
        assertEquals(2L, r.acceptedSamples)
    }
    @Test fun autoFormatAlsoLocksEcgAndRejectsSwitchToPpg() {
        val r = V3RawRecorder(StringWriter(), StringWriter(), format = 0)
        r.confirmStart()
        assertTrue(r.receive(packet(), 1))
        assertEquals(1, r.sampleFormat)
        assertFalse(r.receive(ppgPacket(1, 1, 10100), 2))
    }
    @Test fun malformedFirstPacketDoesNotSelectFormat() {
        val r = V3RawRecorder(StringWriter(), StringWriter(), format = 0)
        r.confirmStart()
        assertFalse(r.receive(ppgPacket().apply { this[27] = 3 }, 1))
        assertNull(r.sampleFormat)
    }
    private fun packet(sequence: Int = 0, index: Int = 0, tick: Int = 100): ByteArray {
        val b = ByteArray(37)
        b[0] = 3; b[1] = 1; b[4] = 1; b[24] = 1; b[26] = 1; b[27] = 1; b[28] = 32
        fun put(offset: Int, value: Int) { for (i in 0..3) b[offset+i] = (value ushr (8*i)).toByte() }
        put(8, sequence); put(12, index); put(16, tick)
        b[34] = 0xff.toByte(); b[35] = 0xff.toByte(); b[36] = 0xff.toByte()
        return b
    }
    @Test fun preservesExactTicksAndRawValues() {
        val raw = StringWriter(); val rows = StringWriter(); val r = V3RawRecorder(raw, rows)
        assertFalse(r.receive(packet(), 1)); assertTrue(r.confirmStart())
        assertTrue(r.receive(packet(), 1)); assertTrue(r.receive(packet(1,1,4100),2))
        assertEquals(2L,r.acceptedSamples)
        assertTrue(rows.toString().contains("1\t0\t0\t1\t-1\t100\t1\t0"))
        assertTrue(rows.toString().contains("4100\t2"))
        r.close(); assertFalse(r.receive(packet(),3))
    }
    @Test fun duplicateAndMissingPacketsFailClosed() {
        for (sequence in listOf(0,2)) {
            val r=V3RawRecorder(StringWriter(),StringWriter()); r.confirmStart()
            assertTrue(r.receive(packet(),1)); assertFalse(r.receive(packet(sequence,1,4100),2))
            assertEquals("packet-sequence",r.failure); assertFalse(r.confirmStart())
        }
    }
    @Test fun rejectedPacketsStayInRawJournal() {
        val raw=StringWriter(); val r=V3RawRecorder(raw,StringWriter()); r.confirmStart()
        assertFalse(r.receive(byteArrayOf(1,2),8)); assertTrue(raw.toString().contains("8\t0102"))
        assertEquals(0L,r.acceptedSamples)
    }
    @Test fun timeStreamAndSampleMismatchAreRejected() {
        for (mode in 0..3) {
            val r=V3RawRecorder(StringWriter(),StringWriter()); r.confirmStart(); r.receive(packet(),10)
            val next=packet(1,if(mode==0) 2 else 1,if(mode==1) 100 else 4100)
            if(mode==2) next[4]=2
            assertFalse(r.receive(next,if(mode==3) 9 else 11))
        }
    }
    @Test fun writerFailureDoesNotAdvanceCounters() {
        val broken=object: Writer() {
            var writes=0
            override fun write(c: CharArray, off: Int, len: Int) { if(++writes>1) throw IOException("full") }
            override fun flush() {}
            override fun close() {}
        }
        val r=V3RawRecorder(StringWriter(),broken); r.confirmStart()
        assertFalse(r.receive(packet(),1)); assertEquals(0L,r.acceptedPackets)
        assertEquals(V3RawRecorder.State.FAILED,r.state)
    }
    @Test fun gapAndInvalidTimingAreNotSilentlyAccepted() {
        for (flag in listOf(1,4)) {
            val r=V3RawRecorder(StringWriter(),StringWriter()); r.confirmStart()
            val bytes=packet(); bytes[2]=flag.toByte()
            assertFalse(r.receive(bytes,1)); assertEquals("timing-or-gap-flag",r.failure)
        }
    }
    @Test fun partialBlockRetainsItsFlag() {
        val rows=StringWriter(); val r=V3RawRecorder(StringWriter(),rows); r.confirmStart()
        val bytes=packet(); bytes[2]=2
        assertTrue(r.receive(bytes,1)); assertTrue(rows.toString().endsWith("\t2\n"))
    }
    @Test fun headerAndCloseFailuresRemainVisible() {
        val broken=object: Writer() {
            override fun write(c: CharArray, off: Int, len: Int) { throw IOException("header") }
            override fun flush() {}
            override fun close() { throw IOException("close") }
        }
        val r=V3RawRecorder(broken,StringWriter())
        assertFalse(r.confirmStart()); assertNotNull(r.failure)
        val first=r.failure; r.close(); assertEquals(first,r.failure)
        assertEquals(V3RawRecorder.State.CLOSED,r.state)
    }
}
