package com.jiim.mahmoodms.throughput.protocol

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Keep original records separate from conditional analysis outputs.
object V3RecordingFiles {
    val names = listOf("manifest.txt","packets.tsv","samples.tsv","clock.tsv","live_timing.tsv","unconfirmed_packets.tsv")
    fun input(directory: File, name: String, limit: Long = 256L * 1024 * 1024): File {
        require(name in names)
        val file = File(directory,name)
        require(file.canonicalFile.parentFile == directory.canonicalFile && file.isFile && file.length() <= limit) {
            "Missing, oversized or redirected input: $name"
        }
        return file
    }
    data class Session(val directory: File, val device: String, val state: String, val format: String?) {
        override fun toString(): String {
            val time=SimpleDateFormat("MM-dd HH:mm:ss",Locale.US).format(Date(directory.lastModified()))
            val sensor=when(format) { "1" -> "ECG"; "2" -> "PPG"; else -> "Sensor" }
            val result=if(state=="COUNTS_MATCHED") "Counts matched" else "Incomplete"
            return "$time | $sensor $device\n$result | ${directory.name.takeLast(8)}"
        }
    }
    fun manifest(directory: File): Map<String,String> {
        val file = input(directory,"manifest.txt",16_384)
        val result = linkedMapOf<String,String>()
        file.forEachLine { line ->
            val pair = line.split('=',limit=2)
            require(pair.size == 2 && pair[0].isNotEmpty() && !result.containsKey(pair[0])) { "Invalid manifest" }
            result[pair[0]] = pair[1]
        }
        require(result["protocol"] == "3") { "Not a v3 recording" }
        return result
    }
    fun list(root: File): List<Session> {
        val groups = root.listFiles()?.filter { it.isDirectory && it.name.startsWith("group-") } ?: return emptyList()
        return groups.sortedByDescending { it.lastModified() }.take(200).flatMap { group ->
            group.listFiles()?.filter { it.isDirectory && it.name.startsWith("v3-") }?.mapNotNull { directory ->
                runCatching {
                    val meta = manifest(directory)
                    val state = requireNotNull(meta["final_state"])
                    require(state in listOf("COUNTS_MATCHED","INCOMPLETE"))
                    Session(directory,meta["device"] ?: "Unknown device",state,
                        meta["sample_format"]?.takeIf { it in listOf("1","2") } ?: meta["device_sensor"])
                }.getOrNull()
            } ?: emptyList()
        }.sortedByDescending { it.directory.lastModified() }
    }

    // Raw archives preserve incomplete sessions for diagnosis, without claiming validity.
    fun archive(directory: File, destination: OutputStream) {
        require(manifest(directory)["final_state"] in listOf("COUNTS_MATCHED","INCOMPLETE")) { "Recording is still open" }
        val files = names.map { File(directory,it) }.filter { it.exists() }
        files.forEach {
            require(it.isFile && it.canonicalFile.parentFile == directory.canonicalFile && it.length() <= 256L*1024*1024) { "Invalid archive input" }
        }
        ZipOutputStream(destination).use { zip ->
            files.forEach { file ->
                zip.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
