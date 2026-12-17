package com.jiim.mahmoodms.throughput.protocol

import com.jiim.mahmoodms.throughput.v3ui.V3Display
import org.junit.Assert.*
import org.junit.Test

class V3DisplayTest {
    @Test fun tinyEcgChangesAreNotFlattenedByFixedPadding() {
        val low = V3Display.volts(650,1)
        val high = V3Display.volts(654,1)
        val padding = V3Display.axisPadding(low,high,1)
        assertTrue(padding < high-low)
        assertNotEquals(V3Display.axisLabel(low,high-low+2*padding),
            V3Display.axisLabel(high,high-low+2*padding))
        assertTrue(V3Display.axisPadding(low,low,1) > 0)
    }
    @Test fun displayUsesFirmwareVoltageScale() {
        assertEquals(2.42,V3Display.volts(8388607,1),1e-9)
        assertEquals(-2.42,V3Display.volts(-8388607,1),1e-9)
        assertEquals(1.8,V3Display.volts(8192,2),1e-9)
        assertEquals(0.0,V3Display.volts(0,2),0.0)
    }
    @Test fun errorsAndStatesAreReadable() {
        assertEquals("Ready",V3Display.state("READY"))
        assertTrue(V3Display.error("v3 FAILED: command:133 — /private/path").contains("Bluetooth"))
        assertFalse(V3Display.error("v3 FAILED: command:133 — /private/path").contains("/private"))
        assertTrue(V3Display.error("group-cancelled").contains("another sensor"))
        assertEquals("Sensor 1 — ECG: sample staging buffer filled",
            V3Display.errorSummary("Sensor 1: v3 FAILED: device-fault:5 | ECG: sample staging buffer filled — /private/path"))
        assertEquals("Recording",V3Display.state("HEALTH"))
    }
}
