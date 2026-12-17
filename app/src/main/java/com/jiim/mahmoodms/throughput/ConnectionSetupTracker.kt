package com.jiim.mahmoodms.throughput

object BleConnectionPolicy {
    const val CONNECT_TIMEOUT_MS = 15_000L
    const val DISCOVERY_TIMEOUT_MS = 10_000L
}

// The owner schedules tickets and serializes completion with timeout handling.
class ConnectionSetupTracker<H> {
    enum class Stage { CONNECTING, DISCOVERING }
    class Ticket<H>(val handle: H, val stage: Stage, val deadlineMs: Long)
    private val pending = HashMap<H, Ticket<H>>()

    @Synchronized fun begin(handle: H, nowMs: Long): Ticket<H> {
        val ticket = Ticket(handle, Stage.CONNECTING, nowMs + BleConnectionPolicy.CONNECT_TIMEOUT_MS)
        pending[handle] = ticket
        return ticket
    }
    @Synchronized fun connected(handle: H, nowMs: Long): Ticket<H>? {
        val previous = pending[handle] ?: return null
        if (previous.stage != Stage.CONNECTING || nowMs >= previous.deadlineMs) return null
        val ticket = Ticket(handle, Stage.DISCOVERING, nowMs + BleConnectionPolicy.DISCOVERY_TIMEOUT_MS)
        pending[handle] = ticket
        return ticket
    }
    @Synchronized fun discovered(handle: H, nowMs: Long): Boolean {
        val ticket = pending[handle] ?: return false
        if (ticket.stage != Stage.DISCOVERING || nowMs >= ticket.deadlineMs) return false
        pending.remove(handle)
        return true
    }
    @Synchronized fun expire(ticket: Ticket<H>, nowMs: Long): Boolean {
        if (pending[ticket.handle] !== ticket || nowMs < ticket.deadlineMs) return false
        pending.remove(ticket.handle)
        return true
    }
    @Synchronized fun cancel(handle: H) { pending.remove(handle) }
}
