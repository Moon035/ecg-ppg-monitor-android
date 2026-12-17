package com.jiim.mahmoodms.throughput.protocol

data class V3CompletionAudit(val streamId: Long, val samples: Long, val packets: Long) {
    enum class Result { MATCH, WAIT, MISMATCH }
    fun compare(stream: Long?, hostSamples: Long, hostPackets: Long): Result {
        if (hostSamples < 0 || hostPackets < 0 || samples == 0L || packets == 0L) return Result.MISMATCH
        if (stream != null && stream != streamId) return Result.MISMATCH
        if (hostSamples > samples || hostPackets > packets) return Result.MISMATCH
        return if (hostSamples == samples && hostPackets == packets && stream == streamId) Result.MATCH else Result.WAIT
    }
    companion object {
        fun decode(bytes: ByteArray): V3CompletionAudit? {
            if (bytes.size != 24 || bytes[0].toInt() != 3 || bytes[1].toInt() != 0 ||
                bytes[2].toInt() != 0 || bytes[3].toInt() != 0 || bytes[15] < 0 || bytes[23] < 0) return null
            fun le(offset: Int, count: Int): Long {
                var value = 0L
                repeat(count) { value = value or ((bytes[offset+it].toLong() and 255) shl (8*it)) }
                return value
            }
            val stream = le(4,4)
            if (stream == 0L) return null
            return V3CompletionAudit(stream,le(8,8),le(16,8))
        }
    }
}
