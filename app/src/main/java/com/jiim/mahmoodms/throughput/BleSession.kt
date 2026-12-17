package com.jiim.mahmoodms.throughput

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import android.util.Log
import com.jiim.mahmoodms.actblelibrary.ActBle
import com.jiim.mahmoodms.throughput.DeviceControlActivity.Companion.format
import com.jiim.mahmoodms.throughput.dataProcessing.ExGData
import com.jiim.mahmoodms.throughput.dataProcessing.PPGData
import com.jiim.mahmoodms.throughput.peripherals.Peripherals
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.round

class BleSession {
    private val ownedConnections = OwnedBleConnections<BluetoothGatt>()
    private val setup = ConnectionSetupTracker<BluetoothGatt>()
    private val setupHandler by lazy { Handler(Looper.getMainLooper()) }
    private val setupTasks = HashMap<BluetoothGatt, Runnable>()
    private var reportConnectionError: (String) -> Unit = {}
    @Volatile private var disposed = false
    @Volatile private var connectionsEnabled = true
    @Synchronized fun owns(gatt: BluetoothGatt) = !disposed && connectionsEnabled && ownedConnections.contains(gatt)
    fun hasConnections() = ownedConnections.active()
    @Synchronized fun pauseConnections() { connectionsEnabled = false }
    @Synchronized fun reconnectDevices(): Boolean {
        if (disposed) return false
        connectionsEnabled = true
        return connectRemainingDevices()
    }
    var allAddresses: Array<String>? = null
    var allNames: Array<String>? = null
    lateinit var bluetoothManager: BluetoothManager
    var mActBle: ActBle? = null

    lateinit var devices: Array<BleDevice?>
    lateinit var logFile: FileSaver // Logging information
    lateinit var syncFile: FileSaver // File containing timestamps for sync information
    lateinit var ctrlFile: FileSaver // Containing timestamped BLE transaction data
    var sessionTimestamp = ""
    private lateinit var appContext: Context

    fun initialize(context: Context, actBleListener: ActBle.ActBleListener, legacyFiles: Boolean = true) {
        require(SensorGroupPolicy.valid(allAddresses?.toList() ?: emptyList()))
        require(allNames?.size == allAddresses?.size)
        appContext = context.applicationContext
        reportConnectionError = { actBleListener.onError(it) }
        bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        mActBle = ActBle(context, bluetoothManager, actBleListener)

        devices = Array(allAddresses!!.size) { BleDevice() }

        sessionTimestamp = getCurrentTimestampFormatted()
        logFile = FileSaver(PROJECT_NAME, DataSaverRaw.DataTypes.Log, sessionTimestamp, enabled = legacyFiles)
        ctrlFile = FileSaver(PROJECT_NAME, DataSaverRaw.DataTypes.CTRL, sessionTimestamp, enabled = legacyFiles)
        syncFile = FileSaver(PROJECT_NAME, DataSaverRaw.DataTypes.Sync_Info, sessionTimestamp, enabled = legacyFiles)
        // Files must be ready before asynchronous connection callbacks arrive.
        for (i in allAddresses!!.indices) {
            connectDevice(devices[i]!!, allAddresses!![i], allNames!![i])
            break
        }
    }

    fun getDevice(gatt: BluetoothGatt): BleDevice? {
        for (i in devices.indices) {
            if (devices[i]!!.gatt == gatt) {
                return devices[i]
            }
        }
        return null
    }

    fun getDeviceIndex(gatt: BluetoothGatt): Int {
        for (i in devices.indices) {
            if (devices[i]!!.gatt == gatt) {
                return i
            }
        }
        return -1
    }

    fun enableNotifications(gatt: BluetoothGatt, char: BluetoothGattCharacteristic) {
        mActBle!!.setCharacteristicNotifications(gatt, char, true)
    }

    fun WriteCharacteristic(device: BleDevice, char: BluetoothGattCharacteristic, command: ByteArray) {
        val gatt = device.gatt ?: return
        if (!owns(gatt)) return
        mActBle?.writeCharacteristic(gatt, char, command)
        log(device, "Writing characteristic: ${char.uuid}, value: ${command.toHex()}")
    }

    fun WriteCharacteristic(device: BleDevice, char: BluetoothGattCharacteristic, command: Byte) {
        WriteCharacteristic(device, char, byteArrayOf(command))
    }

    fun connectedDeviceCount(): Int {
        return ownedConnections.count()
    }

    fun streamingDeviceCount(): Int {
        var streamingDevices = 0
        for (device in devices) {
            if (isConnected(device!!) && device.isStreaming) {
                streamingDevices += 1
            }
        }
        return streamingDevices
    }

    fun allDisconnected(): Boolean {
        val connectedDevices = connectedDeviceCount()
        val allDisconnected = (connectedDevices == 0)
        log("[allDevicesDisconnected=$allDisconnected]: ${connectedDevices}/${devices.size}")
        return allDisconnected
    }

    fun allConnected(): Boolean {
        return ownedConnections.allConnected(allAddresses?.toList() ?: emptyList())
    }

    fun allDevicesReadyToStream(): Boolean {
        if (!allConnected()) return false
        val deviceCount = devices.size
        var readyCount = 0
        for (device in devices) {
            if (device!!.rttAckCount > 0 && !device.rttTracker.hasFailed())
                readyCount += 1
        }
        val readyToStream = readyCount == deviceCount
        log("[allReadyToStream:$readyToStream]: ${readyCount}/${deviceCount}")
        return readyToStream
    }

    /**
     * Advances sequential setup after the current sensor is ready.
     * Returns true when every selected device has a connected handle.
     */
    @Synchronized fun connectRemainingDevices(): Boolean {
        if (disposed || !connectionsEnabled) return false
        if (allConnected()) return true
        for (i in devices.indices) {
            if (isConnected(devices[i]!!)) continue
            if (ownedConnections.pending(devices[i]?.gatt)) return false
            // Attempt connecting to unconnected devices
            connectDevice(devices[i]!!, allAddresses!![i], allNames!![i])
            break
        }
        return false
    }

    @Synchronized fun updateConnection(gatt: BluetoothGatt, status: Int, newState: Int) {
        val state = if (status != BluetoothGatt.GATT_SUCCESS) OwnedBleConnections.State.DISCONNECTED else when (newState) {
            BluetoothProfile.STATE_CONNECTED -> OwnedBleConnections.State.CONNECTED
            BluetoothProfile.STATE_CONNECTING -> OwnedBleConnections.State.CONNECTING
            BluetoothProfile.STATE_DISCONNECTING -> OwnedBleConnections.State.DISCONNECTING
            else -> OwnedBleConnections.State.DISCONNECTED
        }
        ownedConnections.update(gatt, state)
    }

    @Synchronized fun connectDevice(device: BleDevice, address: String, name: String) {
        if (disposed || !connectionsEnabled) return
        device.gatt?.let { release(it) }
        device.disconnectSent = false
        val bluetoothDevice = bluetoothManager.adapter.getRemoteDevice(address)
        device.address = address
        device.name = name
        device.gatt = mActBle?.connect(bluetoothDevice)
        device.gatt?.let {
            ownedConnections.register(it, address)
            scheduleSetup(setup.begin(it, SystemClock.elapsedRealtime()))
        }
    }

    @Synchronized fun beginServiceDiscovery(gatt: BluetoothGatt): Boolean {
        if (!owns(gatt)) return false
        val ticket = setup.connected(gatt, SystemClock.elapsedRealtime()) ?: return false
        scheduleSetup(ticket)
        return true
    }

    @Synchronized fun finishServiceDiscovery(gatt: BluetoothGatt): Boolean {
        if (!owns(gatt) || !setup.discovered(gatt, SystemClock.elapsedRealtime())) return false
        cancelSetup(gatt)
        return true
    }

    // Called under the session monitor, including from connection callbacks.
    private fun scheduleSetup(ticket: ConnectionSetupTracker.Ticket<BluetoothGatt>) {
        setupTasks.remove(ticket.handle)?.let { setupHandler.removeCallbacks(it) }
        val task = Runnable { setupTimedOut(ticket) }
        setupTasks[ticket.handle] = task
        setupHandler.postDelayed(task, maxOf(0L, ticket.deadlineMs - SystemClock.elapsedRealtime()))
    }

    private fun cancelSetup(gatt: BluetoothGatt) {
        setup.cancel(gatt)
        setupTasks.remove(gatt)?.let { setupHandler.removeCallbacks(it) }
    }

    private fun setupTimedOut(ticket: ConnectionSetupTracker.Ticket<BluetoothGatt>) {
        val message = synchronized(this) {
            if (!owns(ticket.handle) || !setup.expire(ticket, SystemClock.elapsedRealtime())) null
            else {
                connectionsEnabled = false
                val address = getDevice(ticket.handle)?.address ?: "sensor"
                try { release(ticket.handle) }
                catch (e: Exception) { Log.e("BleSession", "Timed-out connection cleanup failed", e) }
                "$address: ${ticket.stage} timed out. Disconnect and reconnect the selected sensors."
            }
        }
        // Never call Activity/controller code while holding the session monitor.
        if (message != null) reportConnectionError(message)
    }

    // Check ble device is connected:
    fun isConnected(device: BleDevice): Boolean {
        return ownedConnections.connected(device.gatt)
    }

    /**
     * Releases all handles. Session logs stay open until Activity disposal.
     */
    @Synchronized fun disconnectAll(): Boolean {
        connectionsEnabled = false
        // Includes CONNECTING handles; no callback is required for cleanup.
        return ownedConnections.releaseAll {
            try { release(it) } catch (e: Exception) {
                Log.e("BleSession", "Connection cleanup failed", e)
                throw e
            }
        }
    }

    @Synchronized fun close(device: BleDevice) {
        device.gatt?.let { release(it) }
    }

    @Synchronized fun release(gatt: BluetoothGatt) {
        cancelSetup(gatt)
        if (!ownedConnections.contains(gatt)) return
        ownedConnections.remove(gatt)
        val device = getDevice(gatt)
        device?.gatt = null
        try { mActBle?.disconnect(gatt) } finally { mActBle?.close(gatt) }
        if (device == null) return
        device.disconnectSent = true
        cleanupStream(device)
        device.ppgData?.close()
        device.exgData?.close()
        resetRttStatistics(device)
    }

    @Synchronized fun dispose() {
        if (disposed) return
        disposed = true
        disconnectAll()
        if (::ctrlFile.isInitialized) ctrlFile.close()
        if (::syncFile.isInitialized) syncFile.close()
        if (::logFile.isInitialized) logFile.close()
    }

    fun resetRttStatistics(device: BleDevice) {
        device.rttTracker.reset()
        device.rttMeanMilliseconds = 0.0
        device.rttReceiveTime = 0.0
        device.rttRequestTime = 0.0
        device.rttAckCount = 0
        device.rttTimeAccumulated = 0.0
        device.rttLastRequestTimestamp = 0.0
    }

    fun sendControlCommand(device: BleDevice, command: ByteArray) {
        val gatt = device.gatt ?: return
        val characteristic = device.ctrlCharacteristic ?: return
        if (!owns(gatt)) return
        device.mostRecentTimestamp = getUnixTimestamp()
        if (command.size > 240) {
            log(device, "INVALID COMMAND SIZE: ${command.size}B, max: 240 B")
            return
        }
        log(device, "[CTRL write] command: ${command.toHex()}")
        writeCtrlFile(device, CtrlDirection.Send, CtrlType.Send_Command, command.toHex())
        mActBle?.writeCharacteristic(gatt, characteristic, command)
    }

    fun sendControlCommand(device: BleDevice, command: Byte) {
        sendControlCommand(device, byteArrayOf(command))
    }

    fun getRoundTripTime(device: BleDevice) {
        val gatt = device.gatt ?: return
        if (!owns(gatt)) return
        val now = getUnixTimestamp()
        if (!device.rttTracker.begin(now)) return
        device.rttRequestTime = now
        device.rttLastRequestTimestamp = now
        sendControlCommand(device, CTRL_RTT_REQUEST_COMMAND)
        writeSyncFile(device.rttRequestTime, device, CtrlDirection.Send, SyncType.RTT_Request)
        Handler(Looper.getMainLooper()).postDelayed({
            if (!owns(gatt) || device.gatt !== gatt) return@postDelayed
            if (device.rttTracker.expire(getUnixTimestamp())) {
                log(device, "RTT timed out; reconnect before another RTT exchange")
                Toast.makeText(appContext, "${device.name}: RTT timed out. Stop and reconnect before the next recording.", Toast.LENGTH_LONG).show()
            }
        }, 2100)
    }

    fun getRoundTripTimeRemaining() {
        for (device in devices) {
            if (device!!.rttAckCount > 0) continue
            getRoundTripTime(device)
        }
    }

    fun startStreaming() {
        if (devices.any { it?.rttTracker?.hasFailed() == true }) {
            Toast.makeText(appContext, "RTT timed out. Reconnect before starting a recording.", Toast.LENGTH_LONG).show()
            return
        }
        for (device in devices) {
            if (device?.streamStartRequestSent == true) continue
            if (isConnected(device!!)) {
                log(device, "Attempting to start streaming")
                device.exgData?.beginStream()
                device.ppgData?.beginStream()
                device.streamStartRequestTime = getUnixTimestamp()
                device.streamStartRequestSent = true
                sendControlCommand(device, CTRL_START_COMMAND_MODE1)
                writeCtrlFile(device, CtrlDirection.Send, CtrlType.Start_Stream)
                writeSyncFile(device.streamStartRequestTime, device, CtrlDirection.Send, SyncType.First_Request)
            } else {
                device.isStreaming = false
            }
        }
    }

    fun stopStreaming() {
        for (device in devices) {
            if (isConnected(device!!)) {
                log(device,"Attempting to stop streaming")
                sendControlCommand(device, CTRL_STOP_COMMAND)
                writeCtrlFile(device, CtrlDirection.Send, CtrlType.Stop_Stream)
                cleanupStream(device)
            } else {
                device.isStreaming = false
            }
        }
    }

    fun cleanupStream(device: BleDevice) {
        device.firstDataPointTime = 0.0
        device.streamStartRequestTime = 0.0
        device.streamStartRequestSent = false
        device.isStreaming = false
    }

    fun sendControlCommandAll(command: ByteArray): Boolean {
        for (device in devices) {
            if (isConnected(device!!)) sendControlCommand(device, command)
        }
        return true
    }

    fun sendControlCommandAll(command: Byte): Boolean {
        return sendControlCommandAll(byteArrayOf(command))
    }

    fun handleNewPacket(device: BleDevice, packetSize: Int, streaming: Boolean = true) {
        if (device.disconnectSent) return
        val currentTimestamp = getUnixTimestamp()
        device.mostRecentTimestamp = currentTimestamp
        // This is for calculating throughput
        device.throughputByteCount += packetSize
        if (currentTimestamp > (device.throughputLastPacketTime + 4)) {
            val tDelta = if (device.throughputLastPacketTime == 0.0) 1.0 else (currentTimestamp - device.throughputLastPacketTime)
            device.throughput = (device.throughputByteCount / tDelta)
            device.throughputByteCount = 0
            device.throughputLastPacketTime = currentTimestamp
            log(device, "Throughput: ${device.throughput.format(2)} B/s")
        }
        if (streaming && device.streamStartRequestSent) {
            // Calculating start time round trip.
            if (device.firstDataPointTime == 0.0) {
                device.firstDataPointTime = getUnixTimestamp()
                val diffMs = (device.firstDataPointTime - device.streamStartRequestTime) * 1000.0
                log(device, "First datapoint received: ${diffMs.format(1)} ms after request")
                writeSyncFile(device.firstDataPointTime, device, CtrlDirection.Receive, SyncType.First_Ack, diffMs)
            }
            device.isStreaming = true
        }
    }

    fun getDataRateAllDevices(): Double {
        var totalDataRate = 0.0
        for (device in devices) {
            totalDataRate += device!!.throughput
        }
        return totalDataRate
    }

    fun log(string: String) {
        Log.d(TAG, string)
        writeLogFile(string)
    }

    fun log(device: BleDevice, string: String) {
        Log.d(TAG, "Device[${device.gatt?.device?.name}], $string")
        writeLogFile(device, string)
    }

    fun writeLogFile(string: String) {
        logFile.writeLine("${getUnixTimestamp().format(3)},,,$string")
    }

    fun writeLogFile(device: BleDevice, string: String) {
        logFile.writeLine("${getUnixTimestamp().format(3)},${device.gatt?.device?.name},${device.gatt?.device?.address},$string")
    }

    fun writeCtrlFile(device: BleDevice, direction: CtrlDirection, type: CtrlType, message: String = "", data: Double = 0.0) {
        ctrlFile.writeLine("${device.gatt?.device?.name},${device.gatt?.device?.address},${device.mostRecentTimestamp.format(3)},$direction,$type,$message,$data")
    }

    fun writeSyncFile(timestamp: Double, device: BleDevice, direction: CtrlDirection, message: SyncType, data: Double = 0.0, timeUnits: TimeUnits = TimeUnits.Milliseconds) {
        syncFile.writeLine("${device.gatt?.device?.name},${device.gatt?.device?.address},${timestamp.format(3)},$direction,$message,${data.format(3)},$timeUnits")
    }

    enum class TimeUnits {
        Seconds,
        Milliseconds
    }

    enum class CtrlDirection {
        Send, Receive
    }

    enum class SyncType {
        First_Request, First_Ack,
        RTT_Request, RTT_Ack
    }

    enum class CtrlType {
        Error, Generic_Info, Peripheral_Info, Stop_Stream_Confirmed, Bytes_Sent,
        Start_Stream, Stop_Stream, Send_Command, ADC_Samples_Taken
    }

    fun handleError(device: BleDevice, data: ByteArray) {
        device.lastError = ""
        when (data[1]) {
            CTRL_STAT_ERROR_DEVICE_NOT_INITIALIZED -> {
                device.lastError = "Device not initialized."
            }
            CTRL_STAT_ERROR_DEVICE_MISSING_TIMESTAMP -> {
                device.lastError = "Timestamp missing."
            }
        }
        log(device, "[ERROR]: ${device.lastError}")
        writeCtrlFile(device, CtrlDirection.Receive, CtrlType.Error, device.lastError)
        device.lastErrorCode = data[1]
    }

    fun handleGenericInfoString(device: BleDevice, data: ByteArray) {
        val string = String(data.copyOfRange(1, data.size))
        log(device, "[Generic Info]: $string")
        writeCtrlFile(device, CtrlDirection.Receive, CtrlType.Generic_Info, string)
    }

    fun handlePeripheralInformation(device: BleDevice, data: ByteArray) {
        if (!device.receivedPeripheralInfo) {
            device.receivedPeripheralInfo = true
            WriteCharacteristic(device, device.ctrlCharacteristic!!, CTRL_ACK_PERIPHERALS)
            device.peripherals.info = String(data.copyOfRange(1, data.size))
            log(device, "Peripherals: ${device.peripherals.info}")
            writeCtrlFile(device, CtrlDirection.Receive, CtrlType.Peripheral_Info, device.peripherals.info!!)
        }
    }

    fun handleStreamingStoppedAcknowledge(device: BleDevice) {
        device.stopStreamingCommandSent = false
        writeCtrlFile(device, CtrlDirection.Receive, CtrlType.Stop_Stream_Confirmed)
    }

    fun handleBytesSentInfo(device: BleDevice, data: ByteArray) {
        // Bytes sent [1:5] : note the source value is uint32_t, so this wraps above 4,294,967,296
        // At 2kSPS, this is:
        //       3.30 days of continuous recording (bytes sent)
        //      24.84 days of continuous recording (ads count)
        // For our purposes this is acceptable for now.
        val bytesSent =
                ByteBuffer.wrap(data.copyOfRange(1, 5).reversedArray()).int.toUInt()
        writeCtrlFile(device, CtrlDirection.Receive, CtrlType.Bytes_Sent, "${getTotalBytesReceived(device)}/${bytesSent}", bytesSent.toDouble())
        val adsTriggers =
                ByteBuffer.wrap(data.copyOfRange(5, 9).reversedArray()).int.toUInt()
        writeCtrlFile(device, CtrlDirection.Receive, CtrlType.ADC_Samples_Taken, "$adsTriggers", adsTriggers.toDouble())
    }

    fun handleRoundTripTimeResponse(device: BleDevice) {
        if (device.disconnectSent) return
        device.rttReceiveTime = getUnixTimestamp()
        val measured = device.rttTracker.acknowledge(device.rttReceiveTime)
        if (measured == null) {
            log(device, "Ignored unmatched or late RTT ACK; reconnect if RTT timed out")
            return
        }
        val diffMilliseconds = round(measured)
        device.rttAckCount += 1
        device.rttTimeAccumulated += diffMilliseconds
        log(device, "RTT request acknowledged. ET: $diffMilliseconds ms")
        writeSyncFile(device.rttReceiveTime, device, CtrlDirection.Receive, SyncType.RTT_Ack, diffMilliseconds)
        // Calculate mean
        device.rttMeanMilliseconds = (device.rttTimeAccumulated / device.rttAckCount.toDouble())
        log(device, "Mean RTT: ${device.rttMeanMilliseconds} ms")
    }

    fun getTotalBytesReceived(device: BleDevice): Long {
        var totalBytes: Long = 0
        if (device.exgData != null) {
            for (ch in device.exgData!!.channels) {
                totalBytes += ch?.totalBytesRecieved ?: 0
            }
        }
        if (device.ppgData != null) {
            for (ch in device.ppgData!!.channels) {
                totalBytes += ch?.totalBytesRecieved ?: 0
            }
        }
        totalBytes += device.ctrlBytesReceived
        return totalBytes
    }

    fun getTotalBytesReceivedAllDevices(): Long {
        var totalBytes: Long = 0
        for (device in devices) {
            totalBytes += getTotalBytesReceived(device!!)
        }
        return totalBytes
    }

    fun getTotalBytesReceivedAllDevicesString(): String {
        val totalBytes = getTotalBytesReceivedAllDevices()
        if (totalBytes > 1000000000) {
            return "${(totalBytes.toDouble()/1000000000.0).format(3)} GB"
        }
        if (totalBytes > 1000000) {
            return "${(totalBytes.toDouble()/1000000.0).format(3)} MB"
        }
        if (totalBytes > 1000) {
            return "${(totalBytes.toDouble()/1000.0).format(3)} KB";
        }
        return "$totalBytes B"
    }

    // For all devices
    fun requestRSSI() {
        for (device in devices) {
            device!!.gatt?.readRemoteRssi()
        }
    }

    fun updateRssi(gatt: BluetoothGatt, rssi: Int) {
        getDevice(gatt)?.rssi = rssi
    }

    class BleDevice {
        @Volatile var gatt: BluetoothGatt? = null // Contains BluetoothDevice information.
        var rssi: Int = 0
        var address: String = ""
        var name: String = ""

        var peripherals = Peripherals()
        var ppgData: PPGData? = null
        var exgData: ExGData? = null

        // Most recent data timestamp:
        var mostRecentTimestamp: Double = 0.0

        // TODO: ads1292/etc.
        var ctrlCharacteristic: BluetoothGattCharacteristic? = null
        var ctrlBytesReceived: Int = 0

        var throughputLastPacketTime: Double = 0.0
        var throughputByteCount = 0
        var throughput = 0.0

        var receivedPeripheralInfo = false
        var lastErrorCode: Byte = 0x00
        var lastError = ""

        var isStreaming = false
        var stopStreamingCommandSent = false
        var disconnectSent = false
        // Timing info
        var rttRequestTime: Double = 0.0
        val rttTracker = RttTracker()
        var rttReceiveTime: Double = 0.0
        var rttLastRequestTimestamp: Double = 0.0 // Unix Timestamp
        // For calculating average:
        var rttTimeAccumulated: Double = 0.0 // milliseconds?
        var rttAckCount = 0
        var rttMeanMilliseconds = 0.0
        // Delta between these two is the advanced RTT
        var streamStartRequestTime: Double = 0.0
        var firstDataPointTime: Double = 0.0
        var streamStartRequestSent = false
    }

    companion object {
        private val TAG = BleSession::class.java.simpleName
        // Constants:
        const val CTRL_START_COMMAND_MODE1 = 0xB1.toByte()
        const val CTRL_STOP_COMMAND = 0xBF.toByte()
        const val CTRL_REQUEST_PERIPHERALS_COMMAND = 0xBE.toByte()
        const val CTRL_RTT_REQUEST_COMMAND = 0xE1.toByte()

        const val CTRL_ACK_PERIPHERALS = 0xCF.toByte()
        const val CTRL_STAT_ERROR_DEVICE_NOT_INITIALIZED = 0x01.toByte()
        const val CTRL_STAT_ERROR_DEVICE_MISSING_TIMESTAMP = 0x02.toByte()

        private val HEX_CHARS = charArrayOf(
                '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
                'A', 'B', 'C', 'D', 'E', 'F'
        )
        fun ByteArray.toHex(): String {
            val result = StringBuffer()

            forEach {
                val octet = it.toInt()
                val firstIndex = (octet and 0xF0).ushr(4)
                val secondIndex = octet and 0x0F
                result.append(HEX_CHARS[firstIndex])
                result.append(HEX_CHARS[secondIndex])
            }

            return result.toString()
        }
        private fun getUnixTimestamp(): Double {
            return RecordingClock.nowSeconds()
        }
        private fun getCurrentTimestampFormatted(): String {
            return SimpleDateFormat("yyyy.MM.dd_HH.mm.ss", Locale.US).format(Date())
        }
        // Keep test recordings separate from the original lab app.
        const val PROJECT_NAME = "BioIES_Timing_Test"
    }
}
