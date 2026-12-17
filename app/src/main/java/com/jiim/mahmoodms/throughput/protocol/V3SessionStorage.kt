package com.jiim.mahmoodms.throughput.protocol

import java.io.File
import java.io.Writer

// Owns file schemas, durability completion, and the final session manifest.
class V3SessionStorage(private val directory: File, private val device: String,
                       onFailure: () -> Unit) {
    private val disk = V3RecordingIo(onFailure = onFailure)
    var recorder: V3RawRecorder? = null
        private set
    private var clocks: Writer? = null
    private var timing: Writer? = null
    private var unconfirmed: Writer? = null
    private var unconfirmedCount = 0
    private var csv: V3CsvFiles? = null
    private var ppgMaximumCode: Int? = null
    private var ppgSamples = 0L
    private var ppgAtOrBelowZero = 0L
    private var ppgAtOrAboveMaximum = 0L
    var ppgEndpointSummary: PpgAdcEndpointSummary? = null
        private set

    fun startCsv(run: V3GroupRun, name: String, ppgConfig: PpgSessionConfig = PpgSessionConfig()) {
        val adc = ppgConfig.adc
        ppgMaximumCode = adc?.upperEndpointCode
        File(directory,"manifest.txt").appendText(
            "ppg_adc_metadata_source=${ppgConfig.adcSource}\nppg_adc_resolution=${adc?.resolution ?: "unknown"}\n" +
                "ppg_adc_reference=${adc?.reference ?: "unknown"}\nppg_adc_gain=${adc?.gain ?: "unknown"}\n" +
                ppgConfig.vddFields()
        )
        run.csvFolder?.let { folder ->
            csv = V3CsvFiles(folder, run.originNs, run.epochMs, device, name) { disk.wrap(it.bufferedWriter()) }.apply {
                this.ppgConfig = ppgConfig
            }
            File(directory,"manifest.txt").appendText("csv_folder=${folder.absolutePath}\n")
        }
    }
    fun csv(block: V3SampleBlock, receivedNs: Long, mappings: List<V3LiveClock.Mapping>) {
        val maxCode = ppgMaximumCode
        if (block.sampleFormat == V3PacketDecoder.FORMAT_PPG16 && maxCode != null) {
            ppgSamples += block.samples.size
            for (sample in block.samples) {
                if (sample.rawValue <= 0) ppgAtOrBelowZero++
                if (sample.rawValue >= maxCode) ppgAtOrAboveMaximum++
            }
        }
        csv?.append(block, receivedNs, mappings)
    }
    fun unconfirmed(bytes: ByteArray, receivedNs: Long) {
        if (unconfirmed == null) unconfirmed = writer("unconfirmed_packets.tsv").apply {
            write("host_received_ns\tpacket_hex\n")
        }
        unconfirmed!!.write("$receivedNs\t${V3Hex.encode(bytes)}\n")
        unconfirmedCount++
    }
    private var deviceDiagnostics: V3DeviceDiagnostics? = null
    fun diagnostics(bytes: ByteArray) { deviceDiagnostics = V3DeviceDiagnostics.decode(bytes) }
    private fun writer(name: String) = disk.wrap(File(directory,name).bufferedWriter())
    fun prepare() {
        check(directory.mkdirs()) { "directory-create" }
        File(directory,"manifest.txt").writeText("state=INCOMPLETE\ndevice=$device\nprotocol=3\nclock=device-local-us\ncreated_epoch_ms=${System.currentTimeMillis()}\n")
        val packets = writer("packets.tsv")
        val samples = writer("samples.tsv")
        recorder = V3RawRecorder(packets,samples,format=0)
        check(recorder!!.failure == null) { "writer-init" }
        clocks = writer("clock.tsv").apply {
            write("request_id\thost_send_ns\tdevice_receive_us\tdevice_prepared_us\thost_receive_ns\toffset_lower_ns\toffset_upper_ns\tboot_id\ttimestamp_revision\n")
        }
        timing = writer("live_timing.tsv").apply {
            write("sample_index\tdevice_tick_us\testimated_host_ns\tconditional_uncertainty_ns\tquality\tmodel_revision\thost_received_ns\tworker_delay_ns\tlower_host_ns\tupper_host_ns\n")
        }
    }
    fun start(originNs: Long) {
        File(directory,"manifest.txt").appendText("nominal_offset_columns=DIAGNOSTIC_TERMS_MAY_CROSS_NOT_RATE_AWARE_LIMITS\n")
        File(directory,"manifest.txt").appendText("max_duration_ms=${V3RecordingPolicy.MAX_DURATION_MS}\ngroup=${directory.parentFile?.name}\ngroup_start_host_ns=$originNs\nclock_mapping=CAUSAL_INTERVAL_V2\nclock_center=PLOT_ONLY_SLEW_LIMITED\nclock_delay_symmetry=NOT_ASSUMED\nclock_timestamp_revision_1=WRITE_CALLBACK_PREPARED\nclock_timestamp_revision_2=READ_AUTHORIZE_PREPARED_NOT_RADIO_TX\nrate_bound_ppm=${V3TimingPolicy.ASSUMED_RATE_BOUND_PPM}\nclock_bound_status=ASSUMED_NOT_HARDWARE_VALIDATED\nflush_interval_ms=${V3TimingPolicy.DISK_FLUSH_MS}\n")
    }
    fun clock(r: V3ClockExchange.Reading) {
        clocks!!.write("${r.requestId}\t${r.hostSendNs}\t${r.deviceReceiveUs}\t${r.devicePreparedUs}\t${r.hostReceiveNs}\t${r.bounds.earliestOffsetNs}\t${r.bounds.latestOffsetNs}\t${r.bootId}\t${r.timestampRevision}\n")
    }
    fun timing(rows: String) { timing!!.write(rows) }
    fun finish(reason: String, verified: Boolean, deviceStatus: String): Boolean {
        val record = recorder
        if (!verified) record?.abort(reason)
        record?.close()
        val drained = disk.complete()
        var matched = verified && record != null && record.failure == null && drained
        ppgEndpointSummary = ppgMaximumCode?.takeIf { ppgSamples > 0 }?.let {
            PpgAdcEndpointSummary(ppgSamples, ppgAtOrBelowZero, ppgAtOrAboveMaximum, it)
        }
        val csvStatus = runCatching { csv?.finish(reason, matched, ppgEndpointSummary) }
        if (csvStatus.isFailure) matched = false
        File(directory,"manifest.txt").appendText("csv_status_saved=${csvStatus.isSuccess}\n")
        File(directory,"manifest.txt").appendText("unconfirmed_packets=$unconfirmedCount\n")
        if (record?.sampleFormat == V3PacketDecoder.FORMAT_PPG16) {
            File(directory,"manifest.txt").appendText(
                ppgEndpointSummary?.fileFields() ?: "ppg_endpoint_samples=unavailable\n"
            )
        }
        deviceDiagnostics?.let { d ->
            File(directory,"manifest.txt").appendText("device_sensor=${d.sensor}\ndevice_fault=${d.fault}\ntransport_fault=${d.transportFault}\nfirmware_tx_queue_high=${d.queueHigh}\nconfigured_rate_hz=${d.rateHz}\n")
        }
        File(directory,"manifest.txt").appendText("result=$reason\nsample_format=${record?.sampleFormat}\npackets=${record?.acceptedPackets}\nsamples=${record?.acceptedSamples}\nfailure=${record?.failure}\nlast_device_status_hex=$deviceStatus\ndisk_failure=${disk.failure}\ndisk_high_water_chars=${disk.highWaterChars}\nfinal_state=${if(matched) "COUNTS_MATCHED" else "INCOMPLETE"}\n")
        return matched
    }
}
