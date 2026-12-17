package com.jiim.mahmoodms.actblelibrary

import org.junit.Assert.*
import org.junit.Test

class GattClientRegistryTest {
    @Test fun replacementAlwaysOpensNewClientAndLateClosePreservesIt() {
        val registry = GattClientRegistry<Any>()
        val old = Any(); val replacement = Any()
        val events = mutableListOf<String>()
        registry.connect("sensor", { old }, {})
        assertSame(replacement, registry.connect("sensor", {
            events.add("open"); replacement
        }, { assertSame(old, it); events.add("release") }))
        assertEquals(listOf("release", "open"), events)
        registry.forget("sensor", old)
        assertSame(replacement, registry.current("sensor"))
        registry.forget("sensor", replacement)
        registry.forget("sensor", replacement)
        assertEquals(0, registry.count())
    }
    @Test fun failedOpenLeavesNoStaleHandleAndCanRetry() {
        val registry = GattClientRegistry<Any>()
        val old = Any(); val replacement = Any()
        registry.connect("sensor", { old }, {})
        assertNull(registry.connect("sensor", { null }, {}))
        assertNull(registry.current("sensor"))
        assertSame(replacement, registry.connect("sensor", { replacement }, {}))
    }
    @Test fun handlesAreIndependentForOneThroughSixSensors() {
        for (count in 1..6) {
            val registry = GattClientRegistry<Any>()
            val handles = (1..count).associate { "$it" to Any() }
            handles.forEach { (address, handle) -> registry.connect(address, { handle }, {}) }
            assertEquals(count, registry.count())
            handles.forEach { (address, handle) -> registry.forget(address, handle) }
            assertEquals(0, registry.count())
        }
    }
}
