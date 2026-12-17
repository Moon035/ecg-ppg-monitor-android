package com.jiim.mahmoodms.throughput.protocol

// Optional extended status; old two-byte status remains readable.
data class V3DeviceDiagnostics(val sensor: Int, val fault: Int, val queueHigh: Int, val rateHz: Int,
                               val transportFault: Int = 0) {
    val sensorName: String get() = if(sensor == 1) "ECG" else "PPG"
    val explanation: String get() {
        val source = if(sensor == 1) when(fault) {
            1 -> "Device clock failed"
            2 -> "Acquisition could not start"
            3 -> "No new ECG conversion arrived"
            4 -> "ECG read was late, overlapped, or missed a conversion"
            5 -> "ECG sample timestamp capture failed"
            6 -> "ECG sample buffering or packet encoding failed"
            7 -> "ECG stop sample count did not match"
            8 -> "ECG transport stopped"
            9 -> "Completed ECG sample buffer filled up"
            10 -> "ECG start failed: sample buffer was not ready"
            11 -> "ECG start failed: device clock was not ready"
            12 -> "ECG start failed: hardware timestamp capture could not enable"
            13 -> "ECG start failed: SPI initialization commands failed or timed out"
            14 -> "ECG start failed: ADS1292 chip ID was not recognized"
            15 -> "ECG start failed: channel or sample-rate configuration mismatch"
            16 -> "ECG start failed: ADS1292 wake command failed or timed out"
            17 -> "ECG outgoing data buffer filled up; Bluetooth could not keep up"
            18 -> "ECG sample index, timestamp, or value was invalid"
            19 -> "ECG packet encoding failed"
            20 -> "ECG outgoing packet queue failed"
            21 -> "ECG sample buffer ownership check failed"
            else -> null
        } else when(fault) {
            1 -> "PPG ADC acquisition or DMA timing failed"
            2 -> "PPG sample buffering or packet encoding failed"
            3 -> "PPG transport stopped"
            4 -> "PPG acquisition could not start"
            5 -> "PPG acquisition could not stop cleanly"
            else -> null
        }
        val link = when(transportFault) {
            1 -> "Bluetooth connection closed"
            2 -> "Data notifications were disabled"
            3 -> "Bluetooth stack rejected a data send"
            4 -> "Device could not reply to a clock request"
            5 -> "Device could not update its status"
            6 -> "Device could not update final sample counts"
            7 -> "Device could not update diagnostics"
            8 -> "Firmware session stopped"
            else -> null
        }
        val description = listOfNotNull(source,link).joinToString(". ").ifEmpty {
            if (fault == 0 && transportFault == 0) "Failed status contained no cause code"
            else "Unrecognized firmware error; preserve the raw recording for diagnosis"
        }
        return "$description [sensor=$sensor, fault=$fault, transport=$transportFault]"
    }
    companion object {
        fun decode(bytes: ByteArray): V3DeviceDiagnostics? {
            if (bytes.size != 8 || bytes[0].toInt() != 3) return null
            fun u(i: Int) = bytes[i].toInt() and 255
            if (u(2) !in 1..2) return null
            return V3DeviceDiagnostics(u(2),u(3),u(4),u(6) or (u(7) shl 8),u(5))
        }
    }
}
