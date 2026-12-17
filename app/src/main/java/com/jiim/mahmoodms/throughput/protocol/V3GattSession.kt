package com.jiim.mahmoodms.throughput.protocol

import android.bluetooth.*
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.io.File
import java.util.UUID

// Owns GATT state; bounded disk I/O runs on a separate worker.
class V3GattSession(private val gatt: BluetoothGatt, root: File,
                    private val onFailure: () -> Unit = {},
                    closeConnection: () -> Unit = { gatt.close() },
                    private val report: (String) -> Unit) {
    companion object {
        val SERVICE: UUID = UUID.fromString("228be300-35fd-875f-39fe-b2a394d28057")
        val DATA: UUID = UUID.fromString("228be301-35fd-875f-39fe-b2a394d28057")
        val COMMAND: UUID = UUID.fromString("228be302-35fd-875f-39fe-b2a394d28057")
        val STATUS: UUID = UUID.fromString("228be303-35fd-875f-39fe-b2a394d28057")
        val AUDIT: UUID = UUID.fromString("228be304-35fd-875f-39fe-b2a394d28057")
        val CLOCK: UUID = UUID.fromString("228be305-35fd-875f-39fe-b2a394d28057")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val ADC_SERVICE: UUID = UUID.fromString("228be306-35fd-875f-39fe-b2a394d28057")
        val ADC_CONFIG: UUID = UUID.fromString("228be307-35fd-875f-39fe-b2a394d28057")
    }
    @Volatile var phase = V3Phase.NEW
        private set
    val active: Boolean get() = phase.active
    private val connection = V3ConnectionOwner({ gatt.disconnect() }, closeConnection)
    private val recordingDeadline = V3RecordingDeadline()
    private val sampleWatchdog = V3SampleWatchdog()
    private var durationStopIssued = false
    private var clockId = 0
    private var clockSendNs = 0L
    private var afterClock = V3Phase.START
    private val clockSchedule = V3ClockSchedule()
    private val bootGuard = V3BootGuard()
    private val thread = HandlerThread("BioIES-v3").apply { start() }
    private val worker = Handler(thread.looper)
    private val liveClock = V3LiveClock()
    private val directory = File(root, "v3-${UUID.randomUUID()}")
    private val storage = V3SessionStorage(directory, gatt.device.address) { post { finish("disk-failure") } }
    private val recorder get() = storage.recorder
    val preview = V3LiveBuffer()
    private val ingress = V3IngressGate()
    private val early = ArrayList<Pair<ByteArray, Long>>()
    private var deadline = 0L
    private var pollPending = false
    private var lastDeviceStatus = "unavailable"
    private var diagnosticReason: String? = null
    private var failureDetail: String? = null
    private var groupRun: V3GroupRun? = null
    @Volatile private var stopRequested = false
    private fun post(action: () -> Unit) {
        worker.post {
            try { action() } catch (e: Exception) { finish("worker:${e.javaClass.simpleName}") }
        }
    }
    private fun characteristic(id: UUID) = gatt.getService(SERVICE)?.getCharacteristic(id)
    private fun setPhase(next: V3Phase, timeout: Long = 5000) {
        phase = next
        deadline = SystemClock.elapsedRealtime() + timeout
        if (!pollPending) {
            pollPending = true
            worker.postDelayed({ checkDeadline() }, 250)
        }
    }
    private fun checkDeadline() {
        pollPending = false
        if (phase in listOf(V3Phase.CLOSED, V3Phase.FAILED)) return
        val expectsSamples = phase == V3Phase.RUN ||
            (phase in listOf(V3Phase.CLOCK_WRITE, V3Phase.CLOCK_READ) && afterClock == V3Phase.RUN)
        if (expectsSamples && sampleWatchdog.expired(SystemClock.elapsedRealtime())) {
            if (phase == V3Phase.RUN) {
                beginHealth("sample-timeout"); return
            }
            // Finish the in-flight GATT request before reading status.
            diagnosticReason = "sample-timeout"
        }
        if (!durationStopIssued && recordingDeadline.expired(SystemClock.elapsedRealtime())) {
            durationStopIssued = true
            report("Recording limit reached; stopping and checking final counts")
            stop()
        }
        if (phase !in listOf(V3Phase.READY, V3Phase.RUN) && SystemClock.elapsedRealtime() >= deadline) {
            finish(diagnosticReason?.let { "$it; status-unavailable:$phase" } ?: "timeout:$phase"); return
        }
        if (clockSchedule.due(phase, SystemClock.elapsedRealtime())) {
            try { beginClock(V3Phase.RUN) } catch (e: Exception) { finish("periodic-clock:${e.javaClass.simpleName}"); return }
            return
        }
        pollPending = true
        worker.postDelayed({ checkDeadline() }, 250)
    }
    fun prepare() { worker.post {
        try {
            storage.prepare()
            check(characteristic(CLOCK) != null) { "clock-service-missing-update-firmware" }
            check(characteristic(DATA) != null && characteristic(COMMAND) != null && characteristic(STATUS) != null && characteristic(AUDIT) != null)
            setPhase(V3Phase.MTU)
            check(gatt.requestMtu(247)) { "mtu-request" }
        } catch (e: Exception) { finish("prepare:${e.message}") }
    } }
    fun mtu(value: Int, status: Int) { post {
        if (phase != V3Phase.MTU) return@post
        if (status != 0 || value < 85) { finish("mtu:$value/$status"); return@post }
        val data = characteristic(DATA)!!
        val descriptor = data.getDescriptor(CCCD)
        if (descriptor == null || !gatt.setCharacteristicNotification(data, true)) {
            finish("subscribe-local"); return@post
        }
        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        setPhase(V3Phase.CCCD)
        if (!gatt.writeDescriptor(descriptor)) finish("subscribe-request")
    } }
    fun descriptor(status: Int) { post {
        if (phase != V3Phase.CCCD) return@post
        if (status != 0) finish("subscribe:$status")
        else {
            val config = gatt.getService(ADC_SERVICE)?.getCharacteristic(ADC_CONFIG)
            if (config == null) ready() else {
                setPhase(V3Phase.ADC_READ)
                if (!gatt.readCharacteristic(config)) finish("adc-config-read-request")
            }
        }
    } }
    private fun ready() { setPhase(V3Phase.READY); report("v3 ready — ${V3RecordingPolicy.NOTICE}") }
    fun adcMetadata(bytes: ByteArray, status: Int) { post {
        if (phase != V3Phase.ADC_READ) return@post
        val metadata = if (status == 0) PpgAdcMetadata.decode(bytes) else null
        if (metadata == null) { finish("invalid-adc-config"); return@post }
        preview.ppgAdcMetadata = metadata
        preview.ppgMetadataSource = "device"
        ready()
    } }
    fun start(groupStartHostNs: Long = SystemClock.elapsedRealtimeNanos(),
              run: V3GroupRun = V3GroupRun(groupStartHostNs)) {
        if (phase in listOf(V3Phase.CLOSED, V3Phase.FAILED)) {
            report("v3 session closed; reboot the development firmware before a new session")
            return
        }
        preview.ppgMetadataLocked = true
        val ppgConfig = PpgSessionConfig(preview.ppgAdcMetadata, preview.ppgMetadataSource, preview.ppgMeasuredVdd)
        post {
        groupRun = run
        if (run.cancelled || stopRequested) { finish("cancelled-before-start"); return@post }
        if (phase != V3Phase.READY) { report("v3 not ready: $phase"); return@post }
        recordingDeadline.start(SystemClock.elapsedRealtime())
        storage.start(groupStartHostNs)
        storage.startCsv(run, gatt.device.name ?: "Sensor", ppgConfig)
        if (!run.whileActive { beginClock(V3Phase.START) }) finish("group-cancelled-before-clock")
    } }
    fun stop() {
        stopRequested = true
        post {
        when (V3StopPolicy.decide(phase, afterClock)) {
            V3StopPolicy.Action.SEND_STOP -> { setPhase(V3Phase.STOP); writeCommand(V3Command.STOP) }
            V3StopPolicy.Action.ABORT_START -> finish("stop-before-running")
            V3StopPolicy.Action.DEFER_UNTIL_IDLE -> clockSchedule.deferStop()
            V3StopPolicy.Action.NONE -> Unit
        }
    } }
    private fun beginClock(next: V3Phase) {
        afterClock = next
        val c = characteristic(CLOCK) ?: return finish("missing-clock")
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        c.value = V3ClockExchange.request(++clockId)
        setPhase(V3Phase.CLOCK_WRITE)
        clockSendNs = SystemClock.elapsedRealtimeNanos()
        if (!gatt.writeCharacteristic(c)) finish("clock-write-request")
    }
    fun clockWritten(status: Int) { post {
        if (phase != V3Phase.CLOCK_WRITE) return@post
        if (status != 0) { finish("clock-write:$status"); return@post }
        setPhase(V3Phase.CLOCK_READ)
        val c = characteristic(CLOCK)
        if (c == null || !gatt.readCharacteristic(c)) finish("clock-read-request")
    } }
    fun clockRead(bytes: ByteArray, status: Int, receivedNs: Long) { post {
        if (phase != V3Phase.CLOCK_READ) return@post
        val value = if (status == 0) V3ClockExchange.decode(bytes, clockId, clockSendNs, receivedNs) else null
        if (value == null) { finish("invalid-clock-response"); return@post }
        if (!bootGuard.accept(value.bootId)) { finish("boot-identity-changed"); return@post }
        storage.clock(value)
        if (!liveClock.observe(value)) { finish("live-clock-invalid"); return@post }
        if (afterClock == V3Phase.START) { setPhase(V3Phase.START); writeCommand(V3Command.START) }
        else if (afterClock == V3Phase.RUN) {
            beginHealth(diagnosticReason)
        }
        else { setPhase(V3Phase.AUDIT); readAudit() }
    } }
    private fun writeCommand(command: V3Command) {
        if (command == V3Command.START && (groupRun?.cancelled == true || stopRequested)) {
            finish("group-cancelled-before-command"); return
        }
        val c = characteristic(COMMAND) ?: return finish("missing-command")
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        c.value = byteArrayOf(3, command.wireValue.toByte())
        if (!gatt.writeCharacteristic(c)) finish("command-request")
    }
    fun written(status: Int) { post {
        if (phase !in listOf(V3Phase.START, V3Phase.STOP)) return@post
        if (status != 0) { finish("command:$status"); return@post }
        setPhase(if (phase == V3Phase.START) V3Phase.CONFIRM else V3Phase.DRAIN)
        readStatus()
    } }
    private fun readStatus() {
        val c = characteristic(STATUS)
        if (c == null || !runCatching { gatt.readCharacteristic(c) }.getOrDefault(false)) finish("status-request")
    }
    private fun beginHealth(reason: String? = null) {
        diagnosticReason = reason
        setPhase(V3Phase.HEALTH)
        readStatus()
    }
    fun status(bytes: ByteArray, status: Int) { post {
        if (phase !in listOf(V3Phase.CONFIRM, V3Phase.DRAIN, V3Phase.HEALTH)) return@post
        if (status != 0 || bytes.size !in listOf(2,8) || bytes[0].toInt() != 3) {
            finish("invalid-status"); return@post
        }
        val state = bytes[1].toInt()
        lastDeviceStatus = V3Hex.encode(bytes)
        storage.diagnostics(bytes)
        if (state == V3DeviceStatus.TRANSPORT_FAULT.wireValue || state == V3DeviceStatus.INCOMPLETE.wireValue) {
            failureDetail = V3DeviceDiagnostics.decode(bytes)?.let { "${it.sensorName}: ${it.explanation}" }
            finish("device-fault:$state"); return@post
        }
        if (phase == V3Phase.HEALTH) {
            if (diagnosticReason != null && sampleWatchdog.expired(SystemClock.elapsedRealtime())) {
                finish(diagnosticReason!!); return@post
            }
            diagnosticReason = null
            if (state != V3DeviceStatus.RUNNING.wireValue) { finish("unexpected-running-status:$state"); return@post }
            if (clockSchedule.consumeStop() || stopRequested) {
                setPhase(V3Phase.STOP); writeCommand(V3Command.STOP)
            } else {
                setPhase(V3Phase.RUN); clockSchedule.enteredRun(SystemClock.elapsedRealtime())
            }
            return@post
        }
        if (phase == V3Phase.CONFIRM && state == V3DeviceStatus.RUNNING.wireValue) {
            if (recorder?.confirmStart() != true) { finish("recorder-start"); return@post }
            setPhase(V3Phase.RUN)
            sampleWatchdog.received(SystemClock.elapsedRealtime())
            clockSchedule.enteredRun(SystemClock.elapsedRealtime())
            val held = early.toList(); early.clear()
            held.forEach { ingress.release(); save(it.first, it.second) }
            report("v3 recording — ${directory.name}")
        } else if (phase == V3Phase.DRAIN && state == V3DeviceStatus.COMPLETE.wireValue) {
            beginClock(V3Phase.AUDIT)
        } else worker.postDelayed({ if (phase in listOf(V3Phase.CONFIRM, V3Phase.DRAIN)) readStatus() }, 100)
    } }
    private fun readAudit() {
        val c = characteristic(AUDIT)
        if (c == null || !runCatching { gatt.readCharacteristic(c) }.getOrDefault(false)) finish("audit-request")
    }
    fun audit(bytes: ByteArray, status: Int) { post {
        if (phase != V3Phase.AUDIT) return@post
        val audit = if (status == 0) V3CompletionAudit.decode(bytes) else null
        val record = recorder
        if (audit == null || record == null) { finish("invalid-audit"); return@post }
        when (audit.compare(record.streamId, record.acceptedSamples, record.acceptedPackets)) {
            V3CompletionAudit.Result.MATCH -> finish("counts-matched", disconnect = false, verified = true)
            V3CompletionAudit.Result.MISMATCH -> finish("audit-mismatch")
            V3CompletionAudit.Result.WAIT -> worker.postDelayed({ if (phase == V3Phase.AUDIT) readAudit() }, 100)
        }
    } }
    fun packet(bytes: ByteArray, receivedNs: Long) {
        if (phase in listOf(V3Phase.CLOSED, V3Phase.FAILED)) return
        when (ingress.reserve(bytes.size)) {
            V3IngressGate.Result.CLOSED -> return
            V3IngressGate.Result.OVERFLOW -> { worker.post { finish("ingress-overflow") }; return }
            V3IngressGate.Result.ACCEPT -> Unit
        }
        val copy = bytes.copyOf()
        post {
            if (phase in listOf(V3Phase.START, V3Phase.CONFIRM)) early.add(copy to receivedNs)
            else { ingress.release(); if (phase in listOf(V3Phase.RUN, V3Phase.HEALTH, V3Phase.STOP, V3Phase.DRAIN, V3Phase.AUDIT) ||
                (phase in listOf(V3Phase.CLOCK_WRITE, V3Phase.CLOCK_READ) && afterClock in listOf(V3Phase.RUN, V3Phase.AUDIT))) save(copy, receivedNs) }
        }
    }
    private fun save(bytes: ByteArray, time: Long) {
        if (phase in listOf(V3Phase.CLOSED, V3Phase.FAILED)) return
        if (recorder?.receive(bytes, time) != true) finish("record:${recorder?.failure}")
        else {
            sampleWatchdog.received(SystemClock.elapsedRealtime())
            val decoded = V3PacketDecoder.decode(bytes) as V3DecodeResult.Success
            val now = SystemClock.elapsedRealtimeNanos()
            var index = decoded.block.firstSampleIndex
            val timingRows = StringBuilder()
            val mappings = ArrayList<V3LiveClock.Mapping>(decoded.block.samples.size)
            preview.append(decoded.block, time) { tick ->
                val mapping = liveClock.map(tick, now)
                mappings.add(mapping)
                timingRows.append("${index++}\t$tick\t${mapping.hostNs ?: ""}\t${mapping.uncertaintyNs ?: ""}\t${mapping.quality}\t${mapping.revision}\t$time\t${(now-time).coerceAtLeast(0)}\t${mapping.lowerHostNs ?: ""}\t${mapping.upperHostNs ?: ""}\n")
                mapping
            }
            storage.timing(timingRows.toString())
            storage.csv(decoded.block, time, mappings)
        }
    }
    fun abort(reason: String) { post { finish(reason) } }
    fun dispose(reason: String) {
        // Do not depend on a worker that may already have quit after a clean stop.
        ingress.close()
        releaseConnection()
        abort(reason)
    }
    private fun releaseConnection() {
        try { connection.release() } catch (e: Exception) { report("v3 connection cleanup failed: ${e.message}") }
    }
    private fun finish(reason: String, disconnect: Boolean = true, verified: Boolean = false) {
        if (phase in listOf(V3Phase.CLOSED, V3Phase.FAILED)) return
        phase = if (disconnect) V3Phase.FAILED else V3Phase.CLOSED
        ingress.close()
        val failureNotified = phase == V3Phase.FAILED
        if (failureNotified) {
            onFailure()
            releaseConnection()
        }
        try {
            try {
                early.forEach { storage.unconfirmed(it.first,it.second) }
            } finally {
                // Disk failure must not leave the recording worker or writers open.
                if (!storage.finish(reason, verified, lastDeviceStatus)) phase = V3Phase.FAILED
                preview.ppgEndpointSummary = storage.ppgEndpointSummary
            }
        } catch (e: Exception) {
            phase = V3Phase.FAILED
            report("v3 storage finalization failed: ${e.message}")
        }
        early.clear()
        if (phase == V3Phase.FAILED && !failureNotified) onFailure()
        if (disconnect || phase == V3Phase.FAILED) {
            releaseConnection()
        }
        report("v3 $phase: $reason${failureDetail?.let { " | $it" } ?: ""} — ${directory.absolutePath}")
        worker.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }
}
