package com.jiim.mahmoodms.throughput.dataProcessing

import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.util.Log
import com.jiim.mahmoodms.throughput.DataSaverRaw
import com.jiim.mahmoodms.throughput.BleSession
import java.lang.RuntimeException
import java.util.*
import kotlin.collections.ArrayList

/**
 * Handles raw data in Bytes, directly from
 */

// Offset of 1 is a 0..255 serializer for keeping track of packets received.
// Offset of 2 is a [0]serializer + [1]a channel number indicator
open class BaseDataCollector(val mAddress: String, val mUUID: UUID, var offset: Int, val dataType: DataSaverRaw.DataTypes) {
    class channelData {
        // Raw data buffer for serial data collection / dropped packet correction
        var serialBuffer: ByteArray? = null
        var packetReceived: BooleanArray? = null
        var halfFull = false
        var bufferResetThisPacket = false
        var writeBufferFlag = false
        var currentPacketSerialIndex = 0
        var packetCounterForGraph = 0   // Note: does not count lost packets!
        // Saving raw data
        var fileRaw: DataSaverRaw? = null
        var filePacketReceived: DataSaverRaw? = null
        // Counters
        var totalBytesRecieved: Long = 0
        var totalPacketsRecieved: Int = 0
        var totalPacketsLost: Int = 0

        var buffersWritten = 0
        // Graphing buffer:
        var graphBuffer: DataBuffer? = null
    }

    // [Alpha, R, G, B] 0xFF00AABB
    var packetSize = 0
    var colors: Array<Int> = arrayOf(0xFF4287f5.toInt(), 0xFF3722f2.toInt(), 0xFF661fe0.toInt(), 0xFFa829e3.toInt(),
            0xFFd022d6.toInt(), 0xFFf50add.toInt(), 0xFFf71194.toInt(), 0xFFf52c5e.toInt())
    var channels: Array<channelData?> = arrayOfNulls(8)
    var channelActive = BooleanArray(8)
    // BLE Characteristic for Sending Commands to Peripheral (May or may not be implemented)
    var configCharacteristic: BluetoothGattCharacteristic? = null

    // Error logging.
    var errorCode: BaseDataCollectorError = BaseDataCollectorError.OK

    enum class BaseDataCollectorError {
        OK,
        PACKET_STRUCTURE_NOT_SUPPORTED,
        OTHER // TODO: implement others
    }

    fun enableChannel(channelNumber: Int) {
        channelActive[channelNumber - 1] = true
    }

    fun disableChannel(channelNumber: Int) {
        channelActive[channelNumber - 1] = false
    }

    init {
        for (i in 0 until 8) {
            channels[i] = channelData()
            channels[i]?.packetReceived = BooleanArray(256)
            // Default sampling rate does not matter, because we can update it at any point
            channels[i]?.graphBuffer = DataBuffer(true, samplingRate = 250, 2000, "$dataType Ch${i + 1}", colors[i])
            channels[i]?.fileRaw = DataSaverRaw("${BleSession.PROJECT_NAME}/raw", dataType, mAddress, i + 1)

            val dataTypePacket = when (dataType) {
                DataSaverRaw.DataTypes.ExG -> DataSaverRaw.DataTypes.ExG_PacketsReceived
                DataSaverRaw.DataTypes.IMU -> DataSaverRaw.DataTypes.IMU_PacketsReceived
                else -> DataSaverRaw.DataTypes.None
            }
            if (dataTypePacket == DataSaverRaw.DataTypes.None) Log.e(TAG, "ERROR: DATA TYPE IS NOT SUPPORTED FOR DataSaverRaw!")
            channels[i]?.filePacketReceived = DataSaverRaw("${BleSession.PROJECT_NAME}/raw", dataTypePacket, mAddress, i + 1)
            channelActive[i] = false // all channels inactive by default
        }
        if (offset == 0) throw RuntimeException("Offset of zero is NOT SUPPORTED")
    }

    fun activeChannelsCount(): Int {
        var count = 0
        for (a in channelActive) {
            count += if (a) 1 else 0
        }
        return count
    }

    fun createNewFiles(newTimestamp: String) {
        for (i in channelActive.indices) {
            if (channelActive[i]) {
                channels[i]?.fileRaw?.initialize(newTimestamp)
                channels[i]?.filePacketReceived?.initialize(newTimestamp)
            }
        }
    }

    fun getFileUris(context: Context): ArrayList<Uri> {
        val files = ArrayList<Uri>()
        for (i in channelActive.indices) {
            if (channelActive[i]) {
                files.add(channels[i]?.fileRaw?.getUriForFile(context)!!)
                files.add(channels[i]?.filePacketReceived?.getUriForFile(context)!!)
            }
        }
        return files
    }

    private fun moduleHasError() : Boolean {
        return (errorCode != BaseDataCollectorError.OK)
    }

    /**
     * Flushes buffers and closes file.
     */
    fun endSession() {
        for (i in channelActive.indices) {
            if (channelActive[i]) {
                // Write Buffer and Flush File to Disk & Close
                writeBuffer(channels[i]!!)
                channels[i]?.fileRaw?.close()
                channels[i]?.filePacketReceived?.close()
            }
        }
    }

    fun resetBuffers() {
        for (ch in channels) {
            // Counters
            ch!!.totalBytesRecieved = 0
            ch.totalPacketsRecieved = 0
            ch.totalPacketsLost = 0

            // Delete Buffer
            ch.serialBuffer = null
            ch.buffersWritten = 0

            // Reset to initial state:
            resetSerialBuffer(ch)
        }
        for (i in channelActive.indices) {
            channelActive[i] = false
        }
    }

    private fun resetSerialBuffer(ch: channelData) {
        ch.packetReceived?.fill(false)
        if (ch.serialBuffer != null)
            ch.serialBuffer?.fill(0.toByte())
        ch.halfFull = false
        ch.bufferResetThisPacket = true
    }

    private fun maybeInitSerialBuffer(packetSize: Int, channelNumber: Int) {
        val chIdx = channelNumber - 1 // channel index
        if (channels[chIdx]?.serialBuffer != null) return
        channels[chIdx]?.serialBuffer = ByteArray(256 * (packetSize - offset))
        Log.d(TAG, "[Ch# $channelNumber] Initializing Serial Buffer: packetSize: $packetSize, bufferSize: ${packetSize*256}")
    }

    private fun checkForMissedPackets(packetIndex: Int, ch: channelData): Int {
        var packetsLostSinceLast = 0
        if (packetIndex == 0) return packetsLostSinceLast
        for (i in packetIndex - 1 downTo 0) {
            if (!ch.packetReceived?.get(i)!!) {
                // TODO: replace missed packets with recognizable pattern (e.g. 0xCD across packet.
                packetsLostSinceLast += 1
            } else {
                break
            }
        }
        return packetsLostSinceLast
    }

    enum class SerialStatus {
        NO_EVENT,
        REACHED_END_OK,
        WRAPPED_AROUND_MISSED_PACKETS
    }

    private fun checkIfSerialEndReached(packetIndex: Int, ch: channelData): SerialStatus {
        // Here I'm using the heuristic that if we've reached the halfway point at *some* point,
        // then if the next packet is less than halfway, we *may* have skipped a whole bunch of
        // packets and wrapped back around. Either that, or some fuckery is afoot.
        if (packetIndex > 127) ch.halfFull = true
        if (packetIndex == 255) return SerialStatus.REACHED_END_OK
        if (ch.halfFull && packetIndex <= 127) {
            // We've skipped a bunch of packets. Start from 255 and count!
            return SerialStatus.WRAPPED_AROUND_MISSED_PACKETS
        }
        return SerialStatus.NO_EVENT
    }

    private fun maybeWriteAndResetSerialBuffer(packetIndex: Int, ch: channelData): Int {
        when (checkIfSerialEndReached(packetIndex, ch)) {
            SerialStatus.NO_EVENT -> {
            }
            SerialStatus.REACHED_END_OK -> {
                ch.writeBufferFlag = true
            }
            SerialStatus.WRAPPED_AROUND_MISSED_PACKETS -> {
                var packetsMissed = ch.currentPacketSerialIndex
                // We've skipped a bunch of packets. Start from 255 and count!
                for (i in 255 downTo 128) {
                    if (!ch.packetReceived?.get(i)!!) {
                        packetsMissed += 1
                    } else break
                }
                ch.writeBufferFlag = true
                return packetsMissed
            }
        }
        return 0
    }

    private fun writePacketsReceived(ch: channelData) {
        // Byte array of length packetSize:
        // TODO: THIS IS WRONG : IT DOESN'T DESCRIBE THE NUMBER OF SAMPLES!
        if (packetSize == 0) return
        val packetReceivedSamples = ByteArray(packetSize - offset)
        for (i in ch.packetReceived!!.indices) {
            if (ch.packetReceived!![i]) packetReceivedSamples.fill(1)
            else packetReceivedSamples.fill(0)
            ch.filePacketReceived?.write(packetReceivedSamples)
        }
    }

    private fun writeBuffer(ch: channelData) {
        if (ch.serialBuffer != null) {
            ch.fileRaw?.write(ch.serialBuffer!!)
            ch.buffersWritten += 1
            ch.writeBufferFlag = false
        }
        writePacketsReceived(ch)
        resetSerialBuffer(ch)
    }

    private fun channelHandleNewPacket(packet: ByteArray, ch: channelData): Int {
        packetSize = packet.size
        ch.bufferResetThisPacket = false
        ch.currentPacketSerialIndex = packet[0].toUByte().toInt()
        // TODO: Copy new packet to buffer first?
        val maybePacketsLostDuringReset = maybeWriteAndResetSerialBuffer(ch.currentPacketSerialIndex, ch)
        ch.packetReceived?.set(ch.currentPacketSerialIndex, true)
        ch.totalPacketsLost += maybePacketsLostDuringReset
        // Copy new packet to buffer:
        val startIndexCopyTo = ch.currentPacketSerialIndex * (packet.size - offset)
        System.arraycopy(packet, offset, ch.serialBuffer, startIndexCopyTo, packet.size - offset)
        if (ch.writeBufferFlag) writeBuffer(ch)
        var recentPacketsLost = checkForMissedPackets(ch.currentPacketSerialIndex, ch)
        // Ignore recentPacketsLost if we had a loss of packets with a wrap around, as it's already counted
        if (ch.bufferResetThisPacket) {
            recentPacketsLost = 0
        }
        ch.totalPacketsLost += recentPacketsLost
        if (recentPacketsLost > 0)
            Log.w(TAG, "Missed $recentPacketsLost, Total Missed: ${ch.totalPacketsLost}")
        else if (maybePacketsLostDuringReset > 0)
            Log.w(TAG, "Packets lost on reset: $maybePacketsLostDuringReset, Total Missed: ${ch.totalPacketsLost}")

        // Accumulate statistics
        ch.totalPacketsRecieved += 1
        ch.totalBytesRecieved += packet.size

        return recentPacketsLost
    }

    /**
     * Note: This section is a little complicated because we have to be able to handle and flag
     * all cases where packet loss occurs
     * TODO: Need to flag which writes to a log file *which* packets are missing, so we can
     * compensate for them later! (i.e. in MATLAB script)
     */
    internal fun handleNewPacket(packet: ByteArray): Int {
        if (moduleHasError()) return 0
        val channelNumber = if (offset > 1) packet[1].toUByte().toInt()
        else 1
        val chIdx = channelNumber-1
        maybeInitSerialBuffer(packet.size, channelNumber)

        return channelHandleNewPacket(packet, channels[chIdx]!!)
    }

    companion object {
        fun unsignedToSigned24bit(unsigned: Int): Int {
            return if (unsigned and 0x800000 != 0) -1 * (0x800000 - (unsigned and 0x800000 - 1))
            else unsigned
        }

        fun unsignedToSigned16bit(unsigned: Int): Int {
            return if (unsigned and 0x8000 != 0)
                -1 * (0x8000 - (unsigned and 0x8000 - 1))
            else
                unsigned
        }

        fun unsignedBytesToInt(b0: Byte, b1: Byte, b2: Byte, MSBFirst: Boolean): Int {
            return if (MSBFirst)
                (unsignedByteToInt(b0) shl 16) + (unsignedByteToInt(b1) shl 8) + unsignedByteToInt(
                        b2
                )
            else
                unsignedByteToInt(b0) + (unsignedByteToInt(b1) shl 8) + (unsignedByteToInt(b2) shl 16)
        }

        fun unsignedBytesToInt(b0: Byte, b1: Byte, MSBFirst: Boolean): Int {
            return if (MSBFirst)
                (unsignedByteToInt(b0) shl 8) + unsignedByteToInt(b1)
            else
                unsignedByteToInt(b0) + (unsignedByteToInt(b1) shl 8)
        }

        private fun unsignedByteToInt(b: Byte): Int {
            return (b.toInt() and 0xFF)
        }

        private val TAG = BaseDataCollector::class.java.simpleName
    }
}
