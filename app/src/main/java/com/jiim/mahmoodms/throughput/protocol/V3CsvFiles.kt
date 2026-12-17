package com.jiim.mahmoodms.throughput.protocol

import java.io.File
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Legacy three-column files, with one wall-clock anchor for the whole group.
class V3CsvFiles(private val folder: File, private val originNs: Long,
                 private val epochMs: Long, private val device: String,
                 private val deviceName: String, private val open: (File) -> Writer) {
    var ppgConfig = PpgSessionConfig()
    private var csv: Writer? = null
    private var timing: Writer? = null
    private var format = 0
    private var stem = ""
    private fun epochSeconds(hostNs: Long): Double = epochMs / 1000.0 + (hostNs - originNs) / 1e9

    fun append(block: V3SampleBlock, receivedNs: Long, mappings: List<V3LiveClock.Mapping>) {
        require(mappings.size == block.samples.size)
        if (csv == null) {
            require(block.sampleFormat in 1..2)
            format = block.sampleFormat
            val kind = if (format == 1) "ExG" else "PPG"
            stem = "${kind}_${safe(deviceName)}_${safe(device.replace(":", ""))}_${stamp(epochMs)}"
            val file = File(folder, "$stem.csv")
            check(file.createNewFile()) { "CSV already exists: ${file.name}" }
            csv = open(file)
            val timeFile = File(folder, "$stem.timing.tsv")
            check(timeFile.createNewFile()) { "Timing file already exists" }
            timing = open(timeFile).apply {
                write("sample_index\tdevice_tick_us\tarrival_epoch_s\tsample_epoch_s\tconditional_uncertainty_ms\tquality\tmodel_revision\n")
            }
            val notes = File(folder, "$stem.info.txt")
            check(notes.createNewFile())
            open(notes).write("columns=arrival_epoch_s,sample_epoch_s,voltage_V\nheader=false\n" +
                "sample_time=V3_live_estimate_not_verified_synchronization\n" +
                (if (format == 1) "voltage_conversion=2.42V_reference_gain1_signed24\n" else ppgConfig.fileFields()) +
                "group_origin_ns=$originNs\ngroup_epoch_ms=$epochMs\n")
        }
        require(format == block.sampleFormat)
        val arrival = epochSeconds(receivedNs)
        val rows = StringBuilder()
        val times = StringBuilder()
        block.samples.forEachIndexed { i, sample ->
            val mapping = mappings[i]
            val time = mapping.hostNs?.let { epochSeconds(it) } ?: Double.NaN
            val voltage = if (format == 2) ppgConfig.voltage(sample.rawValue) ?: Double.NaN else volts(sample.rawValue, format)
            rows.append("$arrival,$time,$voltage\n")
            times.append("${block.firstSampleIndex + i}\t${block.firstTickUs + sample.deltaUs}\t$arrival\t$time\t${mapping.uncertaintyNs?.div(1e6) ?: Double.NaN}\t${mapping.quality}\t${mapping.revision}\n")
        }
        csv!!.write(rows.toString())
        timing!!.write(times.toString())
    }

    fun finish(reason: String, complete: Boolean, ppgEndpoints: PpgAdcEndpointSummary? = null) {
        if (stem.isEmpty()) return
        val status = File(folder, "$stem.status.txt")
        check(status.createNewFile())
        status.bufferedWriter().use {
            it.write("result=${safe(reason)}\ncounts_verified=$complete\n")
            if (format == 2) it.write(ppgEndpoints?.fileFields() ?: "ppg_endpoint_samples=unavailable\n")
        }
    }

    companion object {
        const val DIRECTORY_NAME = "BioIES_Timing_Test"
        fun stamp(epochMs: Long): String = SimpleDateFormat("yyyy.MM.dd_HH.mm.ss", Locale.US).format(Date(epochMs))
        private fun safe(text: String) = text.replace(Regex("[^A-Za-z0-9_.-]"), "_")
        fun volts(raw: Int, format: Int): Double = when (format) {
            1 -> raw * 2.42 / 8388607.0
            2 -> raw * 3.6 / 16384.0
            else -> error("Unsupported sample format")
        }
        fun createFolder(root: File, epochMs: Long): File {
            check(root.isDirectory || root.mkdirs()) { "Cannot write $DIRECTORY_NAME folder. Grant storage permission." }
            for (suffix in 0..999) {
                val name = "Session_${stamp(epochMs)}" + if (suffix == 0) "" else "_$suffix"
                val folder = File(root, name)
                if (folder.mkdir()) return folder
                check(folder.exists()) { "Cannot create recording folder" }
            }
            error("No unused session folder")
        }
    }
}
