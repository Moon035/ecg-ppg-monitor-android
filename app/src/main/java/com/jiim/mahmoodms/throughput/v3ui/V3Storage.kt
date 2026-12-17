package com.jiim.mahmoodms.throughput.v3ui

import android.content.Context
import java.io.File

object V3Storage {
    fun recordings(context: Context): File = context.getExternalFilesDir("BioIES-v3") ?: context.filesDir
    fun analysis(context: Context): File = File(context.getExternalFilesDir(null) ?: context.filesDir,"BioIES-v3-analysis")
}
