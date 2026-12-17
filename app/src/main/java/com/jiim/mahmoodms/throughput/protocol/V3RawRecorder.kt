package com.jiim.mahmoodms.throughput.protocol

import java.io.Closeable
import java.io.IOException
import java.io.Writer

// One worker owns this recorder. Do not call disk writes from a BLE callback.
class V3RawRecorder(
    private val packets: Writer,
    private val samples: Writer,
    private val channel: Int = 1,
    private val format: Int = V3PacketDecoder.FORMAT_ECG24
) : Closeable {
    enum class State { WAITING, RECORDING, FAILED, CLOSED }
    var state = State.WAITING
        private set
    var failure: String? = null
        private set
    var acceptedPackets = 0L
        private set
    var acceptedSamples = 0L
        private set
    private var stream: Long? = null
    var sampleFormat: Int? = if (format == 0) null else format
        private set
    val streamId: Long? get() = stream
    private var nextPacket = 0L
    private var nextSample = 0L
    private var lastTick: Long? = null
    private var lastArrival: Long? = null

    init {
        require(channel in 1..8)
        require(format in 0..2)
        try {
            packets.write("host_received_ns\tpacket_hex\n")
            samples.write("stream_id\tpacket_sequence\tsample_index\tchannel\traw_value\tdevice_tick_us\thost_received_ns\tflags\n")
            packets.flush()
            samples.flush()
        } catch (e: IOException) {
            fail("writer:${e.javaClass.simpleName}")
        }
    }

    // Invoke only after discovery, subscription, MTU and running-status confirmation.
    fun confirmStart(): Boolean {
        if (state != State.WAITING) return false
        state = State.RECORDING
        return true
    }

    fun receive(bytes: ByteArray, hostReceivedNs: Long): Boolean {
        if (state != State.RECORDING) return false
        try {
            // Preserve malformed and rejected packets before interpreting them.
            packets.write("$hostReceivedNs\t${V3Hex.encode(bytes)}\n")
            packets.flush()
            val decoded = V3PacketDecoder.decode(bytes)
            if (decoded !is V3DecodeResult.Success) return fail("decode:$decoded")
            val block = decoded.block
            if (lastArrival?.let { hostReceivedNs < it } == true) return fail("arrival-regression")
            if (block.channelId != channel || sampleFormat?.let { block.sampleFormat != it } == true)
                return fail("unexpected-channel-format")
            if (stream != null && stream != block.streamId) return fail("stream-changed")
            if (block.packetSequence != nextPacket) return fail("packet-sequence")
            if (block.firstSampleIndex != nextSample) return fail("sample-sequence")
            if (!block.timingValid || block.flags and V3PacketDecoder.FLAG_GAP_BEFORE != 0)
                return fail("timing-or-gap-flag")
            if (lastTick?.let { block.firstTickUs <= it } == true) return fail("device-time-regression")
            val rows = buildString {
                block.samples.forEachIndexed { i, sample ->
                    val index = (block.firstSampleIndex + i) and 0xffffffffL
                    append("${block.streamId}\t${block.packetSequence}\t$index\t${block.channelId}\t${sample.rawValue}\t${block.firstTickUs + sample.deltaUs}\t$hostReceivedNs\t${block.flags}\n")
                }
            }
            samples.write(rows)
            samples.flush()
            stream = block.streamId
            sampleFormat = block.sampleFormat
            nextPacket = (nextPacket + 1) and 0xffffffffL
            nextSample = (nextSample + block.samples.size) and 0xffffffffL
            lastTick = block.firstTickUs + block.samples.last().deltaUs
            lastArrival = hostReceivedNs
            acceptedPackets++
            acceptedSamples += block.samples.size
            return true
        } catch (e: IOException) {
            return fail("writer:${e.javaClass.simpleName}")
        }
    }

    fun abort(reason: String) { if (state != State.CLOSED) fail(reason) }

    private fun fail(reason: String): Boolean {
        if (failure == null) failure = reason
        state = State.FAILED
        return false
    }

    override fun close() {
        if (state == State.CLOSED) return
        try { packets.close() } catch (e: IOException) { fail("packet-close") }
        try { samples.close() } catch (e: IOException) { fail("sample-close") }
        state = State.CLOSED
    }
}
