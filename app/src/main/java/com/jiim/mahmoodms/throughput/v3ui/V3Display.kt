package com.jiim.mahmoodms.throughput.v3ui

// Display conversion for current v3 firmware; raw recordings stay unchanged.
object V3Display {
    fun axisPadding(min: Double, max: Double, format: Int): Double =
        maxOf(kotlin.math.abs(volts(1, format)), (max - min) * 0.1)

    fun axisLabel(value: Double, span: Double): String {
        val decimals = when {
            span < 0.0001 -> 7
            span < 0.01 -> 5
            else -> 3
        }
        return java.lang.String.format(java.util.Locale.US, "% .${decimals}f", value).trim()
    }
    fun volts(raw: Int, format: Int): Double = if (format in 1..2)
        com.jiim.mahmoodms.throughput.protocol.V3CsvFiles.volts(raw, format) else raw.toDouble()
    fun state(phase: String): String = when (phase) {
        "RUN", "HEALTH" -> "Recording"
        "READY" -> "Ready"
        "FAILED" -> "Stopped · error"
        "CLOSED" -> "Finished"
        "DISCONNECTED" -> "Disconnected"
        "STOP", "DRAIN", "AUDIT" -> "Finishing…"
        "CLOCK_WRITE", "CLOCK_READ" -> "Preparing…"
        "START", "CONFIRM" -> "Starting…"
        else -> "Connecting…"
    }
    fun errorSummary(message: String): String {
        val label = message.substringBefore(": v3 ", "")
        return (if (label.isEmpty()) "" else "$label — ") + error(message)
    }
    fun error(message: String): String = when {
        "Connection was not created" in message -> "Bluetooth connection could not start. Check Bluetooth and sensor power, then reconnect."
        "clock-service-missing" in message -> "Update this sensor to v3 firmware, then reconnect."
        "group-cancelled" in message -> "Recording stopped because another sensor failed. Check the first sensor error."
        "command:133" in message -> "The sensor did not complete a Bluetooth command (133). Reconnect and test this sensor alone."
        "device-fault:" in message -> message.substringBefore(" — ").substringAfter(" | ",
            "The sensor stopped recording. Its detailed cause was not reported. Save the raw ZIP before reconnecting.")
        "sample-timeout" in message -> "No new samples arrived in time. Check sensor power and reconnect."
        "timeout:" in message || "timed out" in message -> "The sensor did not respond in time. Reconnect and try again."
        "mtu:" in message || "subscribe" in message -> "Sensor setup did not finish. Reconnect and try again."
        else -> message.substringBefore(" — ")
    }
}
