package com.jiim.mahmoodms.throughput.protocol

// One hour at 500 Hz needs 1.8 million samples, plus rate margin.
object V3RecordingPolicy {
    const val MAX_DURATION_MS = 60L * 60 * 1000
    const val MAX_CLOCK_EXCHANGES = 2048
    const val MAX_CLOCK_FILE_BYTES = 1_048_576L
    const val MAX_SAMPLES = 2_000_000
    const val NOTICE = "Maximum recording: 60 minutes; automatic stop at the limit"
}

class V3RecordingDeadline {
    private var startMs: Long? = null
    fun start(nowMs: Long) { if (startMs == null) startMs = nowMs }
    fun expired(nowMs: Long): Boolean = startMs?.let {
        nowMs >= it && nowMs - it >= V3RecordingPolicy.MAX_DURATION_MS
    } == true
}

// Host-side liveness only; not a sensor synchronization measurement.
class V3SampleWatchdog(private val timeoutMs: Long = 2000) {
    private var lastMs: Long? = null
    fun received(nowMs: Long) { lastMs = nowMs }
    fun expired(nowMs: Long): Boolean = lastMs?.let { nowMs - it >= timeoutMs } == true
}
