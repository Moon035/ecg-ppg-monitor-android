package com.jiim.mahmoodms.throughput.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

object V3ClockExchange {
    data class Reading(val requestId: Int, val deviceReceiveUs: Long, val devicePreparedUs: Long,
                       val hostSendNs: Long, val hostReceiveNs: Long, val bounds: V3ClockBounds.Bounds,
                       val bootId: String? = null, val timestampRevision: Int = 1)
    fun request(id: Int): ByteArray {
        require(id > 0)
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(3).putInt(id).array()
    }
    fun decode(bytes: ByteArray, id: Int, sendNs: Long, receiveNs: Long): Reading? {
        if (bytes.size != 40 || id <= 0 || bytes[0].toInt() != 3 || bytes[1].toInt() != 1 ||
            bytes[2].toInt() !in 1..2 || bytes[3].toInt() != 0) return null
        val identity = bytes.copyOfRange(24,40)
        if (identity.all { it.toInt() == 0 }) return null
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (data.getInt(4) != id) return null
        val rx = data.getLong(8); val prepared = data.getLong(16)
        val bounds = V3ClockBounds.nominalTerms(sendNs, rx, prepared, receiveNs) ?: return null
        return Reading(id, rx, prepared, sendNs, receiveNs, bounds,
            V3Hex.encode(identity), bytes[2].toInt())
    }
}
