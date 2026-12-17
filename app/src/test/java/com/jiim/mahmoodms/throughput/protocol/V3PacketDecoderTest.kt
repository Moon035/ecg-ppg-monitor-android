package com.jiim.mahmoodms.throughput.protocol

import java.io.File
import java.util.Random
import org.junit.Assert.*
import org.junit.Test

class V3PacketDecoderTest {
    private data class Fixture(val name: String, val expected: V3SampleBlock, val bytes: ByteArray)

    private fun fixtures(): List<Fixture> {
        val candidates = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
            .take(5).map { File(it, "bioies-common/protocol/golden.tsv") }.toList()
        val file = candidates.firstOrNull { it.isFile }
        requireNotNull(file) { "Required shared golden.tsv not found; keep bioies-common beside android-prototyping" }
        return file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
            val f = line.split('\t')
            require(f.size == 10)
            val samples = f[8].split(',').map {
                val pair = it.split(':')
                DeviceSample(pair[0].toInt(), pair[1].toInt())
            }
            Fixture(f[0], V3SampleBlock(f[2].toInt(), f[3].toLong(), f[4].toLong(),
                f[5].toLong(), f[6].toLong(), f[7].toInt(), f[1].toInt(), samples),
                f[9].chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        }.also { assertEquals(4, it.size) }
    }

    private fun block(bytes: ByteArray): V3SampleBlock {
        val result = V3PacketDecoder.decode(bytes)
        assertTrue("Expected success, got $result", result is V3DecodeResult.Success)
        return (result as V3DecodeResult.Success).block
    }

    private fun rejected(bytes: ByteArray, error: V3DecodeError) {
        assertEquals(V3DecodeResult.Failure(error), V3PacketDecoder.decode(bytes))
    }

    @Test fun sharedCWireVectorsDecodeExactly() {
        fixtures().forEach { assertEquals(it.name, it.expected, block(it.bytes)) }
    }

    @Test fun everyTruncationAndTrailingBytesAreRejected() {
        fixtures().forEach { fixture ->
            for (length in 0 until fixture.bytes.size) {
                rejected(fixture.bytes.copyOf(length), V3DecodeError.LENGTH)
            }
            rejected(fixture.bytes + byteArrayOf(0), V3DecodeError.LENGTH)
        }
        rejected(ByteArray(245), V3DecodeError.LENGTH)
    }

    @Test fun invalidHeaderFieldsAreRejected() {
        val original = fixtures().first { it.name == "ecg_ten_samples" }.bytes
        val cases = listOf(
            Triple(0, 2, V3DecodeError.VERSION), Triple(1, 2, V3DecodeError.TYPE),
            Triple(2, 8, V3DecodeError.HEADER), Triple(4, 0, V3DecodeError.HEADER),
            Triple(24, 0, V3DecodeError.COUNT), Triple(24, 43, V3DecodeError.COUNT),
            Triple(26, 0, V3DecodeError.HEADER), Triple(26, 9, V3DecodeError.HEADER),
            Triple(27, 3, V3DecodeError.FORMAT), Triple(28, 31, V3DecodeError.HEADER),
            Triple(30, 1, V3DecodeError.HEADER), Triple(31, 1, V3DecodeError.HEADER)
        )
        cases.forEach { (offset, value, error) ->
            rejected(original.copyOf().apply { this[offset] = value.toByte() }, error)
        }
    }

    @Test fun deltasMustStartAtZeroAndStrictlyIncrease() {
        val original = fixtures().first().bytes
        rejected(original.copyOf().apply { this[32] = 1 }, V3DecodeError.DELTA)
        rejected(original.copyOf().apply { this[37] = 0; this[38] = 0 }, V3DecodeError.DELTA)
        rejected(original.copyOf().apply { this[42] = 1; this[43] = 0 }, V3DecodeError.DELTA)
    }

    @Test fun timestampOverflowIsRejectedAndInvalidQualityIsPreserved() {
        val fixture = fixtures().last()
        val decoded = block(fixture.bytes)
        assertFalse(decoded.timingValid)
        assertEquals(Long.MAX_VALUE, decoded.firstTickUs + decoded.samples.last().deltaUs)
        rejected(fixture.bytes.copyOf().apply { this[16] = 1 }, V3DecodeError.TICK_OVERFLOW)
        rejected(fixture.bytes.copyOf().apply { this[23] = 0x80.toByte() }, V3DecodeError.TICK_OVERFLOW)
        assertTrue(block(fixtures().first().bytes).timingValid)
    }

    @Test fun sourceByteArrayIsNotRetained() {
        val fixture = fixtures().first()
        val decoded = block(fixture.bytes)
        fixture.bytes.fill(0)
        assertEquals(fixture.expected, decoded)
    }

    @Test fun maximumPayloadAndUnsignedCountersAreSupported() {
        for ((format, count) in listOf(1 to 42, 2 to 53)) {
            val width = if (format == 1) 3 else 2
            val bytes = ByteArray(32 + count * (width + 2))
            fun put(offset: Int, value: Long, size: Int) {
                for (i in 0 until size) bytes[offset + i] = (value ushr (8 * i)).toByte()
            }
            put(0, 3, 1); put(1, 1, 1); put(4, 0xffffffffL, 4)
            put(8, 0xffffffffL, 4); put(12, 0xffffffffL, 4)
            put(24, count.toLong(), 2); put(26, 8, 1); put(27, format.toLong(), 1); put(28, 32, 2)
            for (i in 0 until count) {
                put(32 + i * (width + 2), i * 1000L, 2)
                put(34 + i * (width + 2), -1, width)
            }
            val decoded = block(bytes)
            assertEquals(count, decoded.samples.size)
            assertEquals(0xffffffffL, decoded.packetSequence)
            assertEquals(0xffffffffL, decoded.firstSampleIndex)
            assertTrue(decoded.samples.all { it.rawValue == -1 })
        }
    }

    @Test fun arbitraryAndMutatedInputsNeverThrow() {
        val random = Random(12345)
        val golden = fixtures()
        repeat(10000) {
            val bytes = ByteArray(random.nextInt(300)).apply { random.nextBytes(this) }
            V3PacketDecoder.decode(bytes)
            val mutated = golden[it % golden.size].bytes.copyOf()
            val index = random.nextInt(mutated.size)
            mutated[index] = (mutated[index].toInt() xor (1 shl random.nextInt(8))).toByte()
            val result = V3PacketDecoder.decode(mutated)
            if (result is V3DecodeResult.Success) {
                val b = result.block
                assertEquals(0, b.samples.first().deltaUs)
                assertTrue(b.samples.zipWithNext().all { (a, c) -> a.deltaUs < c.deltaUs })
                assertTrue(b.firstTickUs <= Long.MAX_VALUE - b.samples.last().deltaUs)
            }
        }
    }
}
