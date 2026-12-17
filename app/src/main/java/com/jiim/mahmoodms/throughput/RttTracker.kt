package com.jiim.mahmoodms.throughput

/** The legacy ACK has no ID, so never overlap requests or retry a timed-out exchange. */
class RttTracker {
    private var pending: Double? = null
    private var failed = false

    @Synchronized fun reset() { pending = null; failed = false }
    @Synchronized fun hasFailed(): Boolean = failed

    @Synchronized fun begin(now: Double): Boolean {
        if (failed || pending != null) return false
        pending = now
        return true
    }

    @Synchronized fun expire(now: Double): Boolean {
        val start = pending ?: return false
        if (now - start < 2.0) return false
        pending = null
        failed = true
        return true
    }

    @Synchronized fun acknowledge(now: Double): Double? {
        if (expire(now) || failed) return null
        val start = pending ?: return null
        pending = null
        return ((now - start) * 1000.0).takeIf { it >= 0.0 }
    }
}
