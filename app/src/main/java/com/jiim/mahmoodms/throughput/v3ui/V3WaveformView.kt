package com.jiim.mahmoodms.throughput.v3ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import com.jiim.mahmoodms.throughput.protocol.PpgSessionConfig
import com.jiim.mahmoodms.throughput.protocol.V3LiveBuffer
import java.util.Locale

// Shared host-time mapping; no per-device sample-count alignment.
class V3WaveformView(context: Context, private val label: String,
                     private val buffer: V3LiveBuffer, private val phase: () -> String,
                     private val frame: () -> Long = { SystemClock.elapsedRealtimeNanos() },
                     private val origin: () -> Long = { 0L },
                     private val sensorNumber: Int = 1,
                     private val filterMode: () -> EcgDisplayFilter.Mode = { EcgDisplayFilter.Mode.RAW }) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var lastActiveFrame = 0L
    private var lastPhase = ""
    private var lastTotal = -1L
    private var lastStale = false
    fun refresh() {
        val snapshot = buffer.displayState()
        val state = phase()
        val stale = frame() - snapshot.receivedNs > 2_000_000_000L
        val moving = snapshot.size > 0 && !stale && state !in setOf("CLOSED", "FAILED", "DISCONNECTED")
        if (moving || state != lastPhase || snapshot.total != lastTotal || stale != lastStale) invalidate()
        lastPhase = state
        lastTotal = snapshot.total
        lastStale = stale
    }
    private fun dp(v: Float) = v * resources.displayMetrics.density
    private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int) {
        ink.style = Paint.Style.FILL; ink.color = color; ink.textSize = dp(size)
        c.drawText(value, x, y, ink)
    }
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        c.drawColor(Color.WHITE)
        // Extra history lets the notch settle before the visible five seconds.
        val s = buffer.snapshot(8_000_000)
        val state = phase()
        val type = when {
            s.format == 1 || label.contains("ecg",true) || label.contains("exg",true) -> "ECG"
            s.format == 2 || label.contains("ppg",true) -> "PPG"
            else -> "Sensor"
        }
        val accent = if(type == "ECG") Color.rgb(29,78,216) else Color.rgb(194,65,12)
        text(c, "$type $sensorNumber", dp(16f), dp(25f), 16f, Color.rgb(30,41,59))
        val filterLabel = if (s.format != 1) "" else when (filterMode()) {
            EcgDisplayFilter.Mode.RAW -> " · Original"
            EcgDisplayFilter.Mode.HZ60 -> " · 60 Hz filter"
            EcgDisplayFilter.Mode.HZ60_120 -> " · 60 + 120 Hz filter"
        }
        text(c, V3Display.state(state) + filterLabel, dp(16f), dp(46f), 12f,
            if(state == "FAILED") Color.rgb(180,45,45) else Color.rgb(90,105,120))
        val l=dp(82f); val r=width-dp(20f); val t=dp(80f); val b=height-dp(48f)
        if(r<=l || b<=t) return
        if(state !in setOf("CLOSED", "FAILED", "DISCONNECTED") || lastActiveFrame == 0L) lastActiveFrame = frame()
        val end=maxOf(lastActiveFrame,origin()+5_000_000_000L)
        val start=end-5_000_000_000L
        val metadata = buffer.ppgAdcMetadata
        val vdd = buffer.ppgMeasuredVdd ?: PpgSessionConfig.NOMINAL_VDD
        val rawValues = s.points.map { if (s.format == 2) metadata?.voltage(it.value, vdd) ?: it.value.toDouble() else V3Display.volts(it.value,s.format) }.toDoubleArray()
        val valuesForPlot = if (s.format == 1) EcgDisplayFilter.apply(rawValues,
            s.points.map { it.tickUs }.toLongArray(), filterMode()) else rawValues
        val visibleIndices=s.points.indices.filter { s.points[it].mapping?.hostNs?.let { h -> h in start..end } == true }
        val visible=visibleIndices.map { s.points[it] }
        val values=visibleIndices.map { valuesForPlot[it] }
        val min=values.minOrNull() ?: -0.004
        val max=values.maxOrNull() ?: 0.004
        val padding=V3Display.axisPadding(min,max,s.format)
        val low=min-padding; val high=max+padding
        val axis = if (s.format == 2 && metadata == null) "ADC counts (unknown profile)" else "Voltage (V)"
        text(c, axis, l, t-dp(12f), 11f, Color.DKGRAY)
        for(i in 0..4) {
            val y=t+(b-t)*i/4
            ink.color=Color.rgb(228,234,240); ink.strokeWidth=dp(1f)
            c.drawLine(l,y,r,y,ink)
            text(c,V3Display.axisLabel(high-(high-low)*i/4,high-low),dp(8f),y+dp(4f),11f,Color.DKGRAY)
        }
        for(i in 0..5) {
            val x=l+(r-l)*i/5
            ink.color=Color.rgb(228,234,240); c.drawLine(x,t,x,b,ink)
            val seconds=(start-origin())/1e9+i
            text(c,String.format(Locale.US,"%.1f",seconds),x-dp(8f),b+dp(17f),11f,Color.DKGRAY)
        }
        text(c,"Time (s)",(l+r)/2-dp(22f),height-dp(8f),12f,Color.DKGRAY)
        val age=(frame()-s.receivedNs).coerceAtLeast(0)/1_000_000
        val message=when {
            state=="FAILED" && visible.isEmpty() -> "No waveform"
            state=="DISCONNECTED" && visible.isEmpty() -> "Not connected"
            s.points.isEmpty() -> "Waiting for samples"
            visible.isEmpty() -> "Waiting for timing"
            age>2000 && state !in setOf("CLOSED", "FAILED", "DISCONNECTED") -> "No recent samples"
            else -> null
        }
        if(message!=null) {
            text(c,message,l+dp(12f),(t+b)/2,12f,Color.rgb(100,116,139))
            return
        }
        path.reset(); var connected=false
        s.points.forEachIndexed { index, p ->
            val host=p.mapping?.hostNs
            if(host==null) { connected=false; return@forEachIndexed }
            val x=l+((host-start).toDouble()/5e9*(r-l)).toFloat()
            val y=b-((valuesForPlot[index]-low)/(high-low)*(b-t)).toFloat()
            if(connected) path.lineTo(x,y) else path.moveTo(x,y)
            connected=true
        }
        ink.color=accent; ink.style=Paint.Style.STROKE; ink.strokeWidth=dp(1.7f)
        c.save(); c.clipRect(l,t,r,b); c.drawPath(path,ink); c.restore()
        ink.style=Paint.Style.FILL
        if(visible.size > 1 && visible.all { it.value == visible.first().value }) {
            text(c,"Signal unchanged",l+dp(8f),t+dp(18f),11f,Color.DKGRAY)
        }
    }
}
