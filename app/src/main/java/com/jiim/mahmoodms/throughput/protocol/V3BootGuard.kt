package com.jiim.mahmoodms.throughput.protocol

class V3BootGuard {
    var bootId: String? = null
        private set
    var failed = false
        private set
    fun accept(id: String?): Boolean {
        if (failed) return false
        if (id == null || !id.matches(Regex("[0-9a-f]{32}")) || id.all { it == '0' } ||
            (bootId != null && bootId != id)) {
            failed = true; return false
        }
        bootId = id
        return true
    }
}
