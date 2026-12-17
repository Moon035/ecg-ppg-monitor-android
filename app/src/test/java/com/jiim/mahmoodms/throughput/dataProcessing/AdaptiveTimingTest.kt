package com.jiim.mahmoodms.throughput.dataProcessing

import com.jiim.mahmoodms.throughput.RttTracker
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File

class AdaptiveTimingTest {
    @Test fun rateTrackingConvergesWithoutMovingBackwards() {
        for ((rate, samples) in listOf(250 to 10, 100 to 4)) {
            val timeline = SampleTimeline().apply { reset(rate) }
            val scale = if (rate == 250) 1.00112 else 1.00093
            var last = Double.NEGATIVE_INFINITY
            var packet: SampleTimeline.PacketTime? = null
            for (i in 0 until 7500) {
                val jitter = ((i % 7) - 3) * .001
                packet = timeline.accept(i % 256, samples, 1000.0 + i * .04 * scale + jitter, 50.0)
                assertTrue(packet.firstTime > last)
                last = packet.firstTime + (samples - 1) * packet.intervalSeconds
            }
            assertEquals(rate / scale, packet!!.estimatedHz, .003)
            assertEquals("tracking_arrival_rate", packet.rateStatus)
            val anchor = 1000.0 - .003 - .025 - (samples - 1).toDouble() / rate
            assertEquals(anchor + 7499 * .04 * scale, packet.firstTime, .003)
        }
    }

    @Test fun wrongNominalRateIsNotSilentlyCorrected() {
        val timeline = SampleTimeline().apply { reset(250) }
        var packet: SampleTimeline.PacketTime? = null
        for (i in 0 until 2000) packet = timeline.accept(i % 256, 10, i * .020, 0.0)
        assertEquals("held_unstable_arrivals", packet!!.rateStatus)
        assertEquals(250.0, packet.estimatedHz, 0.0)
        timeline.reset(250)
        assertEquals("warming_up", timeline.accept(0,10,100.0,0.0).rateStatus)
    }

    @Test fun rttRejectsOverlapUnmatchedAckAndLateRetry() {
        val rtt = RttTracker()
        assertNull(rtt.acknowledge(0.0))
        assertTrue(rtt.begin(1.0))
        assertFalse(rtt.begin(1.1))
        assertEquals(200.0, rtt.acknowledge(1.2)!!, 1e-8)
        assertNull(rtt.acknowledge(1.3))
        assertTrue(rtt.begin(2.0))
        assertTrue(rtt.expire(4.1))
        assertFalse(rtt.begin(5.0))
        assertNull(rtt.acknowledge(5.1))
        rtt.reset()
        assertTrue(rtt.begin(6.0))
        assertNotNull(rtt.acknowledge(6.05))
    }

    @Test fun replayRecordedPacketsCausally() {
        val root = System.getenv("BIO_TIMING_DATA")
        assumeTrue("Set BIO_TIMING_DATA to replay local lab recordings", root != null)
        val output = File("gradleBuild/reports/timing-replay").apply { mkdirs() }
        for (folder in listOf("092526_Synchronization_test", "092526_Synchronization_test_2Hz", "092526_Synchronization_Test_OnOff")) {
            val files = File(root, folder).listFiles()!!.filter { it.name.endsWith(".timing.tsv") }
            assertEquals(2, files.size)
            for (file in files) {
                val timeline = SampleTimeline()
                val rows = file.readLines().drop(1).filter { !it.startsWith("#") && it.isNotBlank() }
                val hz = rows.first().split('\t')[5].toDouble().toInt()
                timeline.reset(hz)
                var last = Double.NEGATIVE_INFINITY
                File(output, file.name).bufferedWriter().use { writer ->
                    writer.write("first_sample_index\tfirst_estimated_s\tsample_interval_s\testimated_hz\trate_status\n")
                    for (row in rows) {
                        val v = row.split('\t')
                        val samples = v[4].toInt()
                        val p = timeline.accept(v[2].toInt(), samples, v[6].toDouble(), v[9].toDouble())
                        assertTrue(p.firstTime.isFinite())
                        assertTrue(p.firstTime > last)
                        assertEquals(v[3].toLong(), p.firstIndex)
                        last = p.firstTime + (samples - 1) * p.intervalSeconds
                        writer.write("${p.firstIndex}\t${p.firstTime}\t${p.intervalSeconds}\t${p.estimatedHz}\t${p.rateStatus}\n")
                    }
                }
            }
        }
    }
}
