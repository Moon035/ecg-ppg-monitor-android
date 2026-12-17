package com.jiim.mahmoodms.throughput.peripherals

import com.jiim.mahmoodms.throughput.DeviceControlActivity
import kotlin.experimental.or

class ADS1292 {
    // ADS1291/2 settings:
    val ads1292Gain: Ads1292Gain = Ads1292Gain.G2
    val ads1292Mode: Ads1292Mode = Ads1292Mode.Normal

    // ADS1291/2 registers
    var ADS1292_CONFIG1: Byte = 0x01
    var ADS1292_CONFIG2: Byte = 0xA0.toByte()
    var ADS1292_CH1SET: Byte = 0x10.toByte()
    var ADS1292_CH2SET: Byte = 0x10.toByte()
    var ADS1292_RLDSENS: Byte = 0x2C.toByte()

    private fun getAds1292Registers(): ByteArray {
        return byteArrayOf(
            ADS1292_CONFIG1,
            ADS1292_CONFIG2,
            ADS1292_CH1SET,
            ADS1292_CH2SET,
            ADS1292_RLDSENS
        )
    }

    private fun getAds1292SamplingRate(): Int {
        return when (ADS1292_CONFIG1) {
            0x00.toByte() -> 125
            0x01.toByte() -> 250
            0x02.toByte() -> 500
            0x03.toByte() -> 1000
            0x04.toByte() -> 2000
            0x05.toByte() -> 4000
            else -> 125
        }
    }

    enum class Ads1292Gain(val gain: Byte) {
        G6(0x00), G1(0x01), G2(0x02), G3(0x03), G4(0x04), G8(0x05), G12(0x06)
    }

    enum class Ads1292Mode(val mode: Byte) {
        Normal(0x00),
        Input_Shorted(0x01),
        RLD_MEASURE(0x02),
        MVDD(0x03),
        Temperature(0x04),
        Test_Signal(0x05),
        RLD_DRP(0x06),
        RLD_DRM(0x07),
        RLD_DRPM(0x08),
        Route_PN_to_Inputs(0x09)
    }

    private fun getAds1292channelConfig(
        enabled: Boolean,
        gain: Ads1292Gain = Ads1292Gain.G6,
        mode: Ads1292Mode = Ads1292Mode.Normal
    ): Byte {
        if (!enabled) return 0x81.toByte()
        val gainSetting = gain.gain.toInt()
        return (gainSetting shl 4).toByte() or mode.mode
    }
}