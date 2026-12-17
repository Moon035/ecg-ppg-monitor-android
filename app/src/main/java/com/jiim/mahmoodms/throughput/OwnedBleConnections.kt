package com.jiim.mahmoodms.throughput

// Only this session's handles and callbacks define connection state.
class OwnedBleConnections<T> {
    enum class State { CONNECTING, CONNECTED, DISCONNECTING, DISCONNECTED }
    private data class Entry(val address: String, var state: State)
    private val entries = HashMap<T, Entry>()
    @Synchronized fun register(handle: T, address: String) {
        entries[handle] = Entry(address, State.CONNECTING)
    }
    @Synchronized fun update(handle: T, state: State) { entries[handle]?.state = state }
    @Synchronized fun remove(handle: T) { entries.remove(handle) }
    @Synchronized fun contains(handle: T) = entries.containsKey(handle)
    @Synchronized fun handles() = entries.keys.toList()
    @Synchronized fun active() = entries.values.any { it.state != State.DISCONNECTED }
    fun releaseAll(release: (T) -> Unit): Boolean {
        var success = true
        handles().forEach { handle ->
            try { release(handle) } catch (_: Exception) { success = false }
            finally { remove(handle) }
        }
        return success && handles().isEmpty()
    }
    @Synchronized fun connected(handle: T?) = entries[handle]?.state == State.CONNECTED
    @Synchronized fun pending(handle: T?) = entries[handle]?.state in setOf(State.CONNECTING, State.DISCONNECTING)
    @Synchronized fun count() = entries.values.count { it.state == State.CONNECTED }
    @Synchronized fun allConnected(expected: List<String>): Boolean {
        if (expected.isEmpty() || expected.distinct().size != expected.size) return false
        val connected = entries.values.filter { it.state == State.CONNECTED }.map { it.address }.toSet()
        return expected.all { it in connected }
    }
}
