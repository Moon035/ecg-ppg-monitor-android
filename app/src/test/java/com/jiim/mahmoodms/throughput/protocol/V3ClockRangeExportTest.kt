package com.jiim.mahmoodms.throughput.protocol
import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter
import java.io.Writer
import java.io.IOException

class V3ClockRangeExportTest {
    private fun records() = (0..2).map {
        val us=it*10_000_000L; val send=us*1000+1_000_000
        V3ClockExchange.Reading(it+1,us,us,send,send+100_000,
            V3ClockBounds.estimate(send,us,us,send+100_000)!!,"01".repeat(16))
    }
    @Test fun exportsSeparateConditionalBoundsAndUnavailableRows() {
        val output=StringWriter()
        V3ClockRangeExport.write(records(),sequenceOf(-1L,5_000_000L,20_000_001L),output,100.0,"synthetic test only")
        val text=output.toString()
        assertTrue(text.contains("CONDITIONAL")); assertTrue(text.contains("UNAVAILABLE_COVERAGE"))
        assertTrue(text.contains("evidence=synthetic test only")); assertTrue(text.contains("5000000\t1000000\t"))
    }
    @Test fun mixedBootsNeverProduceMappedRows() {
        val rows=records().toMutableList(); rows[2]=rows[2].copy(bootId="02".repeat(16))
        val output=StringWriter()
        V3ClockRangeExport.write(rows,sequenceOf(5_000_000L),output,100.0,"test")
        assertTrue(output.toString().contains("INVALID_CLOCK_RECORDS"))
        assertFalse(output.toString().contains("\tCONDITIONAL\t"))
    }
    @Test(expected=IllegalArgumentException::class) fun requiresRateBoundEvidence() {
        V3ClockRangeExport.write(records(),emptySequence(),StringWriter(),100.0,"")
    }
    @Test(expected=IOException::class) fun writerFailurePropagates() {
        val broken=object:Writer() {
            override fun write(c:CharArray,off:Int,len:Int) { throw IOException("full") }
            override fun flush() {}
            override fun close() {}
        }
        V3ClockRangeExport.write(records(),sequenceOf(5_000_000L),broken,100.0,"test")
    }
}
