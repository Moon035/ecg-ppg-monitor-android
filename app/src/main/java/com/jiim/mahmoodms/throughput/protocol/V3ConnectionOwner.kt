package com.jiim.mahmoodms.throughput.protocol

// Independent of the recorder worker: disposal remains valid after it exits.
class V3ConnectionOwner(private val disconnect: () -> Unit, private val close: () -> Unit) {
    private var released = false
    @Synchronized fun release() {
        if (released) return
        released = true
        try { disconnect() } finally { close() }
    }
}
