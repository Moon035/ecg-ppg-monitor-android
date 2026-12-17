package com.jiim.mahmoodms.throughput.v3ui

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper

// Collect cascading sensor failures into one dialog, with primary errors first.
class V3ErrorPopup(private val activity: Activity) {
    private val handler = Handler(Looper.getMainLooper())
    private val errors = linkedSetOf<String>()
    private var dialog: AlertDialog? = null
    private val show = Runnable {
        if (!activity.isFinishing && !activity.isDestroyed && errors.isNotEmpty()) {
            val ordered = errors.sortedBy { "group-cancelled" in it }
            val message = V3Display.errorSummary(ordered.first()) +
                if (ordered.size > 1) "\n\nMore information in Details." else ""
            if(dialog?.isShowing == true) dialog?.setMessage(message)
            else dialog = AlertDialog.Builder(activity).setTitle("Sensor needs attention")
                .setMessage(message).setPositiveButton("OK", null)
                .setNeutralButton("Details") { _, _ ->
                    AlertDialog.Builder(activity).setTitle("Recording diagnostics")
                        .setMessage(ordered.joinToString("\n\n")).setPositiveButton("OK", null).show()
                }.create().also {
                    it.setOnDismissListener { errors.clear(); dialog = null }
                    it.show()
                }
        }
    }
    fun report(message: String) {
        errors.add(message.substringBefore(" — "))
        handler.removeCallbacks(show)
        handler.postDelayed(show,300)
    }
    fun close() { handler.removeCallbacks(show); dialog?.dismiss(); errors.clear() }
}
