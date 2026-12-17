package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class V3SessionExportTest {
    @get:Rule val temp = TemporaryFolder()
    private fun fixture(format: Int = 1): File {
        val dir = temp.newFolder()
        val packet = ByteBuffer.allocate(if (format == 1) 37 else 36).order(ByteOrder.LITTLE_ENDIAN)
            .put(3).put(1).putShort(0).putInt(7).putInt(0).putInt(0).putLong(5_000_000)
            .putShort(1).put(1).put(format.toByte()).putShort(32).putShort(0).putShort(0).put(42).put(0)
        if (format == 1) packet.put(0)
        V3RawRecorder(File(dir,"packets.tsv").bufferedWriter(), File(dir,"samples.tsv").bufferedWriter(), format = format).use {
            assertTrue(it.confirmStart()); assertTrue(it.receive(packet.array(),5_001_000_000))
        }
        File(dir,"manifest.txt").writeText("state=INCOMPLETE\nprotocol=3\nsample_format=$format\npackets=1\nsamples=1\nfailure=null\nfinal_state=COUNTS_MATCHED\n")
        File(dir,"clock.tsv").writeText("request_id\thost_send_ns\tdevice_receive_us\tdevice_prepared_us\thost_receive_ns\toffset_lower_ns\toffset_upper_ns\tboot_id\n" +
            (0..2).joinToString("") {
                val us = it * 10_000_000L; val send = us * 1000 + 1_000_000
                "${it+1}\t$send\t$us\t$us\t${send+100_000}\t1000000\t1100000\t${"01".repeat(16)}\n"
            })
        return dir
    }
    private fun output() = File(temp.root, "export-${System.nanoTime()}")
    @Test fun exportsOneHourClockHistoryBeyondOld256ExchangeLimit() {
        val dir = fixture()
        val file = File(dir, "clock.tsv")
        val header = file.readLines().first()
        file.writeText(header + "\n" + (0..360).joinToString("") {
            val us = it * 10_000_000L
            val send = us * 1000 + 1_000_000
            "${it+1}\t$send\t$us\t$us\t${send+100_000}\t1000000\t1100000\t${"01".repeat(16)}\n"
        })
        val result = V3SessionExport.export(dir, output(), 100.0, "Synthetic one-hour fixture")
        assertEquals(361, result.exchanges)
        assertTrue(result.file.readText().contains("\tCONDITIONAL\t"))
    }
    private fun reject(dir: File, target: File = output()) {
        try { V3SessionExport.export(dir,target,100.0,"Synthetic fixture only"); fail("Expected rejection") }
        catch (_: IllegalArgumentException) {}
        assertFalse(target.exists())
    }
    @Test fun exportsEcgAndPpgWithoutChangingInputs() {
        for (format in 1..2) {
            val dir = fixture(format)
            val originals = dir.listFiles()!!.associate { it.name to it.readBytes().toList() }
            val result = V3SessionExport.export(dir,output(),100.0,"Synthetic fixture only")
            assertEquals(1,result.samples); assertEquals(3,result.exchanges)
            assertTrue(result.file.readText().contains("\tCONDITIONAL\t"))
            assertFalse(File(result.file.parentFile,"clock-ranges.tsv.partial").exists())
            assertEquals(originals,dir.listFiles()!!.associate { it.name to it.readBytes().toList() })
        }
    }
    @Test fun rejectsEditedSamples() {
        val dir=fixture(); val file=File(dir,"samples.tsv")
        file.writeText(file.readText().replace("\t42\t","\t43\t")); reject(dir)
    }
    @Test fun rejectsExtraSampleRows() {
        val dir=fixture(); File(dir,"samples.tsv").appendText("extra\n"); reject(dir)
    }
    @Test fun rejectsIncompleteSession() {
        val dir=fixture(); val file=File(dir,"manifest.txt")
        file.writeText(file.readText().replace("COUNTS_MATCHED","INCOMPLETE")); reject(dir)
    }
    @Test fun rejectsCountMismatchAndDuplicateManifestKeys() {
        val dir=fixture(); val file=File(dir,"manifest.txt")
        file.writeText(file.readText().replace("samples=1","samples=2")); reject(dir)
        file.appendText("protocol=3\n"); reject(dir)
    }
    @Test fun rejectsMixedBootsAndWrongBounds() {
        val dir=fixture(); val file=File(dir,"clock.tsv"); val original=file.readText()
        file.writeText(original.replaceFirst("01".repeat(16),"02".repeat(16))); reject(dir)
        file.writeText(original.replace("\t1100000\t","\t1100001\t")); reject(dir)
    }
    @Test fun rejectsTruncatedPacketAndMissingFile() {
        val dir=fixture(); val file=File(dir,"packets.tsv")
        file.writeText(file.readText().dropLast(3)+"\n"); reject(dir)
        assertTrue(file.delete()); reject(dir)
    }
    @Test fun refusesOverwriteAndOutputInsideRawSession() {
        val dir=fixture(); val existing=temp.newFolder(); val sentinel=File(existing,"keep.txt")
        sentinel.writeText("preserve")
        try { V3SessionExport.export(dir,existing,100.0,"test"); fail() } catch (_: IllegalArgumentException) {}
        assertEquals("preserve",sentinel.readText())
        reject(dir,File(dir,"derived"))
    }
    @Test fun rejectsMissingEvidenceAndInsufficientClockCoverage() {
        val dir=fixture()
        try { V3SessionExport.export(dir,output(),100.0,""); fail() } catch (_: IllegalArgumentException) {}
        val file=File(dir,"clock.tsv"); file.writeText(file.readLines().take(3).joinToString("\n")+"\n")
        reject(dir)
    }
}
