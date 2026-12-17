package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.Writer
import java.nio.file.Files

class V3CsvFilesTest {
    @Test fun automaticFolderUsesTheEstablishedProjectName() {
        assertEquals("BioIES_Timing_Test", V3CsvFiles.DIRECTORY_NAME)
    }
    private fun mapping(host: Long?) = V3LiveClock.Mapping(host, 1000000,
        V3LiveClock.Quality.UNCERTAIN, 3)
    private fun block(format: Int, value: Int) = V3SampleBlock(0,1,0,0,1000,1,format,
        listOf(DeviceSample(0,value), DeviceSample(4000,value)))

    @Test fun bothSensorsUseOneEpochWithoutResettingTheirOwnStart() {
        val root = Files.createTempDirectory("csv-group").toFile()
        val epoch = 1790000000000L
        val folder = V3CsvFiles.createFolder(root, epoch)
        val writers = ArrayList<Writer>()
        fun output(file: File): Writer = file.bufferedWriter().also { writers.add(it) }
        val ecg = V3CsvFiles(folder, 1000000000L, epoch, "AA:01", "m17_ecg", ::output)
        val ppg = V3CsvFiles(folder, 1000000000L, epoch, "AA:02", "m17_ppg", ::output).apply {
            ppgConfig = PpgSessionConfig(PpgAdcMetadata(14,1,1), "manual")
        }
        ecg.append(block(1,8388607), 1100000000L, listOf(mapping(1020000000L),mapping(1024000000L)))
        ppg.append(block(2,8192), 1110000000L, listOf(mapping(1070000000L),mapping(1074000000L)))
        writers.forEach { it.close() }
        ecg.finish("counts-matched", true); ppg.finish("counts-matched", true)
        val files = folder.listFiles()!!.filter { it.extension == "csv" }
        assertEquals(2, files.size)
        val e = files.first { it.name.startsWith("ExG_") }.readLines()[0].split(',').map { it.toDouble() }
        val p = files.first { it.name.startsWith("PPG_") }.readLines()[0].split(',').map { it.toDouble() }
        assertEquals(3,e.size)
        assertEquals(.05, p[1]-e[1], .000001)
        assertEquals(epoch/1000.0+.1, e[0], .000001)
        assertEquals(2.42,e[2],.000001)
        assertEquals(1.8,p[2],.000001)
        assertEquals(2,folder.listFiles()!!.count { it.name.endsWith(".status.txt") })
        root.deleteRecursively()
    }

    @Test fun sameSecondRunsNeverOverwritePreviousFolder() {
        val root = Files.createTempDirectory("csv-unique").toFile()
        val one = V3CsvFiles.createFolder(root,1234)
        File(one,"keep.csv").writeText("preserve")
        val two = V3CsvFiles.createFolder(root,1234)
        assertNotEquals(one,two)
        assertEquals("preserve",File(one,"keep.csv").readText())
        root.deleteRecursively()
    }

    @Test fun newProfileAndUnknownProfileAreNotConfused() {
        val root = Files.createTempDirectory("csv-adc-profile").toFile()
        val writers = ArrayList<Writer>()
        fun writer(file: File) = file.bufferedWriter().also { writers.add(it) }
        val newPpg = V3CsvFiles(root,0,0,"AA:01","PPG12",::writer).apply {
            ppgConfig = PpgSessionConfig(PpgAdcMetadata(12,2,2), "device")
        }
        val unknown = V3CsvFiles(root,0,0,"AA:02","PPG_unknown",::writer)
        newPpg.append(block(2,2048),100,listOf(mapping(1),mapping(2)))
        unknown.append(block(2,2048),100,listOf(mapping(1),mapping(2)))
        writers.forEach { it.close() }
        val files = root.listFiles()!!.toList()
        assertEquals(1.65, files.first { it.name.startsWith("PPG_PPG12") && it.extension == "csv" }.readLines().first().split(',')[2].toDouble(), 1e-12)
        assertEquals("NaN", files.first { it.name.startsWith("PPG_PPG_unknown") && it.extension == "csv" }.readLines().first().split(',')[2])
        assertTrue(files.first { it.name.startsWith("PPG_PPG12") && it.name.endsWith(".info.txt") }.readText().contains("nominal_VDD_3.3V"))
        root.deleteRecursively()
    }

    @Test fun halfGainIsConvertedAndRecordedCorrectly() {
        val root = Files.createTempDirectory("csv-half-gain").toFile()
        val writers = ArrayList<Writer>()
        val csv = V3CsvFiles(root,0,0,"AA:03","PPG") { it.bufferedWriter().also { w -> writers.add(w) } }
        csv.ppgConfig = PpgSessionConfig(PpgAdcMetadata(12,2,3), "device")
        csv.append(block(2,2048),100,listOf(mapping(1),mapping(2)))
        writers.forEach { it.close() }
        val files = root.listFiles()!!.toList()
        assertEquals(0.825, files.first { it.extension == "csv" }.readLines().first().split(',')[2].toDouble(), 1e-12)
        assertTrue(files.first { it.name.endsWith(".info.txt") }.readText().contains("gain1over2_12bit_nominal_VDD_3.3V"))
        root.deleteRecursively()
    }

    @Test fun missingTimeIsNotInventedAndIncompleteStatusIsVisible() {
        val root = Files.createTempDirectory("csv-missing").toFile()
        val writers = ArrayList<Writer>()
        val csv = V3CsvFiles(root,0,0,"AA","ECG") { it.bufferedWriter().also { w -> writers.add(w) } }
        csv.append(block(1,-42),100,listOf(mapping(null),mapping(null)))
        writers.forEach { it.close() }
        csv.finish("disconnected",false)
        assertTrue(root.listFiles()!!.first { it.extension=="csv" }.readLines().all { it.split(',')[1]=="NaN" })
        assertTrue(root.listFiles()!!.first { it.name.endsWith(".status.txt") }.readText().contains("counts_verified=false"))
        root.deleteRecursively()
    }

    @Test fun oneThroughSixSensorsCanShareOneFolder() {
        val root = Files.createTempDirectory("csv-six").toFile()
        val writers = ArrayList<Writer>()
        for (i in 1..6) {
            val csv = V3CsvFiles(root,0,0,"AA:0$i","PPG") { it.bufferedWriter().also { w -> writers.add(w) } }
            csv.append(block(2,i),100,listOf(mapping(1),mapping(2)))
        }
        writers.forEach { it.close() }
        assertEquals(6,root.listFiles()!!.count { it.extension=="csv" })
        root.deleteRecursively()
    }
}
