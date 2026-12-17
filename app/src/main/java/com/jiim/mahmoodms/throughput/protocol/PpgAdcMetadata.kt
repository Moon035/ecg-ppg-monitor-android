package com.jiim.mahmoodms.throughput.protocol

/** Versioned ADC description; absent or malformed data must never imply legacy settings. */
data class PpgAdcMetadata(val resolution: Int, val reference: Int, val gain: Int) {
    val usesSupplyReference: Boolean get() = reference == 2
    val upperEndpointCode: Int get() = (1 shl resolution) - 1

    companion object {
        // Proposed wire format: version, resolution bits, reference ID, gain ID.
        // Reference 1 = internal 0.6 V; 2 = VDD/4. Gain 1 = 1/6; 2 = 1/4; 3 = 1/2.
        fun decode(bytes: ByteArray): PpgAdcMetadata? {
            if (bytes.size != 4 || bytes[0].toInt() != 1) return null
            val bits = bytes[1].toInt() and 0xff
            val reference = bytes[2].toInt() and 0xff
            val gain = bytes[3].toInt() and 0xff
            if (!((bits == 14 && reference == 1 && gain == 1) ||
                  (bits == 12 && reference == 2 && gain in 2..3))) return null
            return PpgAdcMetadata(bits, reference, gain)
        }
    }

    /** Supply voltage must be measured or explicitly marked as nominal by the caller. */
    fun voltage(raw: Int, vdd: Double? = null): Double? = when {
        resolution == 14 && reference == 1 && gain == 1 -> raw * 3.6 / 16384.0
        resolution == 12 && reference == 2 && gain == 2 && vdd != null && vdd.isFinite() && vdd > 0 -> raw * vdd / 4096.0
        resolution == 12 && reference == 2 && gain == 3 && vdd != null && vdd.isFinite() && vdd > 0 -> raw * vdd / 8192.0
        else -> null
    }
}

// Captured at Start so every sample in the session uses the same voltage scale.
data class PpgSessionConfig(
    val adc: PpgAdcMetadata? = null,
    val adcSource: String = "unknown",
    val measuredVdd: Double? = null
) {
    companion object {
        const val NOMINAL_VDD = 3.3
        fun validMeasuredVdd(value: Double): Boolean = value in 1.7..3.6
    }

    init { require(measuredVdd == null || validMeasuredVdd(measuredVdd)) }

    val vddUsed: Double? get() = if (adc?.usesSupplyReference == true) measuredVdd ?: NOMINAL_VDD else null
    private val vddSource: String get() = when {
        adc == null -> "unknown"
        vddUsed == null -> "not_applicable"
        measuredVdd == null -> "nominal_assumed"
        else -> "measured_user_entered"
    }

    fun voltage(raw: Int): Double? = adc?.voltage(raw, vddUsed)

    fun fileFields(): String {
        val conversion = when {
            adc == null -> "UNKNOWN_voltage_unavailable"
            !adc.usesSupplyReference -> "0.6V_reference_gain1over6_signed14"
            else -> {
                val gain = if (adc.gain == 2) 4 else 2
                val basis = if (measuredVdd == null) "nominal" else "measured"
                "VDD4_reference_gain1over${gain}_12bit_${basis}_VDD_${vddUsed}V"
            }
        }
        val calibration = when {
            adc == null -> "unavailable"
            vddSource == "measured_user_entered" -> "measured_vdd_only"
            else -> "nominal_not_measured"
        }
        return "voltage_conversion=$conversion\nadc_metadata_source=$adcSource\n" +
            "voltage_calibration=$calibration\n" + vddFields()
    }

    fun vddFields(): String = "ppg_vdd_volts=${vddUsed ?: "unavailable"}\nppg_vdd_source=$vddSource\n"
}

data class PpgAdcEndpointSummary(
    val samples: Long,
    val atOrBelowZero: Long,
    val atOrAboveMaximum: Long,
    val maximumCode: Int
) {
    fun fileFields(): String =
        "ppg_endpoint_samples=$samples\nppg_adc_at_or_below_zero=$atOrBelowZero\n" +
            "ppg_adc_at_or_above_max=$atOrAboveMaximum\nppg_adc_max_code=$maximumCode\n"
}
