package com.jiim.mahmoodms.throughput.peripherals

import android.util.Log
import kotlin.experimental.and
import kotlin.experimental.or

class ADS1299 {
    var samplingRateSelected = false
    var isReady = false
    var gain: Byte = 0x00
    var registers : ByteArray = ADS1299_DEFAULT_REGISTERS

    var samplingRate = SamplingRate.INVALID
    set(value) {
        field = value
        registers[0] = registers[0] and 0xF8.toByte() // clear bottom 3 bits
        samplingRateSelected = true
        when (samplingRate) {
            SamplingRate.fs250 -> {
                registers[0] = registers[0] or 0x06.toByte()
            }
            SamplingRate.fs500 -> {
                registers[0] = registers[0] or 0x05.toByte()
            }
            SamplingRate.fs1000 -> {
                registers[0] = registers[0] or 0x04.toByte()
            }
            SamplingRate.fs2000 -> {
                registers[0] = registers[0] or 0x03.toByte()
            }
            else -> {
                Log.e(TAG, "[setSamplingRate] Invalid Input!")
                samplingRateSelected = false
            }
        }
    }

    var channelCount: Int = 0
    set(value) {
        field = value
        disableAllChannels()
        // TODO: Check that new count matches the current device limit!
        for (i in 0 until value) {
            enableChannel(i+1)
        }
        isReady = true
    }

    init {
        disableAllChannels()
        setGain(6)
    }

    fun enableChannel(channelNumber: Int) {
        // Enable Channel
        registers[4 + channelNumber - 1] = 0x00
        // Set gain[b6:4]
        registers[4 + channelNumber - 1] = registers[4 + channelNumber - 1] or (gain.toInt() shl 4).toByte()
        // Enable channel BIAS/DRL:
        registers[12]/*BIAS_SENSP*/ = registers[12] or (1 shl (channelNumber - 1)).toByte()
        registers[13]/*BIAS_SENSN*/ = registers[13] or (1 shl (channelNumber - 1)).toByte()
    }

    fun disableChannel(channelNumber: Int) {
        registers[4 + channelNumber - 1] = 0x81.toByte()
    }

    fun disableAllChannels() {
        for (ch in 1..8) {
            disableChannel(ch)
        }
    }

    fun checkChannelEnabled(channelNumber: Int): Boolean {
        val result = registers[4 + channelNumber - 1] and 0x80.toByte()
        return result == 0x00.toByte()
    }

    fun getNumChannelsEnabled(): Int {
        var nChs = 0
        for (ch in 0..7) {
            if (checkChannelEnabled(ch + 1)) {
                nChs += 1
            }
        }

        return nChs
    }

    fun getGainInt(): Int {
        return when (gain.toInt()) {
            0 -> 1
            1 -> 2
            2 -> 4
            3 -> 6
            4 -> 8
            5 -> 12
            6 -> 24
            else -> 0
        }
    }

    fun setGain(gainInt: Int) {
        gain = when(gainInt) {
            1 -> 0
            2 -> 1
            4 -> 2
            6 -> 3
            8 -> 4
            12 -> 5
            24 -> 6
            else -> 0
        }
    }

    fun getSamplingRateInt(): Int {
        return when (samplingRate) {
            SamplingRate.fs2000 -> 2000
            SamplingRate.fs1000 -> 1000
            SamplingRate.fs500 -> 500
            SamplingRate.fs250 -> 250
            else -> 0
        }
    }

    enum class SamplingRate(val odr: Byte) {
        INVALID(0x07),
        fs2000(0x03),
        fs1000(0x04),
        fs500(0x05),
        fs250(0x06)
    }

    companion object {
        private val TAG = ADS1299::class.java.simpleName
        val ADS1299_DEFAULT_REGISTERS = byteArrayOf(
                // CONFIG1, CONFIG2, CONFIG3, LOFF
                0x96.toByte(),
                0xD0.toByte(),
                0xEC.toByte(),
                0x00.toByte(),
                // CHnSET 1:8
                0x00.toByte(),
                0x00.toByte(),
                0x00.toByte(),
                0x00.toByte(),
                0x00.toByte(),
                0x00.toByte(),
                0x00.toByte(),
                0x00.toByte(),
                // BIAS_SENSP/BIAS_SENSN
                0x00.toByte(),
                0x00.toByte(),
                // LOFF_SENSP/LOFF_SENSN
                0x00.toByte(),
                0x00.toByte(),
                // LOFF_FLIP
                0x00.toByte(),
                // LOFF_STATP/LOFF_STATN
                0x00.toByte(),
                0x00.toByte(),
                // GPIO/MISC1/MISC2/CONFIG4
                0x0F.toByte(),
                0x00.toByte(),
                0x00.toByte(),
                0x00.toByte(),
        )
    }
}