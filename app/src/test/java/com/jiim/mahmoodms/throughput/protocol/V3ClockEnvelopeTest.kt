package com.jiim.mahmoodms.throughput.protocol
import org.junit.Assert.*
import org.junit.Test

class V3ClockEnvelopeTest {
    @Test fun containsManyKnownRatesAcrossTheCoveredInterval() {
        for (ppm in -100..100 step 10) {
            val model = V3ClockEnvelope(100.0)
            for (i in 0..5) assertTrue(model.add(point(i+1,i*10_000_000L,ppm.toDouble())))
            for (i in 0..50) {
                val tick=i*1_000_000L
                val interval=model.map(tick)!!
                val actual=tick*1000.0*(1.0+ppm/1_000_000.0)+1_000_000-interval.hostOriginNs
                assertTrue(actual >= interval.lowerRelativeNs && actual <= interval.upperRelativeNs)
            }
        }
    }
    private fun point(id: Int, us: Long, ppm: Double = 0.0): V3ClockExchange.Reading {
        val host=(us * 1000.0 * (1.0+ppm/1_000_000)).toLong()+1_000_000
        return V3ClockExchange.Reading(id,us,us,host-100_000,host+300_000,
            V3ClockBounds.estimate(host-100_000,us,us,host+300_000)!!)
    }
    @Test fun containsSyntheticDriftingClockWithoutAssumingSymmetry() {
        val m=V3ClockEnvelope(100.0)
        for (i in 0..2) assertTrue(m.add(point(i+1,i*10_000_000L,50.0)))
        val interval=m.map(15_000_000)!!
        val actual=15_000_000*1000.0*1.00005+1_000_000-interval.hostOriginNs
        assertTrue(actual >= interval.lowerRelativeNs && actual <= interval.upperRelativeNs)
    }
    @Test fun refusesSparseAndExtrapolatedTimes() {
        val m=V3ClockEnvelope(100.0); m.add(point(1,0)); m.add(point(2,10_000_000))
        assertNull(m.map(5_000_000)); m.add(point(3,20_000_000))
        assertNull(m.map(-1)); assertNull(m.map(20_000_001))
    }
    @Test fun contradictingRateDoesNotProducePointEstimate() {
        val m=V3ClockEnvelope(0.0)
        for(i in 0..2) m.add(point(i+1,i*10_000_000L,1000.0))
        assertNull(m.map(10_000_000))
    }
    @Test fun rejectsRestartAndDuplicateIds() {
        val m=V3ClockEnvelope(100.0); assertTrue(m.add(point(1,10_000_000)))
        assertFalse(m.add(point(2,0))); assertTrue(m.invalid)
        val n=V3ClockEnvelope(100.0); n.add(point(1,0)); assertFalse(n.add(point(1,10_000_000)))
    }
}
