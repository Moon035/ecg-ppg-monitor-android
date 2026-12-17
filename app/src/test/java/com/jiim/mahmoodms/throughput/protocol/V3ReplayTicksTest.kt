package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test

class V3ReplayTicksTest {
    @Test fun oneHourAt500HzFits() {
        val ticks = V3ReplayTicks(1_800_000)
        repeat(1_800_000) { ticks.append(it * 2000L) }
        assertEquals(1_800_000, ticks.size)
        assertEquals(3_599_998_000L, ticks.last())
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedManifest() { V3ReplayTicks(V3RecordingPolicy.MAX_SAMPLES + 1) }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsCountOverflow() { V3ReplayTicks(1).apply { append(0); append(1) } }
    @Test(expected = IndexOutOfBoundsException::class)
    fun rejectsUnwrittenIndex() { V3ReplayTicks(1)[0] }
}
