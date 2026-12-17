package com.jiim.mahmoodms.throughput.protocol

data class DeviceSample(val deltaUs: Int, val rawValue: Int)

// Device ticks are not synchronized host timestamps.
data class V3SampleBlock(
    val flags: Int,
    val streamId: Long,
    val packetSequence: Long,
    val firstSampleIndex: Long,
    val firstTickUs: Long,
    val channelId: Int,
    val sampleFormat: Int,
    val samples: List<DeviceSample>
) {
    val timingValid: Boolean get() = flags and V3PacketDecoder.FLAG_TIMING_INVALID == 0
}

enum class V3DecodeError {
    LENGTH, VERSION, TYPE, HEADER, FORMAT, COUNT, DELTA, TICK_OVERFLOW
}

sealed class V3DecodeResult {
    data class Success(val block: V3SampleBlock) : V3DecodeResult()
    data class Failure(val error: V3DecodeError) : V3DecodeResult()
}

// Call only after explicit v3 negotiation; never guess from legacy bytes.
object V3PacketDecoder {
    const val HEADER_BYTES = 32
    const val MAX_PACKET_BYTES = 244
    const val FORMAT_ECG24 = 1
    const val FORMAT_PPG16 = 2
    const val FLAG_GAP_BEFORE = 1
    const val FLAG_PARTIAL = 2
    const val FLAG_TIMING_INVALID = 4

    fun decode(bytes: ByteArray): V3DecodeResult {
        fun fail(error: V3DecodeError) = V3DecodeResult.Failure(error)
        if (bytes.size !in HEADER_BYTES..MAX_PACKET_BYTES) return fail(V3DecodeError.LENGTH)
        if (u8(bytes, 0) != 3) return fail(V3DecodeError.VERSION)
        if (u8(bytes, 1) != 1) return fail(V3DecodeError.TYPE)
        if (le(bytes, 28, 2) != HEADER_BYTES.toLong() || le(bytes, 30, 2) != 0L) {
            return fail(V3DecodeError.HEADER)
        }
        val flags = le(bytes, 2, 2).toInt()
        val streamId = le(bytes, 4, 4)
        val channelId = u8(bytes, 26)
        if (flags and 7.inv() != 0 || streamId == 0L || channelId !in 1..8) {
            return fail(V3DecodeError.HEADER)
        }
        val format = u8(bytes, 27)
        val width = when (format) {
            FORMAT_ECG24 -> 3
            FORMAT_PPG16 -> 2
            else -> return fail(V3DecodeError.FORMAT)
        }
        val count = le(bytes, 24, 2).toInt()
        if (count !in 1..((MAX_PACKET_BYTES - HEADER_BYTES) / (2 + width))) {
            return fail(V3DecodeError.COUNT)
        }
        if (bytes.size != HEADER_BYTES + count * (2 + width)) return fail(V3DecodeError.LENGTH)
        // Reserve the high bit to keep exact timestamps in JVM Long.
        if (u8(bytes, 23) and 0x80 != 0) return fail(V3DecodeError.TICK_OVERFLOW)
        val firstTick = le(bytes, 16, 8)
        val samples = ArrayList<DeviceSample>(count)
        for (i in 0 until count) {
            val offset = HEADER_BYTES + i * (2 + width)
            val delta = le(bytes, offset, 2).toInt()
            if ((i == 0 && delta != 0) || (i > 0 && delta <= samples[i - 1].deltaUs)) {
                return fail(V3DecodeError.DELTA)
            }
            if (firstTick > Long.MAX_VALUE - delta) return fail(V3DecodeError.TICK_OVERFLOW)
            val raw = le(bytes, offset + 2, width)
            val modulus = 1L shl (8 * width)
            val signed = if (raw >= modulus / 2) raw - modulus else raw
            samples.add(DeviceSample(delta, signed.toInt()))
        }
        return V3DecodeResult.Success(V3SampleBlock(flags, streamId, le(bytes, 8, 4),
            le(bytes, 12, 4), firstTick, channelId, format, samples.toList()))
    }

    private fun u8(bytes: ByteArray, offset: Int): Int = bytes[offset].toInt() and 0xff

    private fun le(bytes: ByteArray, offset: Int, width: Int): Long {
        var value = 0L
        for (i in 0 until width) value = value or (u8(bytes, offset + i).toLong() shl (8 * i))
        return value
    }
}
