package com.jiim.mahmoodms.throughput.protocol

import com.jiim.mahmoodms.throughput.v3ui.EcgDisplayFilter
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class EcgDisplayFilterTest {
    @Test fun notchesRemoveInterferenceAndPreserveOriginal() {
        for (rate in listOf(250,500)) {
            val ticks=LongArray(rate*8) { it*1_000_000L/rate }
            val clean=DoubleArray(ticks.size) { .2+.003*sin(2*PI*it/rate) }
            val raw=DoubleArray(ticks.size) { clean[it]+.002*sin(2*PI*60*it/rate)+.001*sin(2*PI*120*it/rate) }
            val saved=raw.copyOf()
            val filtered=EcgDisplayFilter.apply(raw,ticks,EcgDisplayFilter.Mode.HZ60_120)
            val rms=sqrt((rate*3 until raw.size).map { (filtered[it]-clean[it]).pow(2) }.average())
            assertTrue("rate=$rate rms=$rms",rms<.00002)
            assertArrayEquals(saved,raw,0.0)
            assertArrayEquals(raw,EcgDisplayFilter.apply(raw,ticks,EcgDisplayFilter.Mode.RAW),0.0)
        }
    }
    @Test fun dcAndGapsDoNotCreateStartupSpikes() {
        val ticks=LongArray(4000) { it*2000L + if(it>=2000) 100000 else 0 }
        val raw=DoubleArray(ticks.size) { if(it<2000) .2 else -.1 }
        assertArrayEquals(raw,EcgDisplayFilter.apply(raw,ticks,EcgDisplayFilter.Mode.HZ60_120),1e-12)
    }
    @Test fun repeatRenderingIsDeterministicAndLowRateIsSafe() {
        val raw=DoubleArray(4000) { sin(it.toDouble()) }
        val ticks=LongArray(raw.size) { it*2000L }
        assertArrayEquals(EcgDisplayFilter.apply(raw,ticks,EcgDisplayFilter.Mode.HZ60),
            EcgDisplayFilter.apply(raw,ticks,EcgDisplayFilter.Mode.HZ60),0.0)
        assertArrayEquals(raw,EcgDisplayFilter.apply(raw,LongArray(raw.size) {it*10000L},EcgDisplayFilter.Mode.HZ60_120),0.0)
    }
}
