package com.jiim.mahmoodms.throughput.peripherals

import android.util.Log
import com.jiim.mahmoodms.throughput.DeviceControlActivity
import java.util.*
import kotlin.collections.ArrayList

class Peripherals : ArrayList<Peripherals.IC>() {
    var received: Boolean = false
    var info: String? = null // raw info from device
        set(value) {
            received = true
            field = value
            val peripheralInfoSplit = value?.split("|")
            if (peripheralInfoSplit != null) {
                var i = 0
                for (substring in peripheralInfoSplit) {
                    Log.d(TAG, "[peripherals, raw][$i] = $substring")
                    val icType = getIcFromString(substring)
                    this.add(icType)
                    // TODO: SAVE RAW IF ADS129x (1-8)
                    i += 1
                }
            }
            Log.d(TAG, "[Peripherals, raw] from Device: $value")
            Log.d(TAG, "[Peripherals, parsed]: $this")
        }
    // Locations:
    var ppg_idx = 0
    var ads1299_idx = 0
    var ads129x_idx = 0
    var ads1292_idx = 0
    var imu_lowG_idx = 0    // e.g. ICM42688/ICM20948
    var imu_highG_idx = 0   // e.g. ADXL375

    fun resetState() {
        ads1299_idx = 0
        ads1292_idx = 0
        ads129x_idx = 0
        imu_lowG_idx = 0
        imu_highG_idx = 0
        info = null
        received = false
        this.clear()
    }

    override fun toString(): String {
        var str = "["
        for (i in 0 until this.size) {
            str += this[i].toString()
            str += if (i == this.size-1) "" else ", "
        }
        str += "]"
        return str
    }

    fun isDummy(): Boolean {
        for (i in 0 until this.size) {
            if (this[i] == IC.PPGDUMMY) {
                return true
            }
        }
        return false
    }

    fun hasPPG(): Boolean {
        for (i in 0 until this.size) {
            if (this[i] == IC.PPG || this[i] == IC.PPGDUMMY) {
                ppg_idx = i
                return true
            }
        }
        return false
    }

    fun hasAds1299(): Boolean {
        for (i in 0 until this.size) {
            if (this[i] == IC.ADS1299_4 || this[i] == IC.ADS1299_6 || this[i] == IC.ADS1299) {
                ads1299_idx = i
                return true
            }
        }
        return false
    }

    fun hasAds129x(): Boolean {
        for (i in 0 until this.size) {
            if (this[i] == IC.ADS1294 || this[i] == IC.ADS1296 || this[i] == IC.ADS1298) {
                ads129x_idx = i
                return true
            }
        }
        return false
    }

    fun hasAds1292(): Boolean {
        for (i in 0 until this.size) {
            if (this[i] == IC.ADS1291 || this[i] == IC.ADS1292) {
                ads1292_idx = i
                return true
            }
        }
        return false
    }

    fun hasIMU(): Boolean {
        for (i in 0 until this.size) {
            if (this[i] == IC.ICM20948 || this[i] == IC.ICM42688P) {
                imu_lowG_idx = i
                return true
            }
        }
        return false
    }

    fun getIcFromString(string: String): IC {
        return when (string.lowercase(Locale.ROOT)) {
            "ads1291" -> IC.ADS1291
            "ads1292" -> IC.ADS1292
            "ads1299-4" -> IC.ADS1299_4
            "ads1299-6" -> IC.ADS1299_6
            "ads1299" -> IC.ADS1299
            "ads1294", "ads1294r" -> IC.ADS1294
            "ads1296", "ads1296r" -> IC.ADS1296
            "ads1298", "ads1298r" -> IC.ADS1298
            "icm20948", "icm-20948" -> IC.ICM20948
            "icm42688", "icm-42688-p", "icm-42688" -> IC.ICM42688P
            "bioiesdummyppg" -> IC.PPGDUMMY
            "sfh_7070" -> IC.PPG
            else -> IC.UNKNOWN
        }
    }

    enum class IC(val s: String) {
        ADS1292("ADS1292"), ADS1291("ADS1291"),
        ADS1294("ADS1294"), ADS1296("ADS1296"), ADS1298("ADS1298"),
        ADS1299_4("ADS1299-4"), ADS1299_6("ADS1299-6"), ADS1299("ADS1299"),
        ICM20948("ICM20948"), ICM42688P("ICM-42688-P"),
        PPG("PPG"), PPGDUMMY("PPGDUMMY"), UNKNOWN("UNKNOWN")
    }

    companion object {
        private val TAG = Peripherals::class.java.simpleName
    }
}