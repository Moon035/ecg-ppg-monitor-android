package com.jiim.mahmoodms.throughput

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.InstrumentationRegistry
import androidx.test.runner.AndroidJUnit4
import androidx.core.content.FileProvider
import com.jiim.mahmoodms.throughput.protocol.*
import com.jiim.mahmoodms.throughput.v3ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class V3UiSmokeTest {
    @Test fun v3ModeDoesNotCreateEmptyLegacyExports() {
        val saver=FileSaver("V3-DISABLED-TEST",DataSaverRaw.DataTypes.Log,"unused",enabled=false)
        saver.writeLine("must not create a legacy file")
        saver.initialize(); saver.close()
        assertNull(saver.getCompletedFile())
    }
    @Test fun recordingScreenSkipsModeAndSamplingRateDialogs() {
        val intent = Intent(context, DeviceControlActivity::class.java)
            .putExtra(MainActivity.INTENT_DEVICES_KEY, arrayOf("C0:DE:00:00:00:01", "C0:DE:00:00:00:02"))
            .putExtra(MainActivity.INTENT_DEVICES_NAMES, arrayOf("ECG test", "PPG test"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        try {
            instrumentation.runOnMainSync {
                val all = views(activity.window.decorView)
                assertEquals(2, all.filterIsInstance<V3WaveformView>().size)
                assertTrue(all.filterIsInstance<EditText>().isEmpty())
                assertTrue(all.filterIsInstance<Button>().any { it.text == "Start recording" })
                assertFalse(all.filterIsInstance<TextView>().any { it.text.contains("Legacy") || it.text.contains("sampling rate") })
            }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
    @Test fun dashboardShowsOnlyEssentialControlsAndRetainsPlotsOnError() {
        instrumentation.runOnMainSync {
            val panel = V3RecordingPanel(context)
            val origin = SystemClock.elapsedRealtimeNanos() - 5_000_000_000
            panel.preview.beginRecording(origin)
            repeat(2) { device ->
                val buffer = V3LiveBuffer()
                repeat(500) { index ->
                    buffer.append(V3SampleBlock(0,1,0,0,index*10000L,1,device+1,
                        listOf(DeviceSample(0,if(index%100<50) 2000 else 1000))),SystemClock.elapsedRealtimeNanos()) { tick ->
                        V3LiveClock.Mapping(origin+tick*1000,1_000_000,V3LiveClock.Quality.BOUNDED,1)
                    }
                }
                panel.preview.attach("sensor-$device", buffer, if(device==0) "ECG" else "PPG") { "RUN" }
            }
            panel.render(V3RecordingState.from(listOf("sensor-0","sensor-1"),
                mapOf("sensor-0" to V3Phase.RUN,"sensor-1" to V3Phase.RUN),true))
            assertEquals(5,views(panel).filterIsInstance<Button>().size)
            val choices = views(panel).filterIsInstance<android.widget.RadioButton>()
            assertEquals(3, choices.size)
            assertTrue(choices.first().isChecked)
            choices.last().performClick()
            assertTrue(choices.last().isChecked)
            assertFalse(choices.first().isChecked)
            assertFalse(panel.connection.isEnabled)
            assertEquals("Stop",panel.record.text)
            repeat(2) {
                panel.measure(View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1300,View.MeasureSpec.EXACTLY))
                panel.layout(0,0,2400,1300)
            }
            val bitmap=Bitmap.createBitmap(2400,1300,Bitmap.Config.ARGB_8888)
            panel.draw(Canvas(bitmap))
            File(context.filesDir,"v3-dashboard-clean.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
            panel.render(V3RecordingState.from(listOf("sensor-0","sensor-1"),
                mapOf("sensor-0" to V3Phase.FAILED,"sensor-1" to V3Phase.FAILED),false,true,true))
            assertEquals(2,views(panel).filterIsInstance<V3WaveformView>().size)
            assertFalse(panel.record.isEnabled)
            assertEquals("Reconnect",panel.connection.text)
            panel.preview.pause()
        }
    }
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun pickerFilter() = IntentFilter(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        addDataType("*/*")
    }
    private fun views(root: View): List<View> = listOf(root) + if(root is ViewGroup)
        (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
    private fun waitUntil(check: () -> Boolean) {
        val deadline=SystemClock.elapsedRealtime()+10_000
        while(SystemClock.elapsedRealtime()<deadline) {
            var done=false
            instrumentation.runOnMainSync { done=check() }
            if(done) return
            SystemClock.sleep(50)
        }
        fail("UI condition timed out")
    }
    private fun expandAnalysis(activity: Activity) {
        views(activity.window.decorView).filterIsInstance<Button>()
            .single { it.text == "Advanced analysis" }.performClick()
    }
    private fun fixture(): File {
        val directory=File(V3Storage.recordings(context),"group-ui-smoke-${UUID.randomUUID()}/v3-synthetic")
        check(directory.mkdirs())
        val bytes=ByteBuffer.allocate(37).order(ByteOrder.LITTLE_ENDIAN)
            .put(3).put(1).putShort(0).putInt(7).putInt(0).putInt(0).putLong(5_000_000)
            .putShort(1).put(1).put(1).putShort(32).putShort(0).putShort(0).put(42).put(0).put(0).array()
        V3RawRecorder(File(directory,"packets.tsv").bufferedWriter(),File(directory,"samples.tsv").bufferedWriter()).use {
            check(it.confirmStart()); check(it.receive(bytes,5_001_000_000))
        }
        File(directory,"manifest.txt").writeText("protocol=3\ndevice=SYNTHETIC-UI-TEST\nsample_format=1\npackets=1\nsamples=1\nfailure=null\nfinal_state=COUNTS_MATCHED\n")
        File(directory,"clock.tsv").writeText("request_id\thost_send_ns\tdevice_receive_us\tdevice_prepared_us\thost_receive_ns\toffset_lower_ns\toffset_upper_ns\tboot_id\n"+
            (0..2).joinToString("") {
                val tick=it*10_000_000L; val send=tick*1000+1_000_000
                "${it+1}\t$send\t$tick\t$tick\t${send+100_000}\t1000000\t1100000\t${"01".repeat(16)}\n"
            })
        return directory
    }
    private fun open(): Activity {
        val activity=instrumentation.startActivitySync(Intent(context,V3ExportActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitUntil { views(activity.window.decorView).filterIsInstance<Button>().any { it.isEnabled && it.text.toString().startsWith("Save raw") } }
        instrumentation.runOnMainSync {
            val view=activity.window.decorView
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(context.filesDir,"v3-export-smoke.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
        }
        return activity
    }
    @Test fun missingRateBoundIsRejectedOnScreen() {
        val dir=fixture(); val activity=open()
        try {
            instrumentation.runOnMainSync {
                expandAnalysis(activity)
                views(activity.window.decorView).filterIsInstance<Button>().single { it.text.toString().startsWith("Validate") }.performClick()
                assertNotNull(views(activity.window.decorView).filterIsInstance<EditText>().first().error)
            }
        } finally { instrumentation.runOnMainSync { activity.finish() }; dir.parentFile.deleteRecursively() }
    }
    @Test fun analysisSettingsAreHiddenUntilRequested() {
        val dir=fixture(); val activity=open()
        try {
            instrumentation.runOnMainSync {
                assertTrue(views(activity.window.decorView).filterIsInstance<EditText>().all { !it.isShown })
                expandAnalysis(activity)
                assertTrue(views(activity.window.decorView).filterIsInstance<EditText>().all { it.isShown })
            }
        } finally { instrumentation.runOnMainSync { activity.finish() }; dir.parentFile.deleteRecursively() }
    }
    @Test fun rawSaveOpensSystemPickerAndCancelPreservesFiles() {
        val dir=fixture(); val original=File(dir,"samples.tsv").readText(); val activity=open()
        val monitor=instrumentation.addMonitor(pickerFilter(),Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null),true)
        try {
            instrumentation.runOnMainSync {
                views(activity.window.decorView).filterIsInstance<Button>().single { it.text.toString().startsWith("Save raw") }.performClick()
            }
            waitUntil { monitor.hits==1 }
            waitUntil { views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString().startsWith("Save cancelled") } }
            assertEquals(original,File(dir,"samples.tsv").readText())
        } finally { instrumentation.removeMonitor(monitor); instrumentation.runOnMainSync { activity.finish() }; dir.parentFile.deleteRecursively() }
    }
    @Test fun analysisValidatesThenOpensSystemPicker() {
        val dir=fixture(); val activity=open()
        val monitor=instrumentation.addMonitor(pickerFilter(),Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null),true)
        try {
            instrumentation.runOnMainSync {
                expandAnalysis(activity)
                val inputs=views(activity.window.decorView).filterIsInstance<EditText>()
                inputs[0].setText("100"); inputs[1].setText("Synthetic UI test only; not hardware evidence")
                views(activity.window.decorView).filterIsInstance<Button>().single { it.text.toString().startsWith("Validate") }.performClick()
            }
            waitUntil { monitor.hits==1 }
            assertTrue(V3Storage.analysis(context).listFiles()!!.any { File(it,"clock-ranges.tsv").isFile })
        } finally { instrumentation.removeMonitor(monitor); instrumentation.runOnMainSync { activity.finish() }; dir.parentFile.deleteRecursively() }
    }
    @Test fun sixDevicePreviewRendersAndIgnoresSeventhPanel() {
        instrumentation.runOnMainSync {
            val panel=V3PreviewPanel(context)
            val origin = SystemClock.elapsedRealtimeNanos()-5_000_000_000
            panel.beginRecording(origin)
            repeat(7) { device ->
                val buffer=V3LiveBuffer()
                repeat(1250) { index ->
                    buffer.append(V3SampleBlock(0,1,0,0,index*4000L,1,if(device==0) 1 else 2,
                        listOf(DeviceSample(0,if(index%250<125) 2000 else 1000))),SystemClock.elapsedRealtimeNanos()) { tick ->
                        V3LiveClock.Mapping(origin+tick*1000,1_000_000,V3LiveClock.Quality.BOUNDED,1)
                    }
                }
                panel.attach("Synthetic sensor ${device+1}",buffer) { "RUN" }
            }
            assertEquals(6,views(panel).filterIsInstance<V3WaveformView>().size)
            repeat(2) {
                panel.measure(View.MeasureSpec.makeMeasureSpec(2400,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2800,View.MeasureSpec.EXACTLY))
                panel.layout(0,0,2400,2800)
            }
            assertEquals(3,(panel.getChildAt(0) as ViewGroup).childCount)
            views(panel).filterIsInstance<V3WaveformView>().forEach {
                assertTrue("Graph must have visible bounds",it.width>0 && it.height>0)
            }
            val bitmap=Bitmap.createBitmap(2400,2800,Bitmap.Config.ARGB_8888)
            panel.draw(Canvas(bitmap))
            File(context.filesDir,"v3-preview-smoke.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle(); panel.pause()
        }
    }
    @Test fun oneThroughSixPanelsCanBeClearedAndReconnected() {
        instrumentation.runOnMainSync {
            val panel = V3PreviewPanel(context)
            for (count in 1..6) {
                repeat(count) { panel.attach("sensor-$it", V3LiveBuffer()) { "READY" } }
                assertEquals(count, views(panel).filterIsInstance<V3WaveformView>().size)
                panel.attach("sensor-0", V3LiveBuffer()) { "READY" }
                assertEquals(count, views(panel).filterIsInstance<V3WaveformView>().size)
                panel.clear()
                assertEquals(count, views(panel).filterIsInstance<V3WaveformView>().size)
            }
        }
    }
    @Test fun failedAndWaitingSensorsKeepGraphFrames() {
        instrumentation.runOnMainSync {
            val panel=V3PreviewPanel(context)
            panel.prepare(listOf("ECG-01","PPG-02"))
            panel.attach("ECG-01",V3LiveBuffer()) { "FAILED" }
            assertEquals(2,views(panel).filterIsInstance<V3WaveformView>().size)
            panel.measure(View.MeasureSpec.makeMeasureSpec(2000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1100,View.MeasureSpec.EXACTLY))
            panel.layout(0,0,2000,1100)
            panel.measure(View.MeasureSpec.makeMeasureSpec(2000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1100,View.MeasureSpec.EXACTLY))
            panel.layout(0,0,2000,1100)
            val bitmap=Bitmap.createBitmap(2000,1100,Bitmap.Config.ARGB_8888)
            panel.draw(Canvas(bitmap))
            File(context.filesDir,"v3-empty-error-smoke.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle(); panel.pause()
        }
    }
    private fun savesFile(analysis: Boolean) {
        val dir=fixture(); val activity=open()
        val destination=File(context.getExternalFilesDir(null),"ui-save-${UUID.randomUUID()}.${if(analysis) "tsv" else "zip"}")
        val uri=FileProvider.getUriForFile(context,context.packageName+".provider",destination)
        val monitor=instrumentation.addMonitor(pickerFilter(),Instrumentation.ActivityResult(Activity.RESULT_OK,Intent().setData(uri)),true)
        try {
            instrumentation.runOnMainSync {
                if(analysis) {
                    expandAnalysis(activity)
                    val inputs=views(activity.window.decorView).filterIsInstance<EditText>()
                    inputs[0].setText("100"); inputs[1].setText("Synthetic UI test only")
                }
                views(activity.window.decorView).filterIsInstance<Button>().single {
                    it.text.toString().startsWith(if(analysis) "Validate" else "Save raw")
                }.performClick()
            }
            waitUntil { views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString().startsWith("Saved to the selected") } }
            assertTrue(destination.length()>0)
            if(analysis) assertTrue(destination.readText().contains("\tCONDITIONAL\t"))
            else java.util.zip.ZipFile(destination).use { assertNotNull(it.getEntry("packets.tsv")) }
        } finally {
            instrumentation.removeMonitor(monitor); instrumentation.runOnMainSync { activity.finish() }
            destination.delete(); dir.parentFile.deleteRecursively()
        }
    }
    @Test fun rawZipWritesThroughAndroidContentResolver() = savesFile(false)
    @Test fun analysisWritesThroughAndroidContentResolver() = savesFile(true)
}
