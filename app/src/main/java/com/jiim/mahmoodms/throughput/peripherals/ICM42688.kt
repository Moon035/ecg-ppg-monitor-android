package com.jiim.mahmoodms.throughput.peripherals

class ICM42688 {
    var isReady = false
    val samplingRateDividers = arrayOf(1, 2, 4, 5, 10)
    val defaultSamplingRates = samplingRateDividers.map { it * 50 }
    val samplingRateOptions = DoubleArray(5)
    init {
        for (i in samplingRateOptions.indices) {
            samplingRateOptions[i] = defaultSamplingRates[i].toDouble()
        }
    }

    fun setSampleRateOption(i: Int, adsSamplingRate: Int) {
        samplingRateOptions[i] = adsSamplingRate.toDouble() / samplingRateDividers[i].toDouble()
    }

    var targetSamplingRate: Float = 50.0f
        set(value) {
            field = value
            isReady = true
        }
}