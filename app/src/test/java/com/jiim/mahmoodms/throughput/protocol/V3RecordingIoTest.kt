package com.jiim.mahmoodms.throughput.protocol

import java.io.IOException
import java.io.StringWriter
import java.io.Writer
import java.util.concurrent.CountDownLatch
import org.junit.Assert.*
import org.junit.Test

class V3RecordingIoTest {
    @Test fun drainsOrderedWritesBeforeSuccess() {
        val disk = StringWriter(); val io = V3RecordingIo(); val writer = io.wrap(disk)
        repeat(100) { writer.write("$it\n") }
        assertTrue(io.complete())
        assertEquals((0 until 100).joinToString("\n", postfix="\n"), disk.toString())
    }
    @Test fun boundedQueueFailsInsteadOfDropping() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val disk = object : Writer() {
            override fun write(c: CharArray, o: Int, n: Int) { entered.countDown(); release.await() }
            override fun close() {}
            override fun flush() {}
        }
        val io = V3RecordingIo(maxChars=4); val writer = io.wrap(disk)
        writer.write("1234"); entered.await()
        try { writer.write("5"); fail("Unbounded queue") } catch (_: IOException) {}
        release.countDown(); assertFalse(io.complete())
        assertEquals("disk-queue-overflow", io.failure)
    }
    @Test fun closeFailurePreventsSuccessfulAudit() {
        val io = V3RecordingIo()
        io.wrap(object : StringWriter() { override fun close() { throw IOException("disk") } })
        assertFalse(io.complete())
    }
}
