package com.jiim.mahmoodms.throughput.peripherals

import android.util.Log
import kotlin.experimental.and
import kotlin.experimental.or
import kotlin.system.exitProcess

class ADS1298 {
    // TODO: Store device name string
    var samplingRateSelected = false
    var highResolutionMode = false
    var isReady = false
    var samplingRate = SamplingRate.INVALID
    var gain: Byte = 0x00
    var registers: ByteArray = ADS1298_DEFAULT_REGISTERS

    var channelCount: Int = 0
        set(value) {
            field = value
            disableAllChannels()
            // TODO: Check that new count matches the current device limit (4, 6, or 8)
            for (i in 0 until value) {
                //set register[4+i] = enabled
                enableChannel(i + 1)
            }
            isReady = true
        }

    init {
        disableAllChannels()
        setGain(6)
    }

    fun enableChannel(channelNumber: Int) {
        // Enable channel, normal electrode input [b7=0, b2:0=0]
        registers[4 + channelNumber - 1] = 0x00
        // Set gain [b6:b4]
        registers[4 + channelNumber - 1] = registers[4 + channelNumber - 1] or (gain.toInt() shl 4).toByte()
        // Enable channel BIAS/DRL:
        registers[12]/*RLDP*/ = registers[12] or (1 shl (channelNumber - 1)).toByte()
        registers[13]/*RLDN*/ = registers[13] or (1 shl (channelNumber - 1)).toByte()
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
        // check top bit is set => Disabled / false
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
            0 -> 6
            1 -> 1
            2 -> 2
            3 -> 3
            4 -> 4
            5 -> 8
            6 -> 12
            else -> 0
        }
    }

    fun setGain(gainInt: Int) {
        gain = when (gainInt) {
            6 -> 0
            1 -> 1
            2 -> 2
            3 -> 3
            4 -> 4
            8 -> 5
            12 -> 6
            else -> {
                0
            }
        }
    }

    fun setSamplingRate(hiResMode: Boolean, newSamplingRate: SamplingRate) {
        highResolutionMode = hiResMode
        samplingRate = newSamplingRate
        // Update CONFIG1:b7
        if (hiResMode) { // set top bit
            registers[0] = registers[0] or 0x80.toByte()
        } else { // top bit = 0
            registers[0] = registers[0] and 0x7F.toByte()
        }
        when (samplingRate) {
            SamplingRate.LP250 -> {
                registers[0] = registers[0] and 0xF8.toByte()  // Clear bottom 3 bits
                registers[0] = registers[0] or 0x06.toByte()   // Set
            }
            SamplingRate.LP500 -> {
                registers[0] = registers[0] and 0xF8.toByte()  // Clear bottom 3 bits
                registers[0] = registers[0] or 0x05.toByte()   // Set
            }
            SamplingRate.LP1000 -> {
                registers[0] = registers[0] and 0xF8.toByte()  // Clear bottom 3 bits
                registers[0] = registers[0] or 0x04.toByte()   // Set
            }
            else -> {
                Log.e(TAG, "setSamplingRate: INVALID STATE")
                exitProcess(-1)
            }
        }
        samplingRateSelected = true
    }

    fun getSamplingRateInt(): Int {
        if (highResolutionMode) {
            return when (samplingRate) {
                SamplingRate.LP250 -> 500
                SamplingRate.LP500 -> 1000
                SamplingRate.LP1000 -> 2000
                else -> 0
            }
        }
        if (!highResolutionMode) {
            return when (samplingRate) {
                SamplingRate.LP250 -> 250
                SamplingRate.LP500 -> 500
                SamplingRate.LP1000 -> 1000
                else -> 0
            }
        }

        return 0
    }

    enum class SamplingRate(val odr: Byte) {
        INVALID(0x07),
        LP1000(0x04),
        LP500(0x05),
        LP250(0x06)
    }

    companion object {
        private val TAG = ADS1298::class.java.simpleName
        val ADS1298_DEFAULT_REGISTERS = byteArrayOf(
            //  CONFIG1, CONFIG2, CONFIG3, LOFF
            0x06,
            0x00,
            0xCC.toByte(), // TODO: correct value for BIAS circuitry is 0xCC
            0x00,
            // CHnSET 1:8
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            0x81.toByte(),
            0x81.toByte(),
            // RLDP, RLDN, SENSP, SENSN, FLIP, STATP, STATN, GPIO
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            0x0F,
            // GPIO, PACE, RESP, CONFIG4, WCT1, WCT2
            0x00,
            0x00,
            0x00,
            0x00,
            0x00,
            0x00
        )
    }
}