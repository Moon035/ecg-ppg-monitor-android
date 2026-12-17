package com.jiim.mahmoodms.throughput.protocol

// Shared cancellation includes starts still waiting on another device's worker.
class V3GroupRun(val originNs: Long, val epochMs: Long = System.currentTimeMillis(),
                 val csvFolder: java.io.File? = null) {
    @Volatile var cancelled = false
        private set
    fun cancel() { cancelled = true }
    // In-flight work is stopped by its worker; cancellation never waits for I/O.
    fun whileActive(action: () -> Unit): Boolean {
        if (cancelled) return false
        action()
        return true
    }
}
