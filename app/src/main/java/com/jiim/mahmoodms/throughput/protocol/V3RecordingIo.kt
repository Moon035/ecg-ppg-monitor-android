package com.jiim.mahmoodms.throughput.protocol

import java.io.IOException
import java.io.Writer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

// Bounded, ordered disk queue. Completion requires draining and closing every writer.
class V3RecordingIo(private val maxChars: Int = 524288, private val maxTasks: Int = 1024,
                    private val onFailure: () -> Unit = {}) {
    private val executor = ScheduledThreadPoolExecutor(1)
    private val outputs = CopyOnWriteArrayList<Writer>()
    private var pendingChars = 0
    private var pendingTasks = 0
    private var closed = false
    @Volatile var failure: String? = null
        private set
    @Volatile var highWaterChars = 0
        private set
    init {
        executor.scheduleWithFixedDelay({
            try { outputs.forEach { it.flush() } } catch (e: Exception) { failed(e) }
        }, V3TimingPolicy.DISK_FLUSH_MS, V3TimingPolicy.DISK_FLUSH_MS, TimeUnit.MILLISECONDS)
    }
    private fun failed(e: Exception) {
        val notify = synchronized(this) {
            if (failure != null) false else { failure = "disk:${e.javaClass.simpleName}"; true }
        }
        if (notify) onFailure()
    }
    @Synchronized private fun submit(text: String, action: () -> Unit) {
        if (closed || failure != null) throw IOException(failure ?: "disk-closed")
        if (pendingTasks >= maxTasks || text.length > maxChars - pendingChars) {
            failure = "disk-queue-overflow"
            throw IOException(failure)
        }
        pendingChars += text.length; pendingTasks++
        highWaterChars = maxOf(highWaterChars, pendingChars)
        executor.execute {
            try { action() } catch (e: Exception) { failed(e) }
            finally { synchronized(this) { pendingChars -= text.length; pendingTasks-- } }
        }
    }
    fun wrap(output: Writer): Writer {
        check(!closed)
        outputs.add(output)
        return object : Writer() {
            override fun write(chars: CharArray, offset: Int, length: Int) {
                val text = String(chars, offset, length)
                submit(text) { output.write(text) }
            }
            override fun flush() { /* Periodic flush belongs to the disk worker. */ }
            override fun close() { /* The owner closes all outputs after the final audit. */ }
        }
    }
    fun complete(timeoutMs: Long = 5000): Boolean {
        synchronized(this) {
            if (!closed) {
                closed = true
                executor.execute {
                    outputs.forEach { try { it.close() } catch (e: Exception) { failed(e) } }
                    outputs.clear()
                }
                executor.shutdown()
            }
        }
        if (!executor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)) {
            failed(IOException("disk-drain-timeout"))
            return false
        }
        return failure == null
    }
}
