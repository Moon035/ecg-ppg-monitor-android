package com.jiim.mahmoodms.throughput.dataProcessing

import android.util.Log
import com.jiim.mahmoodms.throughput.BleSession
import com.jiim.mahmoodms.throughput.DataSaverRaw
import com.jiim.mahmoodms.throughput.FileSaver
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.*

class PPGData(addressMac: String, var deviceName: String, uuid: UUID, var sessionTimestamp: String, offset: Int = 2) :
        BaseDataCollector(addressMac, uuid, offset, DataSaverRaw.DataTypes.PPG) {

    // Counters
    var totalDataPointsReceived = 0
    var ppgFile: FileSaver? = null
    var samplingInterval: Double = 0.0
    private val timelines = Array(8) { SampleTimeline() }
    private var timingFile: FileSaver? = null
    private var streamId = 0
    private var timingWarningReported = false

    fun beginStream() {
        require(samplingInterval > 0)
        streamId++
        timingWarningReported = false
        timelines.forEach { it.reset(kotlin.math.round(1.0 / samplingInterval).toInt()) }
    }

    init {
        initialize(sessionTimestamp)
    }

    fun initialize(timestamp: String) {
        sessionTimestamp = timestamp
        totalDataPointsReceived = 0
        ppgFile = FileSaver(BleSession.PROJECT_NAME, DataSaverRaw.DataTypes.PPG, sessionTimestamp,
            mAddress, deviceName)
        timingFile = FileSaver(BleSession.PROJECT_NAME, DataSaverRaw.DataTypes.PPG, sessionTimestamp,
            mAddress, deviceName, "timing.tsv")
        timingFile?.writeLine("stream_id\tchannel\tpacket_seq\tfirst_sample_index\tsample_count\tassumed_hz\treceived_s\tfirst_estimated_s\tlegacy_first_adjusted_s\trtt_ms\tmissing_packets\tstatus\tmodel\testimated_hz\tsample_interval_s\tnominal_first_s\trate_status")
    }

    fun close() {
        sessionTimestamp = ""
        totalDataPointsReceived = 0
        ppgFile?.close()
        ppgFile = null
        timingFile?.close()
        timingFile = null
    }

    fun updateSamplingRate(samplingRate: Int) {
        require(samplingRate > 0)
        Log.e(TAG, "[PPGData]: Updating sampling rate: $samplingRate")
        for (ch in channels) {
            ch?.graphBuffer?.resetSession()
            ch?.graphBuffer?.updateSamplingRate(samplingRate)
        }
        samplingInterval = 1.0 / samplingRate.toDouble()
        timelines.forEach { it.reset(samplingRate) }
    }

    fun updateSeriesHistoryCount(samplingRate: Int, historySeconds: Int = 4) {
        for (ch in channels) {
            ch?.graphBuffer?.setSeriesHistoryDataPoints(samplingRate * historySeconds)
        }
    }

    private fun loadRawFile(file: File): ByteArray {
        val inputStream = FileInputStream(file)
        try {
            return inputStream.readBytes()
        } catch (e: IOException) {
            Log.e(TAG, "IOException: $e")
            throw e
        } finally {
            inputStream.close()
        }
    }

    private fun parsePacketReceivedData(data: ByteArray): IntArray {
        val nSamples = data.size / 2
        val packetData = IntArray(nSamples)
        for (i in 0 until nSamples) {
            packetData[i] = data[2 * i].toInt()
        }
        return packetData
    }

    private fun parseRawData(data: ByteArray): DoubleArray {
        val nSamples = data.size / 2
        val channelData = DoubleArray(nSamples)
        for (i in 0 until nSamples) {
            channelData[i] = bytesToDouble16bit(data[2 * i], data[2 * i + 1])
        }
        return channelData
    }

    // TODO: convertFilesToCSV() not yet implemented
//    fun convertFilesToCSV(): DataSaverRaw? {
//
//    }

    fun incrementTotalDataPoints(channelNumber: Int, nSamples: Int) {
        if (channelNumber == 1) {
            totalDataPointsReceived += nSamples
        }
    }

    fun tmp_print_double_array(da: DoubleArray, aname: String = "newdata", size: Int): String {
        var str = "${aname}[$size]:["
        for (i in da.indices) {
            str += "${da[i]}"
            if (i != da.size-1) {
                str += ", "
            }
        }
        str += "]\n"
        return str
    }

    fun writeDataPoint(packetTimestamp: Double, adjustedTimestamp: Double, datapoint: Double) {
        ppgFile?.writeLine("$packetTimestamp,$adjustedTimestamp,$datapoint")
    }

    // TODO: Pass mean RTT
    fun handleNewData(packet: ByteArray, rttMeanMillis: Double, packetTimestamp: Double, dataBits: Int = 16): Int {
        if (dataBits != 16 || packet.size <= offset || (packet.size - offset) % 2 != 0) return 0
        val channelNumber = if (offset > 1) packet[1].toUByte().toInt() else 1
        if (channelNumber !in 1..channels.size || samplingInterval <= 0) return 0
        val channelIndex = channelNumber - 1
        if (packetSize != 0 && packet.size != packetSize) {
            timingFile?.writeLine("# rejected_packet_size_change\t$packetTimestamp\t${packet.size}")
            return 0
        }
        val timing = timelines[channelIndex].accept(packet[0].toUByte().toInt(),
            (packet.size - offset) / 2, packetTimestamp, rttMeanMillis)
        handleNewPacket(packet)
        val nPacketsMissed = timing.missingPackets
        if (nPacketsMissed > 0) {
            val sampleSize = if (dataBits == 16) 2 else 3
            val nSamples = (nPacketsMissed * (packet.size - offset)) / sampleSize
            // Missing samples are gaps, not measured zeros.
            val doubleArrayTemp = DoubleArray(nSamples) { Double.NaN }
            channels[channelIndex]?.graphBuffer?.addToBuffer(doubleArrayTemp)
            channels[channelIndex]!!.packetCounterForGraph += nPacketsMissed
        }

        if (dataBits == 16) {
            val halfRtt = (rttMeanMillis / 1000.0) / 2.0 // convert ms to seconds
            val nSamples = (packet.size - offset) / 2
            timingFile?.writeLine("$streamId\t$channelNumber\t${packet[0].toUByte()}\t${timing.firstIndex}\t$nSamples\t${1.0 / samplingInterval}\t$packetTimestamp\t${timing.firstTime}\t${packetTimestamp - halfRtt - nSamples * samplingInterval}\t$rttMeanMillis\t$nPacketsMissed\t${timing.status}\tarrival_rate_slew_v2\t${timing.estimatedHz}\t${timing.intervalSeconds}\t${timing.nominalFirstTime}\t${timing.rateStatus}")
            val doubleArrayTemp = DoubleArray(nSamples)
            for (i in 0 until nSamples) {
                doubleArrayTemp[i] = bytesToDouble16bit(packet[offset + 2 * i], packet[offset + 2 * i + 1], msbFirst = false)
                if (channelNumber == 1) {
                    // Keep later BLE arrival jitter out of the estimated sample timeline.
                    val adjustedTimestamp = timing.firstTime + i * timing.intervalSeconds
                    writeDataPoint(packetTimestamp, adjustedTimestamp, doubleArrayTemp[i])
                }
            }
            channels[channelIndex]?.graphBuffer?.addToBuffer(doubleArrayTemp)
            incrementTotalDataPoints(channelNumber, nSamples)
        }
        channels[channelIndex]!!.packetCounterForGraph += 1
        if (timing.firstTime.isNaN() && !timingWarningReported) {
            timingWarningReported = true
            return -1
        }
        return nPacketsMissed
    }

    fun saveAndResetBuffer(chIdx: Int) {
        channels[chIdx]?.graphBuffer?.resetBuffer()
        channels[chIdx]?.packetCounterForGraph = 0
    }

    companion object {
        fun bytesToDouble24bit(a1: Byte, a2: Byte, a3: Byte, gain: Double = 12.0, msbFirst: Boolean = true): Double {
            val unsigned = unsignedBytesToInt(a1, a2, a3, msbFirst)
            val signed = unsignedToSigned24bit(unsigned).toDouble()
            return signed / 8388607.0 / gain * 2.42
        }
        // TODO: Interpret int16 as a double
        fun bytesToDouble16bit(
                a1: Byte,
                a2: Byte,
                msbFirst: Boolean = true,
        ): Double {
            val unsigned = unsignedBytesToInt(a1, a2, msbFirst)
            val signed = unsignedToSigned16bit(unsigned).toDouble()
            return signed / 32767.0
        }

        private val TAG = PPGData::class.java.simpleName
    }
}
