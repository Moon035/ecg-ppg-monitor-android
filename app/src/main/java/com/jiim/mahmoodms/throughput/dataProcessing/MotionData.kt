package com.jiim.mahmoodms.throughput.dataProcessing

import android.graphics.Color
import android.util.Log
import com.jiim.mahmoodms.throughput.DataSaverRaw
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.*

class MotionData(
    addressMac: String,
    uuid: UUID,
    samplingRate: Int = 50,
    MSBFirst: Boolean = true,
    offset: Int = 1
) :
        BaseDataCollector(addressMac, uuid, offset, dataType = DataSaverRaw.DataTypes.IMU) {
    var dataBufferAccX: DataBuffer =
            DataBuffer(true, samplingRate, 8 * samplingRate, "AccX", Color.RED)
    var dataBufferAccY: DataBuffer =
            DataBuffer(false, samplingRate, 8 * samplingRate, "AccY", Color.GREEN)
    var dataBufferAccZ: DataBuffer =
            DataBuffer(false, samplingRate, 8 * samplingRate, "AccZ", Color.BLUE)
    var dataBufferGyrX: DataBuffer =
            DataBuffer(false, samplingRate, 8 * samplingRate, "GyrX", Color.RED)
    var dataBufferGyrY: DataBuffer =
            DataBuffer(false, samplingRate, 8 * samplingRate, "GyrY", Color.GREEN)
    var dataBufferGyrZ: DataBuffer =
            DataBuffer(false, samplingRate, 8 * samplingRate, "GyrZ", Color.BLUE)
    // Counters
    var totalDataPointsReceived = 0
    var packetCounterForGraph = 0
    // Data for CSV export:
    private var parsedData: Array<DoubleArray?> = arrayOfNulls(6) // acc x,y,z, gyr x,y,z

    // Parameters
    init {
        Companion.MSBFirst = MSBFirst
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

    private fun parseRawData(bytes: ByteArray) {
        val nSamples = bytes.size / 12
        for (i in parsedData.indices) { parsedData[i] = DoubleArray(nSamples) }
        for (i in 0 until nSamples) {
            parsedData[0]?.set(i, bytesToDoubleMPUAccel(bytes[12 * i + 0], bytes[12 * i + 1]))
            parsedData[1]?.set(i, bytesToDoubleMPUAccel(bytes[12 * i + 2], bytes[12 * i + 3]))
            parsedData[2]?.set(i, bytesToDoubleMPUAccel(bytes[12 * i + 4], bytes[12 * i + 5]))
            parsedData[3]?.set(i, bytesToDoubleMPUGyro(bytes[12 * i + 6], bytes[12 * i + 7]))
            parsedData[4]?.set(i, bytesToDoubleMPUGyro(bytes[12 * i + 8], bytes[12 * i + 9]))
            parsedData[5]?.set(i, bytesToDoubleMPUGyro(bytes[12 * i + 10], bytes[12 * i + 11]))
        }
    }

    private fun parsePacketReceivedData(data: ByteArray): IntArray {
        val nSamples = data.size/12
        val packetData = IntArray(nSamples)
        for (i in 0 until nSamples) {
            packetData[i] = data[12 * i].toInt()
        }
        return packetData
    }

    fun convertFilesToCSV(): DataSaverRaw? {
        if (!channelActive[0]) return null
        var sessionTimestamp = ""
        sessionTimestamp = channels[0]?.fileRaw?.sessionTimestamp.toString()
        val file = channels[0]?.fileRaw?.getFileHandle()
        if (file == null) {
            Log.e(TAG, "CRITICAL ERROR! file is null!")
            return null
        }
        val rawBytes = loadRawFile(file)
        if (file.length().toInt() != rawBytes.size) {
            Log.e(TAG, "Error! Size mismatch on fileRead")
        }
        val filePacketReceived = channels[0]?.filePacketReceived?.getFileHandle() ?: return null
        val packetReceivedBytes = loadRawFile(filePacketReceived)
        if (filePacketReceived.length().toInt() != rawBytes.size) {
            Log.e(TAG, "Error! Size mismatch on fileRead")
        }
        parseRawData(rawBytes)
        val parsedPacketReceivedData = parsePacketReceivedData(packetReceivedBytes)
        val dataSaverCSV = DataSaverRaw("jiim-proto-csv", dataType, mAddress, ext = "csv")
        if (parsedData[0]!!.size != parsedPacketReceivedData.size) {
            Log.e(TAG, "ERROR: Parsed data: size mismatch! ${parsedData[0]!!.size}, ${parsedPacketReceivedData.size}")
        }
        dataSaverCSV.initialize(sessionTimestamp)
        // Write header
        dataSaverCSV.write("Timestamp,Acc X,Acc Y,Acc Z,Gyro X,Gyro Y,Gyro Z,Packet Rcvd\n") // Markers?
        // Write Data
        if (parsedData[0] == null) return null
        var timestamp = 0.0
        val increment = dataBufferAccX.increment
        for (i in parsedData[0]!!.indices) {
            dataSaverCSV.write("%.4f".format(timestamp))
            for (j in parsedData.indices) {
                val dataStringDouble = "%.12f".format(parsedData[j]?.get(i))
                dataSaverCSV.write(",$dataStringDouble") // TODO[FIX]: packet received / lost
            }
            dataSaverCSV.write(",${parsedPacketReceivedData[i]}\n")
            timestamp += increment
        }

        dataSaverCSV.close()
        return dataSaverCSV
    }

    fun updateSamplingRate(samplingRate: Int) {
        Log.e(TAG, "[MotionData] Updating sampling rate to ${samplingRate}")
        dataBufferAccX.resetSession()
        dataBufferAccX.updateSamplingRate(samplingRate)
        dataBufferAccY.resetSession()
        dataBufferAccY.updateSamplingRate(samplingRate)
        dataBufferAccZ.resetSession()
        dataBufferAccZ.updateSamplingRate(samplingRate)
        dataBufferGyrX.resetSession()
        dataBufferGyrX.updateSamplingRate(samplingRate)
        dataBufferGyrY.resetSession()
        dataBufferGyrY.updateSamplingRate(samplingRate)
        dataBufferGyrZ.resetSession()
        dataBufferGyrZ.updateSamplingRate(samplingRate)
    }

    fun updateSeriesHistoryCount(samplingRate: Int, historySeconds: Int = 4) {
        dataBufferAccX.setSeriesHistoryDataPoints(samplingRate * historySeconds)
        dataBufferAccY.setSeriesHistoryDataPoints(samplingRate * historySeconds)
        dataBufferAccZ.setSeriesHistoryDataPoints(samplingRate * historySeconds)
        dataBufferGyrX.setSeriesHistoryDataPoints(samplingRate * historySeconds)
        dataBufferGyrY.setSeriesHistoryDataPoints(samplingRate * historySeconds)
        dataBufferGyrZ.setSeriesHistoryDataPoints(samplingRate * historySeconds)
    }

    enum class DataFormat {
        accel_xyz,
        gyro_xyz,
        accelxyz_gyroxyz
    }

    fun handleNewData(packet: ByteArray,
                      format: DataFormat = DataFormat.accelxyz_gyroxyz): Int {
        val nPacketsMissed = handleNewPacket(packet)
        if (nPacketsMissed > 0) {
            val nSamples = (nPacketsMissed * (packet.size - offset)) / 12
            val tempDoubleArrayAccX = DoubleArray(nSamples)
            val tempDoubleArrayAccY = DoubleArray(nSamples)
            val tempDoubleArrayAccZ = DoubleArray(nSamples)
            val tempDoubleArrayGyrX = DoubleArray(nSamples)
            val tempDoubleArrayGyrY = DoubleArray(nSamples)
            val tempDoubleArrayGyrZ = DoubleArray(nSamples)
            this.dataBufferAccX.addToBuffer(tempDoubleArrayAccX)
            this.dataBufferAccY.addToBuffer(tempDoubleArrayAccY)
            this.dataBufferAccZ.addToBuffer(tempDoubleArrayAccZ)
            this.dataBufferGyrX.addToBuffer(tempDoubleArrayGyrX)
            this.dataBufferGyrY.addToBuffer(tempDoubleArrayGyrY)
            this.dataBufferGyrZ.addToBuffer(tempDoubleArrayGyrZ)
            totalDataPointsReceived += nSamples
            packetCounterForGraph += nPacketsMissed
        }
        // TODO: Implement accel_xyz, gyro_xyz
        if (format == DataFormat.accelxyz_gyroxyz) {
            val tempDoubleArrayAccX = DoubleArray(packet.size / 12)
            val tempDoubleArrayAccY = DoubleArray(packet.size / 12)
            val tempDoubleArrayAccZ = DoubleArray(packet.size / 12)
            val tempDoubleArrayGyrX = DoubleArray(packet.size / 12)
            val tempDoubleArrayGyrY = DoubleArray(packet.size / 12)
            val tempDoubleArrayGyrZ = DoubleArray(packet.size / 12)
            for (i in 0 until packet.size / 12) {
                tempDoubleArrayAccX[i] = bytesToDoubleMPUAccel(packet[offset + 12 * i + 0], packet[offset + 12 * i + 1])
                tempDoubleArrayAccY[i] = bytesToDoubleMPUAccel(packet[offset + 12 * i + 2], packet[offset + 12 * i + 3])
                tempDoubleArrayAccZ[i] = bytesToDoubleMPUAccel(packet[offset + 12 * i + 4], packet[offset + 12 * i + 5])
                tempDoubleArrayGyrX[i] = bytesToDoubleMPUGyro(packet[offset + 12 * i + 6], packet[offset + 12 * i + 7])
                tempDoubleArrayGyrY[i] = bytesToDoubleMPUGyro(packet[offset + 12 * i + 8], packet[offset + 12 * i + 9])
                tempDoubleArrayGyrZ[i] = bytesToDoubleMPUGyro(packet[offset + 12 * i + 10], packet[offset + 12 * i + 11])
            }
            this.dataBufferAccX.addToBuffer(tempDoubleArrayAccX)
            this.dataBufferAccY.addToBuffer(tempDoubleArrayAccY)
            this.dataBufferAccZ.addToBuffer(tempDoubleArrayAccZ)
            this.dataBufferGyrX.addToBuffer(tempDoubleArrayGyrX)
            this.dataBufferGyrY.addToBuffer(tempDoubleArrayGyrY)
            this.dataBufferGyrZ.addToBuffer(tempDoubleArrayGyrZ)
            totalDataPointsReceived += packet.size / 12
        }
        packetCounterForGraph += 1
        return nPacketsMissed
    }

    fun clearAllPlots() {
        this.dataBufferAccX.clearPlot()
        this.dataBufferAccY.clearPlot()
        this.dataBufferAccZ.clearPlot()
        this.dataBufferGyrX.clearPlot()
        this.dataBufferGyrY.clearPlot()
        this.dataBufferGyrZ.clearPlot()
    }

    fun setGyroRange(range: Double) {
        gyroRange = range
    }

    fun setAccelRange(range: Double) {
        accelRange = range
    }

    fun setMSB(msb: Boolean) {
        MSBFirst = msb
    }

    fun saveAndResetBuffers() {
        this.dataBufferAccX.resetBuffer()
        this.dataBufferAccY.resetBuffer()
        this.dataBufferAccZ.resetBuffer()
        this.dataBufferGyrX.resetBuffer()
        this.dataBufferGyrY.resetBuffer()
        this.dataBufferGyrZ.resetBuffer()
        packetCounterForGraph = 0
    }

    companion object {
        private var MSBFirst: Boolean = false
        var gyroRange = 4000.0
        var accelRange = 16.0

        fun bytesToDoubleMPUAccel(a1: Byte, a2: Byte): Double {
            val unsigned: Int = unsignedBytesToInt(a1, a2, MSBFirst)
            return unsignedToSigned16bit(unsigned).toDouble() / 32767.0 * accelRange
        }

        fun bytesToDoubleMPUGyro(a1: Byte, a2: Byte): Double {
            val unsigned: Int = unsignedBytesToInt(a1, a2, MSBFirst)
            return unsignedToSigned16bit(unsigned).toDouble() / 32767.0 * gyroRange
        }

        private val TAG = MotionData::class.java.simpleName
    }
}