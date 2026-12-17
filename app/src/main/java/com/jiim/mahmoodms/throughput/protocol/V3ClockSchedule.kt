package com.jiim.mahmoodms.throughput.protocol

// Worker-owned; never overlap a clock exchange with another GATT operation.
class V3ClockSchedule(private val intervalMs: Long = V3TimingPolicy.CLOCK_INTERVAL_MS) {
    init { require(intervalMs > 0) }
    private var lastRunMs: Long? = null
    private var stopPending = false
    fun enteredRun(nowMs: Long) { lastRunMs = nowMs }
    fun due(phase: V3Phase, nowMs: Long): Boolean = phase == V3Phase.RUN &&
        lastRunMs?.let { nowMs >= it && nowMs - it >= intervalMs } == true
    fun deferStop() { stopPending = true }
    fun consumeStop(): Boolean = stopPending.also { stopPending = false }
}
