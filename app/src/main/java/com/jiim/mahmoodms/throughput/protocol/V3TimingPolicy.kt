package com.jiim.mahmoodms.throughput.protocol

object V3TimingPolicy {
    const val CLOCK_INTERVAL_MS = 2000L
    const val CLOCK_STALE_NS = 6_000_000_000L
    const val DISPLAY_INTERVAL_MS = 33L
    const val DISK_FLUSH_MS = 200L
    // Two independent +/-10 ms clock ranges consume the entire 20 ms budget.
    const val PER_DEVICE_UNCERTAINTY_LIMIT_NS = 10_000_000L
    // Conservative engineering assumption, not a measured oscillator specification.
    const val ASSUMED_RATE_BOUND_PPM = 3000.0
}
