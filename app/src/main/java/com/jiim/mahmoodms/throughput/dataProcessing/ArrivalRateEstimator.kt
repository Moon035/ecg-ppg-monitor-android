package com.jiim.mahmoodms.throughput.dataProcessing

import java.util.ArrayDeque
import kotlin.math.sqrt

/** Arrival-derived rate estimate, not a measurement of the ADC clock. */
class ArrivalRateEstimator {
    private data class Bin(val x: Double, val residual: Double)
    private val bins = ArrayDeque<Bin>()
    private var origin = Double.NaN
    private var bucket = -1L
    private var sumX = 0.0
    private var sumResidual = 0.0
    private var count = 0
    var scale = 1.0
        private set
    var status = "warming_up"
        private set

    fun reset() {
        bins.clear()
        origin = Double.NaN
        bucket = -1
        sumX = 0.0
        sumResidual = 0.0
        count = 0
        scale = 1.0
        status = "warming_up"
    }

    fun observe(nominalSeconds: Double, received: Double) {
        if (origin.isNaN()) origin = received
        val nextBucket = nominalSeconds.toLong()
        if (bucket != nextBucket && count > 0) {
            bins.addLast(Bin(sumX / count, sumResidual / count))
            while (bins.size > 120) bins.removeFirst()
            fit()
            sumX = 0.0
            sumResidual = 0.0
            count = 0
        }
        bucket = nextBucket
        sumX += nominalSeconds
        sumResidual += received - origin - nominalSeconds
        count++
    }

    private fun fit() {
        if (bins.size < 30 || bins.last.x - bins.first.x < 29.0) return
        val mx = bins.map { it.x }.average()
        val my = bins.map { it.residual }.average()
        val xx = bins.sumOf { (it.x - mx) * (it.x - mx) }
        val slope = bins.sumOf { (it.x - mx) * (it.residual - my) } / xx
        val rms = sqrt(bins.sumOf {
            val error = it.residual - my - slope * (it.x - mx)
            error * error
        } / bins.size)
        // Reject gross rate mismatch and unstable transport; retain the last estimate.
        if (!slope.isFinite() || kotlin.math.abs(slope) > 0.005 || rms > 0.020) {
            status = "held_unstable_arrivals"
            return
        }
        scale = 1.0 + slope
        status = "tracking_arrival_rate"
    }
}
