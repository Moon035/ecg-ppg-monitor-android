package com.jiim.mahmoodms.throughput.protocol

// Bounds queued plus pre-confirmation packets across callback and worker threads.
class V3IngressGate(private val capacity: Int = 256) {
    enum class Result { ACCEPT, OVERFLOW, CLOSED }
    private var pending = 0
    private var closed = false
    init { require(capacity > 0) }
    @Synchronized fun reserve(size: Int): Result {
        if (closed) return Result.CLOSED
        if (size !in 1..V3PacketDecoder.MAX_PACKET_BYTES || pending >= capacity) {
            closed = true
            return Result.OVERFLOW
        }
        pending++
        return Result.ACCEPT
    }
    @Synchronized fun release() {
        if (closed) return
        check(pending > 0)
        pending--
    }
    @Synchronized fun close() { closed = true }
}
