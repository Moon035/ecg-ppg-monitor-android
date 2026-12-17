package com.jiim.mahmoodms.throughput

import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.*
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.WindowManager
import android.widget.Toast
import com.jiim.mahmoodms.actblelibrary.ActBle
import com.jiim.mahmoodms.throughput.protocol.*
import com.jiim.mahmoodms.throughput.v3ui.*
import java.io.File
import java.util.UUID

// V3-only screen. Sampling and timestamps remain owned by the device/session.
class DeviceControlActivity : Activity(), ActBle.ActBleListener {
    private val bleSession = BleSession()
    private val controller by lazy { createController() }
    private val errorPopup by lazy { V3ErrorPopup(this) }
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var screen: V3RecordingPanel
    private var addresses = emptyList<String>()
    private var names = emptyList<String>()
    private var groupId = "group-${UUID.randomUUID()}"
    private var attention = false
    private var startRequested = false
    private var resumed = false
    @Volatile private var closing = false
    private val refresh = object : Runnable {
        override fun run() {
            if (!resumed || closing) return
            updateControls()
            handler.postDelayed(this, 300)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        addresses = intent.getStringArrayExtra(MainActivity.INTENT_DEVICES_KEY)?.toList() ?: emptyList()
        names = intent.getStringArrayExtra(MainActivity.INTENT_DEVICES_NAMES)?.toList() ?: emptyList()
        if (!SensorGroupPolicy.valid(addresses) || names.size != addresses.size) {
            Toast.makeText(this, "Select 1–6 sensors.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        actionBar?.apply {
            title = "Live recording"
            setBackgroundDrawable(ColorDrawable(Color.rgb(30, 41, 59)))
            setDisplayHomeAsUpEnabled(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        screen = V3RecordingPanel(this)
        setContentView(screen)
        preparePanels()
        screen.record.setOnClickListener { toggleRecording() }
        screen.connection.setOnClickListener { changeConnection() }
        bleSession.allAddresses = addresses.toTypedArray()
        bleSession.allNames = names.toTypedArray()
        bleSession.initialize(this, this, legacyFiles = false)
        updateControls()
    }

    private fun preparePanels() {
        addresses.forEachIndexed { index, address ->
            screen.preview.attach(address, V3LiveBuffer(), names[index]) {
                if (attention) "FAILED" else "NEW"
            }
        }
    }

    private fun controls() = V3RecordingState.from(
        addresses, controller.phases(), bleSession.hasConnections(), attention, startRequested
    )

    private fun updateControls() {
        if (!closing && ::screen.isInitialized) screen.render(controls())
    }

    private fun toggleRecording() {
        when (controller.toggle(addresses)) {
            V3GroupGate.Action.START -> {
                startRequested = true
                screen.preview.beginRecording()
            }
            V3GroupGate.Action.STOP -> Unit
            V3GroupGate.Action.WAIT -> Toast.makeText(this, "Wait for all sensors, or reconnect.", Toast.LENGTH_SHORT).show()
        }
        updateControls()
    }

    private fun changeConnection() {
        val state = controls()
        if (!state.connectionEnabled) return
        val reconnect = state.reconnect || !bleSession.hasConnections()
        bleSession.pauseConnections()
        controller.disconnectAll()
        bleSession.disconnectAll()
        screen.preview.clear()
        groupId = "group-${UUID.randomUUID()}"
        startRequested = false
        attention = false
        if (reconnect) {
            preparePanels()
            bleSession.reconnectDevices()
            if (resumed) screen.preview.resume()
        }
        updateControls()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (::screen.isInitialized) screen.preview.resume()
        handler.post(refresh)
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(refresh)
        if (::screen.isInitialized) screen.preview.pause()
        super.onPause()
    }

    override fun onDestroy() {
        closing = true
        handler.removeCallbacks(refresh)
        errorPopup.close()
        if (::screen.isInitialized) {
            screen.preview.pause()
            controller.dispose()
            bleSession.dispose()
        }
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (controller.active || (startRequested && controller.phases().values.any { it == V3Phase.READY })) {
            AlertDialog.Builder(this).setTitle("Recording in progress")
                .setMessage("Stop recording before leaving.")
                .setPositiveButton("OK", null).show()
        } else super.onBackPressed()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, R.id.action_export, 0, "Recordings").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(0, R.id.action_debug_info, 1, "Graph information")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> { onBackPressed(); true }
        R.id.action_export -> {
            if (controls().recordLabel == "Stop" || controller.active)
                Toast.makeText(this, "Stop recording before opening files.", Toast.LENGTH_SHORT).show()
            else startActivity(Intent(this, V3ExportActivity::class.java))
            true
        }
        R.id.action_debug_info -> { screen.preview.showInformation(); true }
        else -> super.onOptionsItemSelected(item)
    }

    private fun createController(): V3SessionController = V3SessionController(
        root = { File(V3Storage.recordings(this), groupId) },
        ownsConnection = { bleSession.owns(it) },
        closeConnection = { bleSession.release(it) },
        attach = { gatt, session -> runOnUiThread {
            if (!closing && !isDestroyed && bleSession.owns(gatt)) {
                screen.preview.attach(gatt.device.address, session.preview,
                    gatt.device.name ?: gatt.device.address) { session.phase.name }
                if (resumed) screen.preview.resume()
                updateControls()
            }
        } },
        report = { gatt, message -> runOnUiThread {
            if (!closing && !isDestroyed && controller[gatt] != null) {
                if ("FAILED" in message && "session-disconnected" !in message) {
                    attention = true
                    errorPopup.report("Sensor ${addresses.indexOf(gatt.device.address) + 1}: $message")
                }
                if (controller[gatt]?.phase == V3Phase.READY) bleSession.connectRemainingDevices()
                updateControls()
            }
        } }
    )

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        if (closing || !bleSession.finishServiceDiscovery(gatt)) return
        if (status == BluetoothGatt.GATT_SUCCESS && controller.discover(gatt, status)) return
        bleSession.release(gatt)
        onError(if (status == BluetoothGatt.GATT_SUCCESS)
            "This sensor needs the v3 firmware update. Update it, then reconnect."
        else "Sensor setup failed ($status). Reconnect.")
    }

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (closing || !bleSession.owns(gatt)) return
        bleSession.updateConnection(gatt, status, newState)
        if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
            controller.disconnected(gatt, status)
            bleSession.release(gatt)
            onError("Sensor ${addresses.indexOf(gatt.device.address) + 1} disconnected ($status). Reconnect.")
            return
        }
        if (isDestroyed) return
        if (newState == BluetoothProfile.STATE_CONNECTED && bleSession.beginServiceDiscovery(gatt)) {
            val started = try { gatt.discoverServices() } catch (_: Exception) { false }
            if (!started) {
                bleSession.release(gatt)
                onError("Sensor setup could not start. Reconnect.")
            }
        }
        runOnUiThread { updateControls() }
    }

    override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
        if (!closing && bleSession.owns(gatt)) controller.read(gatt, characteristic, status, SystemClock.elapsedRealtimeNanos())
    }
    override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        if (!closing && bleSession.owns(gatt)) controller.packet(gatt, characteristic, SystemClock.elapsedRealtimeNanos())
    }
    override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
        if (!closing && bleSession.owns(gatt)) controller.written(gatt, characteristic, status)
    }
    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        if (!closing && bleSession.owns(gatt)) controller.descriptor(gatt, descriptor, status)
    }
    override fun onDescriptorRead(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = Unit
    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        if (!closing && bleSession.owns(gatt)) controller.mtu(gatt, mtu, status)
    }
    override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
        if (!closing && bleSession.owns(gatt)) bleSession.updateRssi(gatt, rssi)
    }
    override fun onError(errorMessage: String) {
        Log.e("DeviceControl", errorMessage)
        runOnUiThread {
            if (!closing && !isDestroyed) {
                attention = true
                errorPopup.report(errorMessage)
                updateControls()
            }
        }
    }

    companion object {
        fun Double.format(digits: Int) = "%.${digits}f".format(this)
    }
}
