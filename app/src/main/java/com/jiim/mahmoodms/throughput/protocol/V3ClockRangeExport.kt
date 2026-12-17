package com.jiim.mahmoodms.throughput.protocol

import java.io.Writer
import java.util.Locale

// Separate derived output. Never overwrite raw device timestamps.
object V3ClockRangeExport {
    fun write(readings: List<V3ClockExchange.Reading>, ticks: Sequence<Long>, output: Writer,
              maxRateErrorPpm: Double, rateBoundEvidence: String, tickResolutionUs: Double = 1.0) {
        require(rateBoundEvidence.isNotBlank())
        val model = V3ClockEnvelope(maxRateErrorPpm, tickResolutionUs)
        val boot = V3BootGuard()
        var valid = readings.isNotEmpty()
        for (reading in readings) {
            if (!boot.accept(reading.bootId) || !model.add(reading)) valid = false
        }
        val evidence = rateBoundEvidence.replace('\t',' ').replace('\n',' ').replace('\r',' ')
        output.write("# conditional_clock_range; not synchronization certification\n")
        output.write("# max_rate_error_ppm=$maxRateErrorPpm; tick_resolution_us=$tickResolutionUs; evidence=$evidence\n")
        output.write("device_tick_us\thost_origin_ns\tlower_relative_ns\tupper_relative_ns\twidth_ns\tstatus\tboot_id\n")
        for (tick in ticks) {
            val range = if (valid) model.map(tick) else null
            if (range == null) {
                val status = if (!valid) "INVALID_CLOCK_RECORDS" else "UNAVAILABLE_COVERAGE"
                output.write("$tick\t\t\t\t\t$status\t${boot.bootId ?: ""}\n")
            } else {
                val low = String.format(Locale.US,"%.3f",range.lowerRelativeNs)
                val high = String.format(Locale.US,"%.3f",range.upperRelativeNs)
                val width = String.format(Locale.US,"%.3f",range.upperRelativeNs-range.lowerRelativeNs)
                output.write("$tick\t${range.hostOriginNs}\t$low\t$high\t$width\tCONDITIONAL\t${boot.bootId}\n")
            }
        }
        output.flush()
    }
}
