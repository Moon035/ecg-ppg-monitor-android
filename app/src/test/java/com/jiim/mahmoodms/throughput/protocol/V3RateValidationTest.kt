package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class V3RateValidationTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun reading(i: Int): V3ClockExchange.Reading {
        val bytes=ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
            .put(byteArrayOf(3,1,2,0)).putInt(i+1)
            .putLong(1000+i*4_000_000L).putLong(3_001_000+i*4_000_000L)
            .putLong(1).putLong(2).array()
        val send=1_000_000_000L+i*3_996_000_000L
        return V3ClockExchange.decode(bytes,i+1,send,send+2_999_000_000L)!!
    }
    @Test fun allowedRateDifferenceSurvivesDecodeAndLiveValidation() {
        val r=reading(0)
        assertTrue(r.bounds.earliestOffsetNs > r.bounds.latestOffsetNs)
        val clock=V3LiveClock(3000.0)
        assertTrue(clock.observe(r))
        val m=clock.map(r.deviceReceiveUs,r.hostReceiveNs)
        assertNotNull(m.hostNs)
        assertTrue(1_001_000_000L in m.lowerHostNs!!..m.upperHostNs!!)
    }
    @Test fun insufficientRateAllowanceStillRejectsImpossibleExchange() {
        assertFalse(V3LiveClock(0.0).observe(reading(0)))
        assertFalse(V3ClockEnvelope(0.0).add(reading(0)))
    }
    @Test fun crossedNominalTermsRoundTripThroughStorageAndOfflineReader() {
        val directory=File(temporary.root,"session")
        val storage=V3SessionStorage(directory,"synthetic") {}
        storage.prepare(); storage.start(1)
        (0..3).forEach { storage.clock(reading(it)) }
        storage.finish("test",false,"unavailable")
        val records=V3ClockFileReader.read(directory,3000.0)
        assertEquals(4,records.size)
        val envelope=V3ClockEnvelope(3000.0)
        records.forEach { assertTrue(envelope.add(it)) }
        assertNotNull(envelope.map(4_001_000L))
    }
}
