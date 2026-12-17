package com.jiim.mahmoodms.throughput.protocol
import org.junit.Assert.*
import org.junit.Test

class V3DeviceDiagnosticsTest {
    @Test fun distinguishesEcgPipelineFailures() {
        val reasons = listOf("buffer filled up", "sample index", "encoding failed",
            "packet queue failed", "ownership check")
        reasons.forEachIndexed { index, reason ->
            val status = byteArrayOf(3, 5, 1, (17 + index).toByte(), 24, 0, 0xf4.toByte(), 1)
            val diagnostic = V3DeviceDiagnostics.decode(status)!!
            assertEquals(500, diagnostic.rateHz)
            assertEquals(24, diagnostic.queueHigh)
            assertTrue(diagnostic.explanation.contains(reason))
        }
    }
    @Test fun unknownAndMissingFaultsKeepTheirNumericEvidence() {
        assertTrue(V3DeviceDiagnostics(1, 99, 0, 250).explanation.contains("fault=99"))
        assertTrue(V3DeviceDiagnostics(1, 0, 0, 250, 99).explanation.contains("transport=99"))
        assertTrue(V3DeviceDiagnostics(1, 0, 0, 250).explanation.contains("no cause code"))
    }
    @Test fun explainsEachEcgStartFailureSeparately() {
        val reasons = listOf("sample buffer", "device clock", "timestamp capture",
            "SPI initialization", "chip ID", "configuration mismatch", "wake command")
        reasons.forEachIndexed { index, reason ->
            val status = byteArrayOf(3, 5, 1, (10 + index).toByte(), 0, 0, 250.toByte(), 0)
            assertTrue(V3DeviceDiagnostics.decode(status)!!.explanation.contains(reason))
        }
    }
    @Test fun decodesAndRejectsUnsupportedLayout() {
        val d=V3DeviceDiagnostics.decode(byteArrayOf(3,5,1,4,3,0,250.toByte(),0))!!
        assertEquals(250,d.rateHz); assertEquals(4,d.fault); assertEquals(3,d.queueHigh)
        assertNull(V3DeviceDiagnostics.decode(byteArrayOf(3,2)))
        assertNull(V3DeviceDiagnostics.decode(byteArrayOf(3,2,3,0,0,1,100,0)))
        val transport=V3DeviceDiagnostics.decode(byteArrayOf(3,4,1,8,1,3,250.toByte(),0))!!
        assertEquals(3,transport.transportFault)
        assertTrue(transport.explanation.contains("rejected a data send"))
        assertTrue(d.explanation.contains("ECG read"))
        assertTrue(V3DeviceDiagnostics(2,1,0,100).explanation.contains("DMA"))
    }
}
