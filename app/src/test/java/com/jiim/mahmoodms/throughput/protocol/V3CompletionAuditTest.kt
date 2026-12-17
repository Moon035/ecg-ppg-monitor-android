package com.jiim.mahmoodms.throughput.protocol
import org.junit.Assert.*
import org.junit.Test

class V3CompletionAuditTest {
    @Test fun matchesOnlyAllCountsAndStream() {
        val a=V3CompletionAudit(7,100,10)
        assertEquals(V3CompletionAudit.Result.MATCH,a.compare(7,100,10))
        assertEquals(V3CompletionAudit.Result.WAIT,a.compare(7,90,9))
        assertEquals(V3CompletionAudit.Result.WAIT,a.compare(null,0,0))
        assertEquals(V3CompletionAudit.Result.MISMATCH,a.compare(8,100,10))
        assertEquals(V3CompletionAudit.Result.MISMATCH,a.compare(7,101,10))
        assertEquals(V3CompletionAudit.Result.MISMATCH,a.compare(7,100,11))
    }
    @Test fun rejectsEmptyCapture() {
        assertEquals(V3CompletionAudit.Result.MISMATCH,V3CompletionAudit(7,0,0).compare(null,0,0))
    }
    @Test fun decodesLittleEndianAndRejectsFaults() {
        val bytes=ByteArray(24); bytes[0]=3; bytes[4]=7; bytes[8]=100; bytes[16]=10
        assertEquals(V3CompletionAudit(7,100,10),V3CompletionAudit.decode(bytes))
        for (i in listOf(0,1,2,3,4,15,23)) {
            val b=bytes.copyOf(); b[i]=if(i==4) 0 else 0xff.toByte()
            assertNull(V3CompletionAudit.decode(b))
        }
        assertNull(V3CompletionAudit.decode(bytes.copyOf(23)))
    }
}
