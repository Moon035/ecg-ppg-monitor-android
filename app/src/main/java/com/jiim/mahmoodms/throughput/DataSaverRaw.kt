package com.jiim.mahmoodms.throughput

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Saves binary files
 */
class DataSaverRaw(val projectName: String, val dataType: DataTypes, addressMac: String, private var channelNumber: Int = 0,
                   private var ext: String = "bin") {
    // Constants:
    private val macAddressRaw: String = addressMac.replace(":", "")
    private val macAddressShort = macAddressRaw.substring(macAddressRaw.length - 4)
    // Variables:
    private var filename: String = ""
    private var outputStream: FileOutputStream? = null
    private var file: File? = null
    private var initialized = false
    private var bytesWritten = 0
    var sessionTimestamp: String = ""
    // For files that have been flushed and closed
    private var fileSaved = false
    private var completedFile: File? = null

    // NOTE: Does not automatically generate file; must call initialize()
    fun initialize(timestamp: String) {
        // Clean out prior session:
        fileSaved = false
        completedFile = null
        // Init New File
        if (initialized) {
            close()
        }
        sessionTimestamp = timestamp
        val sessionFolder = "Session_${sessionTimestamp}"
        filename = if (channelNumber != 0) {
            "${dataType}${channelNumber}_${macAddressShort}_${sessionTimestamp}.$ext"
        } else {
            "${dataType}_${macAddressShort}_${sessionTimestamp}.$ext"
        }
        val root = Environment.getExternalStorageDirectory()
        if (root.canWrite()) {
            val dir = File("${root.absolutePath}/$projectName/$sessionFolder")
            val result = dir.mkdirs()
            Log.d(TAG, "Creating dir: $dir, success: $result")
            file = File(dir, filename)
            Log.d(TAG, "Creating file: $filename in $dir")
            if (file!!.exists() && file!!.isDirectory) {
                // Should never happen!
                Log.d(TAG, "File: ${file.toString()} already exists!")
                initialized = false
                return
            }
            outputStream = FileOutputStream(file)
            initialized = true
        }
    }

    fun writeLine(string: String) {
        if (initialized) {
            val stringToWrite = string + "\n"
            val stringBytes = stringToWrite.toByteArray()
            outputStream?.write(stringBytes)
            bytesWritten += stringBytes.size
        }
    }

    fun write(string: String) {
        if (initialized) {
            val stringBytes = string.toByteArray()
            outputStream?.write(stringBytes)
            bytesWritten += stringBytes.size
        }
    }

    fun write(data: ByteArray) {
        if (initialized) {
            outputStream?.write(data)
            bytesWritten += data.size
        }
    }

    fun close() {
        if (initialized) {
            outputStream?.flush()
            outputStream?.close()
            if (bytesWritten > 0) {
                fileSaved = true
                // Move file handle to completed
                completedFile = file
                file = null
            } else {
                fileSaved = false
            }
            initialized = false
        }
    }

    fun getFileHandle(): File? {
        if (fileSaved) {
            return completedFile
        }
        return null
    }

    fun getUriForFile(context: Context): Uri? {
        if (getFileHandle() != null) {
            val uii = FileProvider.getUriForFile(
                context, context.packageName + ".provider",
                getFileHandle()!!)
            return uii
        }
        return null
    }

    enum class DataTypes {
        None, Log,
        ExG, IMU, PPG, Impedance,
        CTRL, Session_Info,
        Sync_Info,
        ExG_PacketsReceived,
        IMU_PacketsReceived
    }

    companion object {
        private val TAG = DataSaverRaw::class.java.simpleName
    }
}