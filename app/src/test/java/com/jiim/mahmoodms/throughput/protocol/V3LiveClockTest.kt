package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test

class V3LiveClockTest {
    @Test fun measuringReadPreparationRemovesKnownWaitingTimeFromTheBounds() {
        val early=V3LiveClock()
        val atRead=V3LiveClock()
        for (i in 0..8) {
            val d=i*2_000_000L
            val send=actual(d,0.0)-1_000_000
            val receive=actual(d,0.0)+53_000_000
            early.observe(V3ClockExchange.Reading(i+1,d,d,send,receive,
                V3ClockBounds.estimate(send,d,d,receive)!!,"boot",1))
            atRead.observe(V3ClockExchange.Reading(i+1,d,d+50_000,send,receive,
                V3ClockBounds.estimate(send,d,d+50_000,receive)!!,"boot",2))
        }
        val d=16_060_000L
        val before=early.map(d,actual(d,0.0))
        val after=atRead.map(d,actual(d,0.0))
        assertEquals(V3LiveClock.Quality.UNCERTAIN,before.quality)
        assertEquals(V3LiveClock.Quality.BOUNDED,after.quality)
        assertTrue(after.upperHostNs!!-after.lowerHostNs!! < before.upperHostNs!!-before.lowerHostNs!!)
        assertTrue(actual(d,0.0) in after.lowerHostNs!!..after.upperHostNs!!)
    }
    private fun reading(id: Int, tick: Long, ppm: Double = 0.0, boot: String = "boot",
                        outbound: Long = 1_000_000, inbound: Long = 3_000_000): V3ClockExchange.Reading {
        val host = actual(tick, ppm)
        return V3ClockExchange.Reading(id, tick, tick, host-outbound, host+inbound,
            V3ClockBounds.estimate(host-outbound,tick,tick,host+inbound)!!,boot)
    }
    private fun actual(tick: Long, ppm: Double) = 5_000_000_000L+(tick*1000*(1+ppm/1e6)).toLong()
    @Test fun tracksIndependentRatesOnOneHostAxis() {
        for (ppm in listOf(-1000.0,0.0,1500.0)) {
            val model = V3LiveClock()
            for (i in 0..8) assertTrue(model.observe(reading(i+1, i*2_000_000L, ppm)))
            val tick = 16_010_000L
            val m = model.map(tick,actual(tick,ppm)+5_000_000)
            assertEquals(V3LiveClock.Quality.BOUNDED,m.quality)
            assertTrue(kotlin.math.abs(m.hostNs!!-actual(tick,ppm)) <= m.uncertaintyNs!!)
        }
    }
    @Test fun asymmetricDelayIsReportedAsUncertaintyNotAccurateTracking() {
        val model=V3LiveClock()
        for (i in 0..8) model.observe(reading(i+1,i*2_000_000L,inbound=110_000_000))
        val tick=16_010_000L
        val result=model.map(tick,actual(tick,0.0)+120_000_000)
        assertEquals(V3LiveClock.Quality.UNCERTAIN,result.quality)
        assertTrue(result.lowerHostNs!! <= actual(tick,0.0))
        assertTrue(result.upperHostNs!! >= actual(tick,0.0))
        assertTrue(result.uncertaintyNs!! > 50_000_000)
    }
    @Test fun warmingStaleAndBootChangesAreExplicit() {
        val model = V3LiveClock()
        assertNull(model.map(1,1).hostNs)
        model.observe(reading(1,0))
        assertEquals(V3LiveClock.Quality.WARMING_UP,model.map(1000,5_010_000_000).quality)
        assertEquals(V3LiveClock.Quality.STALE,model.map(8_000_000,13_000_000_000).quality)
        assertFalse(model.observe(reading(2,10_000_000,boot="reboot")))
        assertEquals(V3LiveClock.Quality.INVALID,model.map(10_010_000,15_100_000_000).quality)
    }
    @Test fun modelUpdatesCannotMoveRecordedTimesBackward() {
        val model = V3LiveClock()
        var previous = Long.MIN_VALUE
        for (i in 0..90) {
            val tick = i*2_000_000L
            assertTrue(model.observe(reading(i+1,tick,outbound=if(i%2==0) 10_000_000 else 1_000_000)))
            for (j in 1..100) {
                val t = tick+j*10_000L
                val m=model.map(t,actual(t,0.0)+20_000_000)
                assertNotNull(m.hostNs)
                val host = m.hostNs!!
                assertTrue(host > previous); previous=host
                assertTrue(kotlin.math.abs(host-actual(t,0.0)) <= m.uncertaintyNs!!)
            }
        }
    }
    @Test fun contradictoryClocksAreNotCalledSynchronized() {
        val model=V3LiveClock(rateBoundPpm=0.0)
        model.observe(reading(1,0))
        model.observe(reading(2,10_000_000,ppm=10000.0))
        assertEquals(V3LiveClock.Quality.INVALID,model.map(10_010_000,15_200_000_000).quality)
    }
}
