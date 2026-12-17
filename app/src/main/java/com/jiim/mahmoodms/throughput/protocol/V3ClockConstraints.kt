package com.jiim.mahmoodms.throughput.protocol

import kotlin.math.max
import kotlin.math.min

// Causal limits: host send precedes device receive; device preparation precedes host receive.
object V3ClockConstraints {
    fun range(points: List<V3ClockExchange.Reading>, tickUs: Long, origin: Long,
              rateBoundPpm: Double, resolutionUs: Double = 1.0): V3ClockEnvelope.Interval? {
        val slow = 1000.0 * (1.0 - rateBoundPpm / 1e6)
        val fast = 1000.0 * (1.0 + rateBoundPpm / 1e6)
        var low = Double.NEGATIVE_INFINITY
        var high = Double.POSITIVE_INFINITY
        for (p in points) {
            val rx = tickUs - p.deviceReceiveUs
            val prepared = tickUs - p.devicePreparedUs
            low = max(low, (p.hostSendNs-origin).toDouble() + rx*(if (rx >= 0) slow else fast) - fast*resolutionUs)
            high = min(high, (p.hostReceiveNs-origin).toDouble() + prepared*(if (prepared >= 0) fast else slow) + fast*resolutionUs)
        }
        val margin = 16.0 * max(Math.ulp(low), Math.ulp(high)) + 1.0
        if (!low.isFinite() || !high.isFinite() || low > high + margin) return null
        return V3ClockEnvelope.Interval(origin, low-margin, high+margin)
    }
}
