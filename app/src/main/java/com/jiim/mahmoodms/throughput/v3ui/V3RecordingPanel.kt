package com.jiim.mahmoodms.throughput.v3ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class V3RecordingPanel(context: Context) : LinearLayout(context) {
    val preview = V3PreviewPanel(context)
    val record = Button(context).apply { isAllCaps = false; textSize = 16f }
    val connection = Button(context).apply { isAllCaps = false; textSize = 14f }
    private val status = TextView(context).apply {
        textSize = 16f
        setTextColor(Color.rgb(51, 65, 85))
        setPadding(dp(8), 0, dp(12), 0)
        maxLines = 2
    }
    private var displayed: V3RecordingState? = null
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    init {
        orientation = VERTICAL
        setBackgroundColor(Color.rgb(241, 245, 249))
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        bar.addView(status, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(connection, LayoutParams(dp(120), dp(52)))
        bar.addView(record, LayoutParams(dp(180), dp(52)).apply { marginStart = dp(8) })
        addView(bar)
        addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }
    fun render(state: V3RecordingState) {
        if (displayed == state) return
        displayed = state
        status.text = state.status
        record.text = state.recordLabel
        record.isEnabled = state.recordEnabled
        record.setTextColor(if (state.recordEnabled) Color.WHITE else Color.rgb(100, 116, 139))
        record.backgroundTintList = ColorStateList.valueOf(when {
            !state.recordEnabled -> Color.rgb(226, 232, 240)
            state.recordLabel == "Stop" -> Color.rgb(185, 28, 28)
            else -> Color.rgb(29, 78, 216)
        })
        connection.text = state.connectionLabel
        connection.isEnabled = state.connectionEnabled
        connection.alpha = if (state.connectionEnabled) 1f else 0.4f
    }
}
