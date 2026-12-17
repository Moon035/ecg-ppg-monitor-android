package com.jiim.mahmoodms.throughput.dataProcessing

/** Rate-based estimates, not measurements of the device clock. */
class SampleTimeline {
    data class PacketTime(
        val firstTime: Double,
        val firstIndex: Long,
        val missingPackets: Int,
        val status: String,
        val intervalSeconds: Double = Double.NaN,
        val estimatedHz: Double = Double.NaN,
        val nominalFirstTime: Double = Double.NaN,
        val rateStatus: String = "invalid"
    )

    private var rate = 0
    private var anchor = Double.NaN
    private var previousSequence: Int? = null
    private var packetSamples = 0
    private var nextIndex = 0L
    private var invalid = false
    private val estimator = ArrivalRateEstimator()
    private var lastFirstTime = Double.NaN
    private var lastFirstIndex = 0L
    private var lastInterval = 0.0

    fun reset(sampleRate: Int) {
        require(sampleRate > 0)
        rate = sampleRate
        anchor = Double.NaN
        previousSequence = null
        packetSamples = 0
        nextIndex = 0L
        invalid = false
        estimator.reset()
        lastFirstTime = Double.NaN
        lastFirstIndex = 0L
        lastInterval = 1.0 / rate
    }

    fun accept(sequence: Int, samples: Int, received: Double, rttMillis: Double): PacketTime {
        require(rate > 0 && sequence in 0..255 && samples > 0)
        require(received.isFinite() && rttMillis.isFinite() && rttMillis >= 0)
        val previous = previousSequence
        var missing = 0

        if (previous == null) {
            // Anchor once; later arrival jitter and RTT updates must not move samples.
            anchor = received - rttMillis / 2000.0 - (samples - 1).toDouble() / rate
            packetSamples = samples
        } else {
            val step = (sequence - previous + 256) % 256
            // An 8-bit sequence cannot distinguish large gaps, repeats and device resets.
            if (step == 0 || step >= 128 || samples != packetSamples) invalid = true
            if (!invalid) {
                missing = step - 1
                nextIndex += missing.toLong() * packetSamples
            }
        }
        previousSequence = sequence
        if (invalid) return PacketTime(Double.NaN, -1, 0, "ambiguous_sequence_restart_required")
        val nominalSeconds = nextIndex.toDouble() / rate
        estimator.observe(nominalSeconds, received)
        val interval = estimator.scale / rate
        val target = anchor + nominalSeconds * estimator.scale
        val firstTime = if (lastFirstTime.isNaN()) anchor else {
            val elapsedSamples = nextIndex - lastFirstIndex
            val predicted = lastFirstTime + elapsedSamples * lastInterval
            // Slew at most 2 ms per nominal second; never jump to a new fitted clock.
            val limit = minOf(elapsedSamples.toDouble() / rate * 0.002, lastInterval * 0.25)
            predicted + (target - predicted).coerceIn(-limit, limit)
        }
        val result = PacketTime(firstTime, nextIndex, missing,
            if (missing > 0) "estimated_gap" else "estimated", interval,
            rate / estimator.scale, anchor + nominalSeconds,
            if (estimator.status == "tracking_arrival_rate" && kotlin.math.abs(target - firstTime) > 0.005)
                "settling_arrival_rate" else estimator.status)
        lastFirstTime = firstTime
        lastFirstIndex = nextIndex
        lastInterval = interval
        nextIndex += samples
        return result
    }
}
