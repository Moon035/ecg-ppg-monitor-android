package com.jiim.mahmoodms.throughput.v3ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.jiim.mahmoodms.throughput.protocol.V3LiveBuffer
import com.jiim.mahmoodms.throughput.protocol.PpgAdcMetadata
import com.jiim.mahmoodms.throughput.protocol.PpgSessionConfig
import com.jiim.mahmoodms.throughput.protocol.V3TimingPolicy
import com.jiim.mahmoodms.throughput.SensorGroupPolicy

class V3PreviewPanel(context: Context) : ScrollView(context) {
    private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val panels = linkedMapOf<String,V3WaveformView>()
    private val filters = EcgFilterControls(context) { panels.values.forEach { it.invalidate() } }
    private val names = linkedMapOf<String,String>()
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var originNs = SystemClock.elapsedRealtimeNanos()
    private var frameNs = originNs
    private var columns = 1
    private var graphHeightDp = 260
    private val redraw = object : Runnable {
        override fun run() {
            if (!running) return
            frameNs = SystemClock.elapsedRealtimeNanos()
            panels.values.forEach { it.refresh() }
            handler.postDelayed(this,V3TimingPolicy.DISPLAY_INTERVAL_MS)
        }
    }
    init {
        setBackgroundColor(Color.rgb(241,245,249))
        isFillViewport = true
        addView(rows)
        rebuild()
    }
    fun prepare(addresses: List<String>) {
        addresses.take(SensorGroupPolicy.MAX_DEVICES).forEach {
            if(it !in panels) attach(it,V3LiveBuffer()) { "NEW" }
        }
    }
    fun beginRecording(startNs: Long = SystemClock.elapsedRealtimeNanos()) {
        originNs = startNs
        frameNs = SystemClock.elapsedRealtimeNanos()
    }
    fun attach(address: String, buffer: V3LiveBuffer, name: String = address, phase: () -> String) {
        if(address !in panels && panels.size >= SensorGroupPolicy.MAX_DEVICES) return
        names[address] = name
        val number = panels.keys.indexOf(address).let { if(it < 0) panels.size + 1 else it + 1 }
        panels[address] = V3WaveformView(context,"$name $address",buffer,phase,{ frameNs },{ originNs },number,{ filters.mode }).apply {
            contentDescription = "Sensor $number. Tap for device details."
            setOnClickListener {
                val snapshot = buffer.snapshot()
                val rawMin = snapshot.points.minOfOrNull { it.value }
                val rawMax = snapshot.points.maxOfOrNull { it.value }
                val isPpg = snapshot.format == 2 || buffer.ppgAdcMetadata != null || name.contains("ppg", true)
                val profile = buffer.ppgAdcMetadata?.let { "${it.resolution}-bit, gain ${when(it.gain) { 1 -> "1/6"; 2 -> "1/4"; 3 -> "1/2"; else -> "unknown" }} (${buffer.ppgMetadataSource})" } ?: "unknown"
                val usesVdd = buffer.ppgAdcMetadata?.usesSupplyReference == true
                val vddDetail = if (usesVdd) {
                    val measuredVdd = buffer.ppgMeasuredVdd
                    if (measuredVdd != null) "\nVDD: $measuredVdd V (measured, entered manually)"
                    else "\nVDD: ${PpgSessionConfig.NOMINAL_VDD} V (nominal)"
                } else ""
                val endpoints = buffer.ppgEndpointSummary
                val endpointsDetail = when {
                    endpoints != null -> "\n\nADC endpoints (${endpoints.samples} recorded samples)\n" +
                        "At or below 0: ${endpoints.atOrBelowZero}\n" +
                        "At or above ${endpoints.maximumCode}: ${endpoints.atOrAboveMaximum}"
                    isPpg && phase() in setOf("CLOSED", "FAILED") && snapshot.total > 0 ->
                        "\n\nADC endpoint summary unavailable"
                    else -> ""
                }
                val dialog = AlertDialog.Builder(context).setTitle("Sensor $number")
                    .setMessage("$name\n$address\n\nSamples: ${snapshot.total}\nRaw range: ${rawMin ?: "—"} to ${rawMax ?: "—"}" +
                        (if (isPpg) "\n\nADC: $profile$vddDetail" else "") + endpointsDetail)
                    .setPositiveButton("OK",null)
                if (usesVdd && !buffer.ppgMetadataLocked && phase() == "READY") {
                    dialog.setNegativeButton("Set measured VDD") { _, _ ->
                        editMeasuredVdd(buffer, phase)
                    }
                }
                if (isPpg && buffer.ppgMetadataSource != "device" && !buffer.ppgMetadataLocked && phase() == "READY") {
                    dialog.setNeutralButton("Set ADC profile") { _, _ ->
                        val choices = arrayOf("14-bit: internal 0.6 V, gain 1/6", "12-bit: VDD/4, gain 1/4 (assumes 3.3 V)", "12-bit: VDD/4, gain 1/2 (assumes 3.3 V)")
                        AlertDialog.Builder(context).setTitle("Select the verified PPG firmware profile")
                            .setItems(choices) { _, which ->
                                if (!buffer.ppgMetadataLocked && phase() == "READY") {
                                    buffer.ppgAdcMetadata = when (which) { 0 -> PpgAdcMetadata(14,1,1); 1 -> PpgAdcMetadata(12,2,2); else -> PpgAdcMetadata(12,2,3) }
                                    buffer.ppgMetadataSource = "manual"
                                    panels[address]?.invalidate()
                                }
                            }.setNegativeButton("Cancel", null).show()
                    }
                }
                dialog.show()
            }
        }
        rebuild()
    }

    private fun editMeasuredVdd(buffer: V3LiveBuffer, phase: () -> String) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "Measured VDD in volts"
            setText(buffer.ppgMeasuredVdd?.toString().orEmpty())
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle("Measured PPG VDD")
            .setMessage("Enter the voltage measured on this sensor. Leave it blank to use the nominal 3.3 V.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (buffer.ppgMetadataLocked || phase() != "READY") {
                    dialog.dismiss()
                    return@setOnClickListener
                }
                val value = input.text.toString().trim().replace(',', '.')
                val measured = value.toDoubleOrNull()
                if (value.isNotEmpty() && (measured == null || !PpgSessionConfig.validMeasuredVdd(measured))) {
                    input.error = "Enter a voltage from 1.7 to 3.6 V"
                    return@setOnClickListener
                }
                buffer.ppgMeasuredVdd = measured
                dialog.dismiss()
            }
        }
        dialog.show()
    }
    private fun rebuild() {
        rows.removeAllViews()
        if (names.values.any { it.contains("ecg",true) || it.contains("exg",true) || it.contains("ads1292",true) }) {
            rows.addView(filters)
        }
        panels.values.forEach { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        val dp = resources.displayMetrics.density
        panels.values.toList().chunked(columns).forEach { chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { view ->
                row.addView(view,LinearLayout.LayoutParams(0,(graphHeightDp*dp).toInt(),1f).apply {
                    setMargins((6*dp).toInt(),(6*dp).toInt(),(6*dp).toInt(),(6*dp).toInt())
                })
            }
            rows.addView(row)
        }
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val next = if(MeasureSpec.getSize(widthMeasureSpec)/density >= 720) 2 else 1
        val rowCount = maxOf(1, (panels.size + next - 1) / next)
        val controlsHeight = if (filters.parent != null) 112 else 0
        val height = maxOf(240, ((MeasureSpec.getSize(heightMeasureSpec)/density-controlsHeight)/rowCount).toInt() - 12)
        if(next!=columns || height!=graphHeightDp) { columns=next; graphHeightDp=height; rebuild() }
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }
    fun resume() { if (!running) { running = true; handler.post(redraw) } }
    fun clear() {
        pause()
        panels.keys.toList().forEach { attach(it,V3LiveBuffer(),names[it] ?: it) { "DISCONNECTED" } }
    }
    fun showInformation() {
        AlertDialog.Builder(context).setTitle("Graph information")
            .setMessage("Time (s): shared tablet time, last 5 seconds.\nPPG ADC settings are read from compatible firmware; otherwise tap the sensor to choose its verified profile. Unknown settings display ADC counts and CSV voltage is unavailable. For VDD/4 profiles, tap the sensor before recording to enter its measured VDD. Blank uses nominal 3.3 V.\n\nVisual alignment alone does not verify synchronization. Original samples and timing records are preserved.")
            .setPositiveButton("OK",null).show()
    }
    fun pause() { running = false; handler.removeCallbacks(redraw) }
    override fun onDetachedFromWindow() { pause(); super.onDetachedFromWindow() }
}
