package com.jiim.mahmoodms.actblelibrary

import java.util.concurrent.ConcurrentHashMap

// The caller serializes connection attempts; callbacks may forget old handles concurrently.
class GattClientRegistry<T : Any> {
    private val clients = ConcurrentHashMap<String, T>()
    fun connect(address: String, open: () -> T?, release: (T) -> Unit): T? {
        clients.remove(address)?.let(release)
        val client = open() ?: return null
        clients[address] = client
        return client
    }
    fun forget(address: String, client: T) { clients.remove(address, client) }
    fun current(address: String): T? = clients[address]
    fun count() = clients.size
}
