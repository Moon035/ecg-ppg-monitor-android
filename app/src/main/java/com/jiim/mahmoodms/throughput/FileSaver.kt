package com.jiim.mahmoodms.throughput

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

class FileSaver(val projectName: String, val dataType: DataSaverRaw.DataTypes,
                var timestamp: String, var address: String = "", var deviceName: String = "",
                var ext: String = "csv", private val enabled: Boolean = true) {
    private var filename: String = ""
    private var outputStream: FileOutputStream? = null
    private var file: File? = null
    private var initialized = false
    private var bytesWritten = 0

    private var fileSaved = false
    private var completedFile: File? = null

    init {
        initialize()
    }

    // having this separate allows us to re-init at any point while still accessing completedFile.
    fun initialize() {
        if (!enabled) return
        // Clean out prior session:
        fileSaved = false
        completedFile = null
        // Init New File
        if (initialized) {
            close()
        }
        bytesWritten = 0
        val sessionFolder = "Session_${timestamp}"
        filename = if (address.isEmpty() || deviceName.isEmpty()) {
            "${dataType}_${timestamp}.${ext}"
        } else {
            val addressWithoutColons = address.replace(":", "")
            "${dataType}_${deviceName}_${addressWithoutColons}_${timestamp}.${ext}"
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
        if (!initialized) return
        val stringToWrite = (string + "\n").toByteArray()
        outputStream?.write(stringToWrite)
        bytesWritten += stringToWrite.size
    }

    fun write(string: String) {
        write(string.toByteArray())
    }

    fun write(bytes: ByteArray) {
        if (!initialized) return
        outputStream?.write(bytes)
        bytesWritten += bytes.size
    }

    fun close() {
        if (!initialized) return
        outputStream?.flush()
        outputStream?.close()
        if (bytesWritten > 0) {
            fileSaved = true
            completedFile = file
            file = null
        }
        initialized = false
    }

    fun getCompletedFile(): File? {
        return completedFile
    }

    fun getUriForFile(context: Context): Uri? {
        if (getCompletedFile() == null) return null
        val uii = FileProvider.getUriForFile(context, context.packageName + ".provider",
            getCompletedFile()!!)
        return uii
    }

    companion object {
        private val TAG = FileSaver::class.java.simpleName
    }
}
