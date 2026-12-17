package com.jiim.mahmoodms.throughput.protocol

import java.io.File

// Closed v3 recordings only. Replay the packet journal before exporting derived time.
object V3SessionExport {
    data class Result(val file: File, val samples: Int, val exchanges: Int)

    fun export(session: File, destination: File, ppm: Double, evidence: String): Result {
        require(evidence.isNotBlank()) { "Clock-rate bound evidence is required" }
        V3ClockEnvelope(ppm)
        val source = session.canonicalFile
        val target = destination.canonicalFile
        require(source.isDirectory) { "Session directory is missing" }
        require(!target.exists() && target.parentFile?.isDirectory == true &&
            !target.path.startsWith(source.path + File.separator)) { "Use a new output directory outside the session" }
        val manifest = V3RecordingFiles.manifest(source)
        require(manifest["final_state"] == "COUNTS_MATCHED" && manifest["failure"] == "null") {
            "Only completed v3 sessions can be exported"
        }
        val format = manifest["sample_format"]?.toIntOrNull()
        require(format in 1..2) { "Invalid sample format" }
        val readings = V3ClockFileReader.read(source,ppm)
        val ticks = V3PacketReplay.read(source,manifest,format!!)
        // Create only after validation. Never overwrite an existing directory.
        check(target.mkdir()) { "Cannot create new output directory" }
        val partial = File(target, "clock-ranges.tsv.partial")
        val output = File(target, "clock-ranges.tsv")
        try {
            partial.bufferedWriter().use {
                it.write("# source_session=${source.name.replace('\n', '_').replace('\r', '_')}\n")
                it.write("# packet_replay=matched; samples=${ticks.size}; exchanges=${readings.size}\n")
                V3ClockRangeExport.write(readings, ticks.asSequence(), it, ppm, evidence)
            }
            check(partial.renameTo(output)) { "Cannot finalize export" }
        } catch (failure: Exception) {
            partial.delete()
            target.delete()
            throw failure
        }
        return Result(output, ticks.size, readings.size)
    }
}

object V3SessionExportCli {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size == 4) { "Usage: session-directory new-output-directory rate-bound-ppm evidence" }
        val result = V3SessionExport.export(File(args[0]), File(args[1]), args[2].toDouble(), args[3])
        println("Exported ${result.samples} samples / ${result.exchanges} exchanges: ${result.file}")
        println("Conditional time bounds only; not a synchronization pass result.")
    }
}
