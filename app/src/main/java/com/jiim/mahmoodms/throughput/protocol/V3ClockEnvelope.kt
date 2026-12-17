package com.jiim.mahmoodms.throughput.protocol

import kotlin.math.max

// Conditional bounds, not an accuracy claim. Caller must justify the rate bound.
class V3ClockEnvelope(val maxRateErrorPpm: Double, val tickResolutionUs: Double = 1.0) {
    init { require(maxRateErrorPpm.isFinite() && maxRateErrorPpm >= 0 && maxRateErrorPpm < 1_000_000) }
    init { require(tickResolutionUs.isFinite() && tickResolutionUs >= 0 && tickResolutionUs <= 1000) }
    data class Interval(val hostOriginNs: Long, val lowerRelativeNs: Double, val upperRelativeNs: Double)
    private val points = ArrayList<V3ClockExchange.Reading>()
    var invalid = false
        private set
    fun add(reading: V3ClockExchange.Reading): Boolean {
        if (invalid) return false
        val previous = points.lastOrNull()
        if (points.size >= V3RecordingPolicy.MAX_CLOCK_EXCHANGES || reading.requestId <= 0 ||
            V3ClockBounds.nominalTerms(reading.hostSendNs, reading.deviceReceiveUs,
                reading.devicePreparedUs, reading.hostReceiveNs) == null ||
            V3ClockConstraints.range(listOf(reading), reading.deviceReceiveUs, reading.hostSendNs,
                maxRateErrorPpm, tickResolutionUs) == null ||
            (previous != null && (reading.requestId <= previous.requestId ||
                reading.bootId != previous.bootId ||
                reading.deviceReceiveUs < previous.devicePreparedUs ||
                reading.hostSendNs < previous.hostReceiveNs))) {
            invalid = true; return false
        }
        val slow = 1000.0 * (1.0 - maxRateErrorPpm / 1_000_000.0)
        val fast = 1000.0 * (1.0 + maxRateErrorPpm / 1_000_000.0)
        for (p in points) {
            val minimumGap = (reading.hostSendNs - p.hostReceiveNs).toDouble()
            val maximumGap = (reading.hostReceiveNs - p.hostSendNs).toDouble()
            val maximumTravel = (reading.deviceReceiveUs - p.devicePreparedUs) * fast
            val minimumTravel = (reading.devicePreparedUs - p.deviceReceiveUs) * slow
            val margin = 2.0 * fast * tickResolutionUs +
                16.0 * max(Math.ulp(maximumTravel), Math.ulp(minimumTravel)) + 1.0
            if (minimumGap > maximumTravel + margin || maximumGap < minimumTravel - margin) {
                invalid = true; return false
            }
        }
        points.add(reading)
        return true
    }

    // Interpolation only. At least three exchanges and ten seconds of coverage.
    fun map(deviceTickUs: Long): Interval? {
        if (invalid || points.size < 3 || deviceTickUs < points.first().deviceReceiveUs ||
            deviceTickUs > points.last().devicePreparedUs ||
            points.last().devicePreparedUs - points.first().deviceReceiveUs < 10_000_000) return null
        val origin = points.first().hostSendNs
        return V3ClockConstraints.range(points, deviceTickUs, origin, maxRateErrorPpm, tickResolutionUs)
    }
}
