package com.jiim.mahmoodms.throughput.v3ui

import kotlin.math.*

/** Display-only notch filters. Never used by recording or clock mapping. */
object EcgDisplayFilter {
    enum class Mode { RAW, HZ60, HZ60_120 }

    fun apply(values: DoubleArray, ticksUs: LongArray, mode: Mode): DoubleArray {
        require(values.size == ticksUs.size)
        if (mode == Mode.RAW || values.size < 3) return values.copyOf()
        val deltas = (1 until ticksUs.size).map { ticksUs[it] - ticksUs[it-1] }.filter { it > 0 }.sorted()
        if (deltas.isEmpty()) return values.copyOf()
        val period = deltas[deltas.size / 2].toDouble()
        val rate = 1_000_000.0 / period
        val frequencies = if (mode == Mode.HZ60) listOf(60.0) else listOf(60.0, 120.0)
        if (frequencies.last() >= rate / 2) return values.copyOf()
        var result = values.copyOf()
        frequencies.forEach { hz ->
            val w = 2 * PI * hz / rate
            val beta = tan(w / (2 * 30.0))
            val b0 = 1 / (1 + beta)
            val b1 = -2 * b0 * cos(w)
            val a2 = 2 * b0 - 1
            var s1 = 0.0; var s2 = 0.0
            result = DoubleArray(result.size) { i ->
                val input = result[i]
                if (i == 0 || ticksUs[i] <= ticksUs[i-1] || ticksUs[i]-ticksUs[i-1] > period * 1.5) {
                    // Start each continuous segment at steady DC, not at zero.
                    s1 = (1 - b0) * input
                    s2 = (b0 - a2) * input
                }
                val output = b0 * input + s1
                s1 = b1 * input - b1 * output + s2
                s2 = b0 * input - a2 * output
                output
            }
        }
        return result
    }
}
