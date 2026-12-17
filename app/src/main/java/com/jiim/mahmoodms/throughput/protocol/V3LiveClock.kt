package com.jiim.mahmoodms.throughput.protocol

import kotlin.math.abs
import kotlin.math.max

// Host-time estimate with conditional bounds; never replaces raw device timestamps.
class V3LiveClock(private val rateBoundPpm: Double = V3TimingPolicy.ASSUMED_RATE_BOUND_PPM) {
    enum class Quality { WARMING_UP, BOUNDED, UNCERTAIN, STALE, INVALID }
    data class Mapping(val hostNs: Long?, val uncertaintyNs: Long?, val quality: Quality, val revision: Int,
                       val lowerHostNs: Long? = null, val upperHostNs: Long? = null)
    private val readings = ArrayList<V3ClockExchange.Reading>()
    private var revision = 0
    private var invalid = false
    private var previousTick: Long? = null
    private var previousHost: Long? = null
    private var origin = 0L
    init { require(rateBoundPpm.isFinite() && rateBoundPpm in 0.0..10000.0) }

    fun observe(value: V3ClockExchange.Reading): Boolean {
        val last = readings.lastOrNull()
        if (invalid || V3ClockBounds.nominalTerms(value.hostSendNs, value.deviceReceiveUs,
                value.devicePreparedUs, value.hostReceiveNs) == null ||
            V3ClockConstraints.range(listOf(value), value.deviceReceiveUs, value.hostSendNs, rateBoundPpm) == null ||
            (last != null && (value.bootId != last.bootId || value.requestId <= last.requestId ||
                value.deviceReceiveUs < last.devicePreparedUs || value.hostSendNs < last.hostReceiveNs))) {
            invalid = true; return false
        }
        readings.add(value)
        if (readings.size > 64) readings.removeAt(0)
        revision++
        if (readings.size == 1) origin = value.hostSendNs
        return true
    }
    fun map(tickUs: Long, nowNs: Long): Mapping {
        fun unavailable(q: Quality) = Mapping(null, null, q, revision)
        if (invalid || previousTick?.let { tickUs <= it } == true) return unavailable(Quality.INVALID)
        val last = readings.lastOrNull() ?: return unavailable(Quality.WARMING_UP)
        if (nowNs-last.hostReceiveNs > V3TimingPolicy.CLOCK_STALE_NS) return unavailable(Quality.STALE)
        val range = V3ClockConstraints.range(readings, tickUs, origin, rateBoundPpm)
        if (range == null) {
            invalid = true; return unavailable(Quality.INVALID)
        }
        val lower = range.lowerRelativeNs
        val upper = range.upperRelativeNs
        // The center is for plotting only; the interval is the timing evidence.
        val target = lower + (upper-lower)/2.0
        var estimate = target
        val previous = previousHost
        val dt = previousTick?.let { tickUs-it }
        if (previous != null && dt != null) {
            val predicted = (previous-origin).toDouble()+dt*1000.0
            // Limit phase changes to 2% of elapsed device time; keep time increasing.
            estimate = predicted+(target-predicted).coerceIn(-dt*20.0, dt*20.0)
        }
        val host = origin+estimate.toLong()
        val uncertainty = max(abs(estimate-lower), abs(upper-estimate)).toLong()+2
        previousTick = tickUs; previousHost = host
        val quality = when {
            readings.size < 3 || last.devicePreparedUs-readings.first().deviceReceiveUs < 10_000_000 -> Quality.WARMING_UP
            uncertainty > V3TimingPolicy.PER_DEVICE_UNCERTAINTY_LIMIT_NS -> Quality.UNCERTAIN
            else -> Quality.BOUNDED
        }
        return Mapping(host, uncertainty, quality, revision,
            origin+kotlin.math.floor(lower).toLong(), origin+kotlin.math.ceil(upper).toLong())
    }
}
