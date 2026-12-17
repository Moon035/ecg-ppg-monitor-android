package com.jiim.mahmoodms.throughput.protocol
import org.junit.Assert.*
import org.junit.Test

class V3ClockScheduleTest {
    @Test fun waitsTwoSecondsAndOnlyRunsWhenIdle() {
        val s=V3ClockSchedule(); assertFalse(s.due(V3Phase.RUN,10000))
        s.enteredRun(100); assertFalse(s.due(V3Phase.RUN,2099)); assertTrue(s.due(V3Phase.RUN,2100))
        for (phase in listOf(V3Phase.CLOCK_READ,V3Phase.CLOCK_WRITE,V3Phase.STOP,V3Phase.DRAIN,V3Phase.AUDIT,V3Phase.FAILED)) assertFalse(s.due(phase,20000))
    }
    @Test fun resumesWithFreshInterval() {
        val s=V3ClockSchedule(); s.enteredRun(100); s.enteredRun(20000)
        assertFalse(s.due(V3Phase.RUN,20001)); assertFalse(s.due(V3Phase.RUN,99)); assertTrue(s.due(V3Phase.RUN,30000))
    }
    @Test fun stopIsRememberedExactlyOnce() {
        val s=V3ClockSchedule(); assertFalse(s.consumeStop()); s.deferStop(); s.deferStop()
        assertTrue(s.consumeStop()); assertFalse(s.consumeStop())
    }
}
