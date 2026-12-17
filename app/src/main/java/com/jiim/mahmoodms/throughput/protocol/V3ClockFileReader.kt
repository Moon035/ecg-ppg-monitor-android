package com.jiim.mahmoodms.throughput.protocol

import java.io.File

// Strict clock-record validation, separate from raw packet replay.
object V3ClockFileReader {
    private const val CLOCK_HEADER = "request_id\thost_send_ns\tdevice_receive_us\tdevice_prepared_us\thost_receive_ns\toffset_lower_ns\toffset_upper_ns\tboot_id"
    fun read(session: File, ppm: Double): List<V3ClockExchange.Reading> {
        val readings = ArrayList<V3ClockExchange.Reading>()
        val guard = V3BootGuard()
        val envelope = V3ClockEnvelope(ppm)
        V3RecordingFiles.input(session,"clock.tsv",V3RecordingPolicy.MAX_CLOCK_FILE_BYTES).bufferedReader().use { reader ->
            val header = reader.readLine()
            val revised = header == "$CLOCK_HEADER\ttimestamp_revision"
            require(revised || header == CLOCK_HEADER) { "Unsupported clock header; boot identity required" }
            reader.lineSequence().forEach { line ->
                require(readings.size < V3RecordingPolicy.MAX_CLOCK_EXCHANGES) { "Clock exchange limit exceeded" }
                val c = line.split('\t')
                require(c.size == if (revised) 9 else 8) { "Invalid clock row" }
                val id = c[0].toInt(); val send = c[1].toLong(); val rx = c[2].toLong()
                val prepared = c[3].toLong(); val received = c[4].toLong()
                val bounds = requireNotNull(V3ClockBounds.nominalTerms(send, rx, prepared, received)) { "Invalid clock order" }
                require(bounds.earliestOffsetNs == c[5].toLong() && bounds.latestOffsetNs == c[6].toLong()) { "Clock bounds mismatch" }
                val revision = if (revised) c[8].toInt() else 1
                require(revision in 1..2) { "Unsupported clock timestamp revision" }
                val reading = V3ClockExchange.Reading(id, rx, prepared, send, received, bounds, c[7], revision)
                require(guard.accept(c[7]) && envelope.add(reading)) { "Mixed boot identity or inconsistent clock exchanges" }
                readings.add(reading)
            }
        }
        require(readings.size >= 3 && readings.last().devicePreparedUs - readings.first().deviceReceiveUs >= 10_000_000) {
            "At least three clock exchanges spanning ten seconds are required"
        }
        return readings
    }
}
