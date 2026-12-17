package com.jiim.mahmoodms.throughput.v3ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView

/** One visible control for all ECG plots; never changes PPG or saved samples. */
class EcgFilterControls(context: Context, changed: (EcgDisplayFilter.Mode) -> Unit) : LinearLayout(context) {
    var mode = EcgDisplayFilter.Mode.RAW
        private set
    init {
        orientation = VERTICAL
        val dp = resources.displayMetrics.density
        setPadding((16*dp).toInt(),(8*dp).toInt(),(16*dp).toInt(),(6*dp).toInt())
        addView(TextView(context).apply {
            text = "ECG noise filter"; textSize = 15f
            setTypeface(null,Typeface.BOLD); setTextColor(Color.rgb(30,41,59))
        })
        val group = RadioGroup(context).apply { orientation = HORIZONTAL }
        val labels = listOf("Original", "60 Hz", "60 + 120 Hz")
        EcgDisplayFilter.Mode.values().forEachIndexed { index, value ->
            group.addView(RadioButton(context).apply {
                id = android.view.View.generateViewId()
                text = labels[index]; textSize = 14f; minHeight = (48*dp).toInt()
                setTextColor(Color.rgb(30,41,59))
                contentDescription = "ECG noise filter: ${labels[index]}"
                isChecked = index == 0
                setOnCheckedChangeListener { _, checked ->
                    if (checked) { mode = value; changed(value) }
                }
            }, RadioGroup.LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
        }
        addView(group)
        addView(TextView(context).apply {
            text = "Display only · Saved CSV stays original"; textSize = 12f
            setTextColor(Color.rgb(71,85,105))
        })
    }
}
