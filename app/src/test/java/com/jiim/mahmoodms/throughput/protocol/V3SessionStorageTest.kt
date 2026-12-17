package com.jiim.mahmoodms.throughput.protocol

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V3SessionStorageTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun recordsMeasuredVddAndEndpointCountsWithoutFailingAnOtherwiseValidSession() {
        val directory = File(temporary.root, "ppg")
        val csv = temporary.newFolder("csv")
        val storage = V3SessionStorage(directory, "synthetic") {}
        val config = PpgSessionConfig(PpgAdcMetadata(12, 2, 3), "device", 3.2)
        storage.prepare()
        storage.start(1000)
        storage.startCsv(V3GroupRun(1000, 0, csv), "PPG", config)
        val values = listOf(-1, 0, 2048, 4094, 4095)
        val bytes = ByteBuffer.allocate(32 + 4 * values.size).order(ByteOrder.LITTLE_ENDIAN)
            .put(3).put(1).putShort(0).putInt(7).putInt(0).putInt(0).putLong(1000)
            .putShort(values.size.toShort()).put(1).put(2).putShort(32).putShort(0)
        values.forEachIndexed { i, value ->
            bytes.putShort((10_000 * i).toShort()).putShort(value.toShort())
        }
        val packet = bytes.array()
        val recorder = storage.recorder!!
        assertTrue(recorder.confirmStart())
        assertTrue(recorder.receive(packet, 2_000_000))
        val block = (V3PacketDecoder.decode(packet) as V3DecodeResult.Success).block
        val mapping = V3LiveClock.Mapping(null, null, V3LiveClock.Quality.WARMING_UP, 0)
        storage.csv(block, 2_000_000, List(values.size) { mapping })
        assertNull(storage.ppgEndpointSummary)
        assertTrue(storage.finish("counts-matched", true, "unavailable"))
        assertEquals(PpgAdcEndpointSummary(5, 2, 1, 4095), storage.ppgEndpointSummary)

        val manifest = V3RecordingFiles.manifest(directory)
        assertEquals("COUNTS_MATCHED", manifest["final_state"])
        assertEquals("3.2", manifest["ppg_vdd_volts"])
        assertEquals("measured_user_entered", manifest["ppg_vdd_source"])
        assertEquals("1", manifest["ppg_adc_at_or_above_max"])

        val output = csv.listFiles()!!.toList()
        val voltages = output.single { it.extension == "csv" }.readLines().map { it.split(',')[2].toDouble() }
        assertEquals(0.8, voltages[2], 1e-12)
        assertEquals(config.voltage(4095)!!, voltages.last(), 1e-12)
        val info = output.single { it.name.endsWith(".info.txt") }.readText()
        assertTrue(info.contains("ppg_vdd_source=measured_user_entered"))
        assertTrue(info.contains("voltage_calibration=measured_vdd_only"))
        val status = output.single { it.name.endsWith(".status.txt") }.readText()
        assertTrue(status.contains("counts_verified=true"))
        assertTrue(status.contains("ppg_adc_at_or_below_zero=2"))
        assertTrue(status.contains("ppg_adc_at_or_above_max=1"))
    }
    @Test fun closesRawAndDerivedFilesBeforePublishingCompletion() {
        val directory=File(temporary.root,"session")
        val storage=V3SessionStorage(directory,"synthetic") {}
        storage.prepare(); storage.start(1000)
        val record=storage.recorder!!; assertTrue(record.confirmStart())
        val packet=ByteBuffer.allocate(37).order(ByteOrder.LITTLE_ENDIAN)
            .put(3).put(1).putShort(0).putInt(7).putInt(0).putInt(0).putLong(1000)
            .putShort(1).put(1).put(1).putShort(32).putShort(0).putShort(0).put(42).put(0).put(0).array()
        assertTrue(record.receive(packet,2_000_000))
        storage.timing("0\t1000\t\t\tWARMING_UP\t0\t2000000\t0\t\t\n")
        assertTrue(storage.finish("counts-matched",true,"unavailable"))
        assertEquals("COUNTS_MATCHED",V3RecordingFiles.manifest(directory)["final_state"])
        assertEquals(2,File(directory,"samples.tsv").readLines().size)
        assertEquals(2,File(directory,"live_timing.tsv").readLines().size)
    }
    @Test fun measuredClockRevisionSurvivesRecordingAndReading() {
        val directory=File(temporary.root,"clock")
        val storage=V3SessionStorage(directory,"synthetic") {}
        storage.prepare(); storage.start(1)
        for (i in 0..3) {
            val tick=i*4_000_000L
            val send=5_000_000_000L+tick*1000
            val receive=send+54_000_000
            storage.clock(V3ClockExchange.Reading(i+1,tick+1000,tick+51000,send,receive,
                V3ClockBounds.estimate(send,tick+1000,tick+51000,receive)!!,"01000000000000000200000000000000",2))
        }
        storage.finish("test",false,"unavailable")
        val readings=V3ClockFileReader.read(directory,3000.0)
        assertEquals(4,readings.size)
        assertTrue(readings.all { it.timestampRevision == 2 })
        assertEquals("CAUSAL_INTERVAL_V2",V3RecordingFiles.manifest(directory)["clock_mapping"])
    }
    @Test fun failedSessionNeverBecomesComplete() {
        val directory=File(temporary.root,"failed")
        val storage=V3SessionStorage(directory,"synthetic") {}
        storage.prepare()
        assertFalse(storage.finish("group-cancelled",false,"unavailable"))
        assertEquals("INCOMPLETE",V3RecordingFiles.manifest(directory)["final_state"])
    }
    @Test fun failedStartPreservesUnconfirmedPacketsAndFirstFault() {
        val directory=File(temporary.root,"early")
        val storage=V3SessionStorage(directory,"synthetic") {}
        storage.prepare()
        storage.unconfirmed(byteArrayOf(3,1,2),12345)
        storage.diagnostics(byteArrayOf(3,4,1,9,2,3,250.toByte(),0))
        assertFalse(storage.finish("device-fault:4",false,"030401090203fa00"))
        val manifest=V3RecordingFiles.manifest(directory)
        assertEquals("1",manifest["unconfirmed_packets"])
        assertEquals("0",manifest["samples"])
        assertEquals("9",manifest["device_fault"])
        assertEquals("3",manifest["transport_fault"])
        assertEquals("INCOMPLETE",manifest["final_state"])
        assertTrue(manifest["created_epoch_ms"]!!.toLong() > 0)
        assertEquals(listOf("host_received_ns\tpacket_hex","12345\t030102"),
            File(directory,"unconfirmed_packets.tsv").readLines())
    }
}
