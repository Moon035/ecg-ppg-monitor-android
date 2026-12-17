package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test

class PpgAdcMetadataTest {
    @Test fun decodesAndConvertsSupportedProfiles() {
        val old = PpgAdcMetadata.decode(byteArrayOf(1, 14, 1, 1))!!
        val newer = PpgAdcMetadata.decode(byteArrayOf(1, 12, 2, 2))!!
        assertEquals(0.45, old.voltage(2048)!!, 1e-12)
        assertNull(newer.voltage(2048))
        assertEquals(1.65, newer.voltage(2048, 3.3)!!, 1e-12)
        val half = PpgAdcMetadata.decode(byteArrayOf(1, 12, 2, 3))!!
        assertEquals(0.825, half.voltage(2048, 3.3)!!, 1e-12)
        assertNull(half.voltage(2048))
    }
    @Test fun rejectsUnknownAndMalformedMetadata() {
        assertNull(PpgAdcMetadata.decode(byteArrayOf()))
        assertNull(PpgAdcMetadata.decode(byteArrayOf(2, 12, 2, 2)))
        assertNull(PpgAdcMetadata.decode(byteArrayOf(1, 12, 1, 1)))
        assertNull(PpgAdcMetadata.decode(byteArrayOf(1, 12, 2, 2))!!.voltage(2048, Double.NaN))
    }
}
