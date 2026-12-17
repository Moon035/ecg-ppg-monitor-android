package com.jiim.mahmoodms.throughput.protocol
import org.junit.Assert.*
import org.junit.Test

class V3BootGuardTest {
    @Test fun sameBootAcceptedDifferentBootLatchesFailure() {
        val g=V3BootGuard(); val id="01".repeat(16)
        assertTrue(g.accept(id)); assertTrue(g.accept(id)); assertFalse(g.accept("02".repeat(16)))
        assertFalse(g.accept(id)); assertEquals(id,g.bootId)
    }
    @Test fun missingZeroOrMalformedIdentityRejected() {
        for(id in listOf(null,"","00".repeat(16),"z".repeat(32),"01")) assertFalse(V3BootGuard().accept(id))
    }
}
