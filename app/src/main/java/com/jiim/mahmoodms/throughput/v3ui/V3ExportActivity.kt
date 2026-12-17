package com.jiim.mahmoodms.throughput.v3ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.FileProvider
import com.jiim.mahmoodms.throughput.protocol.V3RecordingFiles
import com.jiim.mahmoodms.throughput.protocol.V3CsvFiles
import com.jiim.mahmoodms.throughput.protocol.V3SessionExport
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

// CSV saving is automatic; this screen provides optional sharing and diagnostics.
class V3ExportActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var selector: Spinner
    private lateinit var status: TextView
    private lateinit var ppm: EditText
    private lateinit var evidence: EditText
    private lateinit var rawButton: Button
    private lateinit var csvButton: Button
    private lateinit var analysisButton: Button
    private var sessions = emptyList<V3RecordingFiles.Session>()
    private var busy = false
    private var pending: File? = null
    private var raw = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Recordings"
        actionBar?.setDisplayHomeAsUpEnabled(true)
        pending = savedInstanceState?.getString("pending")?.let { File(it) }
        raw = savedInstanceState?.getBoolean("raw") ?: false
        busy = pending != null
        val dp = resources.displayMetrics.density
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24*dp).toInt(),(16*dp).toInt(),(24*dp).toInt(),(16*dp).toInt())
        }
        setContentView(ScrollView(this).apply { addView(content) })
        content.addView(TextView(this).apply {
            text = "Choose a recording"
            textSize = 20f
        })
        selector = Spinner(this); content.addView(selector)
        content.addView(TextView(this).apply {
            text = "CSV files save automatically in ${V3CsvFiles.DIRECTORY_NAME} / Session_date-time. No export is required. Sharing is optional."
            textSize = 14f
        })
        val advanced = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        ppm = EditText(this).apply {
            hint = "Relative clock-rate bound (ppm), no assumed default"
            textSize = 16f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }; advanced.addView(ppm)
        evidence = EditText(this).apply {
            hint = "Source / measurement conditions supporting this bound"
            textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }; advanced.addView(evidence)
        rawButton = Button(this).apply { text = "Save raw ZIP"; isAllCaps = false; setOnClickListener { chooseRaw() } }
        analysisButton = Button(this).apply { text = "Validate & save time ranges"; isAllCaps = false; setOnClickListener { analyze() } }
        csvButton = Button(this).apply {
            text = "Share session CSV files"; isAllCaps = false
            setOnClickListener { shareCsv() }
        }
        content.addView(csvButton)
        advanced.addView(rawButton)
        status = TextView(this).apply { textSize = 14f }; content.addView(status)
        content.addView(Button(this).apply {
            text = "Advanced analysis"; isAllCaps = false
            setOnClickListener {
                advanced.visibility = if (advanced.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                text = if (advanced.visibility == View.VISIBLE) "Hide analysis settings" else "Advanced analysis"
            }
        })
        advanced.addView(analysisButton)
        advanced.addView(TextView(this).apply {
            text = "Conditional time ranges require a justified clock-rate bound. They are not a synchronization verdict."
            textSize = 13f
        })
        content.addView(advanced)
        setBusy(busy,"Loading closed recordings…")
        worker.execute {
            val found = runCatching { V3RecordingFiles.list(V3Storage.recordings(this)) }
            runOnUiThread {
                if (!isDestroyed) {
                    sessions = found.getOrDefault(emptyList())
                    selector.adapter = object : ArrayAdapter<V3RecordingFiles.Session>(this,android.R.layout.simple_spinner_dropdown_item,sessions) {
                        private fun style(view: View) = (view as TextView).apply {
                            textSize = 14f; setSingleLine(false); maxLines = 2
                        }
                        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                            style(super.getView(position,convertView,parent))
                        override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                            style(super.getDropDownView(position,convertView,parent))
                    }
                    setBusy(busy, if(found.isFailure) "Cannot list recordings: ${found.exceptionOrNull()?.message}"
                        else if(sessions.isEmpty()) "No completed recordings yet."
                        else "${sessions.size} recordings · original files preserved")
                }
            }
        }
    }
    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
    private fun selected() = sessions.getOrNull(selector.selectedItemPosition)
    private fun setBusy(value: Boolean, message: String) {
        busy = value; status.text = message
        selector.isEnabled = !value
        rawButton.isEnabled = !value && sessions.isNotEmpty()
        csvButton.isEnabled = !value && sessions.isNotEmpty()
        analysisButton.isEnabled = !value && sessions.isNotEmpty()
    }
    private fun chooseRaw() {
        val session = selected() ?: return
        pending = session.directory; raw = true
        chooseDestination("application/zip","${session.directory.name}-raw.zip")
    }
    private fun shareCsv() {
        val session = selected() ?: return
        try {
            val metadata = V3RecordingFiles.manifest(session.directory)
            val path = metadata["csv_folder"] ?: error("This older recording has no automatic CSV. Its raw ZIP is preserved under Advanced analysis.")
            val folder = File(path)
            val files = folder.listFiles()?.filter { it.isFile && it.extension in listOf("csv", "tsv", "txt") }
                ?.sortedBy { it.name } ?: emptyList()
            check(files.any { it.extension == "csv" }) { "No CSV samples were recorded" }
            // Do not share a sibling while its writer is still open.
            check(files.filter { it.extension == "csv" }.all {
                File(folder, "${it.nameWithoutExtension}.status.txt").isFile
            }) { "Wait for every sensor to finish saving" }
            val uris = ArrayList(files.map { FileProvider.getUriForFile(this, "$packageName.provider", it) })
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "text/plain"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData("Recording files", arrayOf("text/plain"), android.content.ClipData.Item(uris.first())).apply {
                    uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
                }
            }, "Share ECG and PPG files"))
        } catch (e: Exception) { status.text = e.message }
    }
    private fun analyze() {
        val session = selected() ?: return
        if(session.state != "COUNTS_MATCHED") { status.text = "Incomplete session: save raw ZIP for diagnosis instead."; return }
        val rate = ppm.text.toString().toDoubleOrNull()
        val source = evidence.text.toString().trim()
        if(rate == null || !rate.isFinite() || rate < 0 || rate >= 1_000_000) { ppm.error = "Enter a justified bound from 0 to below 1,000,000 ppm"; return }
        if(source.isBlank()) { evidence.error = "Explain the bound; do not guess a default"; return }
        setBusy(true,"Validating packets and samples, then calculating conditional ranges…")
        worker.execute {
            val result = runCatching {
                val root = V3Storage.analysis(this)
                check(root.isDirectory || root.mkdirs()) { "Cannot create analysis storage" }
                V3SessionExport.export(session.directory,File(root,"derived-${UUID.randomUUID()}"),rate,source)
            }
            runOnUiThread {
                if (!isDestroyed) result.fold({
                    pending = it.file; raw = false
                    chooseDestination("text/tab-separated-values","${session.directory.name}-clock-ranges.tsv")
                }, { setBusy(false,"Export rejected: ${it.message}") })
            }
        }
    }
    private fun chooseDestination(type: String, name: String) {
        setBusy(true,"Choose where to save. Your original recording will not be changed.")
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); this.type = type; putExtra(Intent.EXTRA_TITLE,name)
            },71)
        } catch (e: Exception) { pending = null; setBusy(false,"Cannot open save dialog: ${e.message}") }
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode != 71) return
        val file = pending; pending = null
        val uri = data?.data
        if(resultCode != RESULT_OK || uri == null || file == null) { setBusy(false,"Save cancelled. Originals unchanged."); return }
        val archive = raw
        setBusy(true,"Saving…")
        worker.execute {
            val result = runCatching {
                val output = requireNotNull(contentResolver.openOutputStream(uri,"w")) { "Destination could not be opened" }
                output.use { if(archive) V3RecordingFiles.archive(file,it) else file.inputStream().use { input -> input.copyTo(it) } }
            }
            runOnUiThread { if(!isDestroyed) setBusy(false,if(result.isSuccess)
                "Saved to the selected location. ${if(archive) "Raw files only; no synchronization conclusion." else "Conditional ranges only; not a pass result."}"
                else "Save failed: ${result.exceptionOrNull()?.message}. The destination may contain a partial file; originals are unchanged.") }
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending",pending?.absolutePath); outState.putBoolean("raw",raw)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}
