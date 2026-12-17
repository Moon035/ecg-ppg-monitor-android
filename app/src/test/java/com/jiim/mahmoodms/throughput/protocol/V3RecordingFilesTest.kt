package com.jiim.mahmoodms.throughput.protocol

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipInputStream

class V3RecordingFilesTest {
    @get:Rule val temp=TemporaryFolder()
    private fun session(state: String? = "COUNTS_MATCHED"): File {
        val dir=temp.newFolder("group-${System.nanoTime()}","v3-test")
        File(dir,"manifest.txt").writeText("protocol=3\ndevice=test\n"+(state?.let { "final_state=$it\n" } ?: ""))
        File(dir,"samples.tsv").writeText("synthetic raw file\n")
        return dir
    }
    @Test fun listsClosedSessionsButNotOpenOnes() {
        session(); session("INCOMPLETE"); session(null)
        assertEquals(setOf("COUNTS_MATCHED","INCOMPLETE"),V3RecordingFiles.list(temp.root).map { it.state }.toSet())
    }
    @Test fun rawZipPreservesBytesAndExcludesUnexpectedFiles() {
        val dir=session("INCOMPLETE"); File(dir,"secret.txt").writeText("exclude")
        val output=ByteArrayOutputStream(); V3RecordingFiles.archive(dir,output)
        val entries=linkedMapOf<String,String>()
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            var entry=zip.nextEntry
            while(entry != null) { entries[entry.name]=zip.readBytes().toString(Charsets.UTF_8); entry=zip.nextEntry }
        }
        assertEquals(setOf("manifest.txt","samples.tsv"),entries.keys)
        assertEquals(File(dir,"samples.tsv").readText(),entries["samples.tsv"])
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsOpenArchive() {
        V3RecordingFiles.archive(session(null),ByteArrayOutputStream())
    }
    @Test fun failedStartIsNamedFromDeviceDiagnosticsAndExportsEarlyData() {
        val dir=session("INCOMPLETE")
        File(dir,"manifest.txt").appendText("sample_format=null\ndevice_sensor=1\n")
        File(dir,"unconfirmed_packets.tsv").writeText("12345\t030102\n")
        assertEquals("1",V3RecordingFiles.list(temp.root).single().format)
        val output=ByteArrayOutputStream(); V3RecordingFiles.archive(dir,output)
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            var entry=zip.nextEntry
            var found=false
            while(entry!=null) {
                if(entry.name=="unconfirmed_packets.tsv") {
                    assertEquals("12345\t030102\n",zip.readBytes().toString(Charsets.UTF_8)); found=true
                }
                entry=zip.nextEntry
            }
            assertTrue(found)
        }
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsDuplicateMetadata() {
        val dir=session(); File(dir,"manifest.txt").appendText("protocol=3\n"); V3RecordingFiles.manifest(dir)
    }
    @Test(expected=IOException::class) fun archiveWriteFailurePropagates() {
        V3RecordingFiles.archive(session(),object:OutputStream() {
            override fun write(value: Int) { throw IOException("full") }
        })
    }
}
