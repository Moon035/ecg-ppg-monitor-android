package com.jiim.mahmoodms.throughput

import android.os.SystemClock

object RecordingClock {
    private val originNanos = SystemClock.elapsedRealtimeNanos()
    private val originUnixSeconds = System.currentTimeMillis() / 1000.0

    // Keep a shared Unix reference without following wall-clock jumps during recording.
    fun nowSeconds(): Double =
        originUnixSeconds + (SystemClock.elapsedRealtimeNanos() - originNanos) / 1_000_000_000.0
}
