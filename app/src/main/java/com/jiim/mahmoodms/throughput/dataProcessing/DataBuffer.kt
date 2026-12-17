package com.jiim.mahmoodms.throughput.dataProcessing

import com.google.common.primitives.Doubles

class DataBuffer(private var saveTimeStamps: Boolean = false, var samplingRate: Int = 0, seriesDataPoints: Int, seriesTitle: String="", color: Int):
        GraphAdapter(seriesDataPoints, seriesTitle, color) {
    // Buffer for graphing
    var dataBufferDoubles: DoubleArray? = null
    // For Timestamps:
    var increment: Double = 1.0 / samplingRate.toDouble()
    var timeStampsDoubles: DoubleArray? = null
    private var totalDatapointIndex: Long = 0

    fun updateSamplingRate(samplingRate: Int) {
        this.samplingRate = samplingRate
        this.increment = (1.0 / samplingRate.toDouble())
    }

    fun addToBuffer(doubleArray: DoubleArray) {
        // If classification buffer is enabled
        if (saveTimeStamps) {
            val timeStampsDoubleTemp = DoubleArray(doubleArray.size)
            for (i in doubleArray.indices) {
                timeStampsDoubleTemp[i] = (totalDatapointIndex + i.toLong()).toDouble() * increment
            }
            totalDatapointIndex += doubleArray.size
            if (this.timeStampsDoubles != null) {
                this.timeStampsDoubles = Doubles.concat(this.timeStampsDoubles, timeStampsDoubleTemp)
            } else {
                this.timeStampsDoubles = timeStampsDoubleTemp
            }
        }
        // Standard buffer for graphing.
        if (this.dataBufferDoubles != null) {
            this.dataBufferDoubles = Doubles.concat(this.dataBufferDoubles, doubleArray)
        } else {
            this.dataBufferDoubles = doubleArray
        }
    }

    fun resetBuffer() {
        this.timeStampsDoubles = null
        this.dataBufferDoubles = null
    }

    fun resetSession() {
        clearPlot()
        this.totalDatapointIndex = 0
    }
}