package com.jiim.mahmoodms.throughput.protocol

import java.io.File
import java.io.Writer

// Reuse the recording decoder and compare every saved sample character.
object V3PacketReplay {
    private const val MAX_SAMPLES = V3RecordingPolicy.MAX_SAMPLES
    fun read(session: File, manifest: Map<String,String>, format: Int): List<Long> {
        val expected = manifest["samples"]?.toLongOrNull()
        require(expected != null && expected in 1L..MAX_SAMPLES.toLong()) { "Invalid sample count" }
        val ticks = V3ReplayTicks(expected.toInt())
        V3RecordingFiles.input(session,"samples.tsv").bufferedReader().use { sampleReader ->
            val compare = object : Writer() {
                override fun write(chars: CharArray, offset: Int, length: Int) {
                    for (i in offset until offset + length) {
                        require(sampleReader.read() == chars[i].toInt()) { "samples.tsv differs from packet replay" }
                    }
                }
                override fun flush() {}
                override fun close() {}
            }
            val discard = object : Writer() {
                override fun write(chars: CharArray, offset: Int, length: Int) {}
                override fun flush() {}
                override fun close() {}
            }
            V3RawRecorder(discard, compare, format = format).use { replay ->
                check(replay.confirmStart())
                V3RecordingFiles.input(session,"packets.tsv").bufferedReader().use { reader ->
                    require(reader.readLine() == "host_received_ns\tpacket_hex") { "Invalid packet header" }
                    reader.lineSequence().forEach { line ->
                        require(line.length <= 520) { "Oversized packet row" }
                        val c = line.split('\t')
                        require(c.size == 2 && c[1].length in 64..488 && c[1].length % 2 == 0 &&
                            c[1].all { it in '0'..'9' || it in 'a'..'f' }) { "Invalid packet encoding" }
                        val bytes = c[1].chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                        val arrival = c[0].toLong()
                        require(arrival >= 0 && replay.receive(bytes, arrival)) { "Packet replay failed: ${replay.failure}" }
                        val block = (V3PacketDecoder.decode(bytes) as V3DecodeResult.Success).block
                        require(ticks.size + block.samples.size <= MAX_SAMPLES) { "Sample limit exceeded" }
                        block.samples.forEach { ticks.append(block.firstTickUs + it.deltaUs) }
                    }
                }
                require(sampleReader.read() == -1) { "Extra sample rows" }
                require(ticks.isNotEmpty() && manifest["samples"]?.toLongOrNull() == replay.acceptedSamples &&
                    manifest["packets"]?.toLongOrNull() == replay.acceptedPackets) { "Manifest count mismatch" }
            }
        }
        return ticks
    }
}

// Primitive storage avoids retaining a boxed Long for every recorded sample.
internal class V3ReplayTicks(expectedCount: Int) : AbstractList<Long>() {
    init { require(expectedCount in 1..V3RecordingPolicy.MAX_SAMPLES) }
    private val values = LongArray(expectedCount)
    override var size: Int = 0
        private set
    override fun get(index: Int): Long {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("Sample index: $index")
        return values[index]
    }
    fun append(tick: Long) {
        require(size < values.size) { "Manifest sample count exceeded" }
        values[size++] = tick
    }
}
