package com.jiim.mahmoodms.throughput

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.Button
import android.widget.ListView
import android.widget.Toast
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.*

/**
 * Created by mahmoodms on 6/30/2016.
 * Main Activity Allows for scanning and selection of Bluetooth LE devices for data acquisition,
 * interfacing and classification.
 */

class MainActivity : Activity() {
    private var mScanning: Boolean = false
    private var mHandler: Handler? = null
    private var mBluetoothAdapter: BluetoothAdapter? = null
    private var scannedDeviceAdapter: ScannedDeviceAdapter? = null
    private var selectedDeviceAdapter: ScannedDeviceAdapter? = null
    private val mDeviceAddressesMAC = ArrayList<String>()
    private val mDeviceNames = ArrayList<String>()
    private var mDevicesSelectedCount = 0
    private var permissionsRequested = false
    private var permissionRequestPending = false
    private var activityResumed = false
    private val stopScanTask = Runnable { scanLeDevice(false) }

    private fun addDevice(result: ScanResult) {
        if (!mDeviceAddressesMAC.contains(result.device.address) && (!scannedDeviceAdapter!!.contains(
                        result.device.address
                ) && !selectedDeviceAdapter!!.contains(result.device.address))
        ) {
            scannedDeviceAdapter!!.add(ScannedDevice(result.device, result.rssi))
            scannedDeviceAdapter!!.notifyDataSetChanged()
        }
    }

    private val mScanCallback = object : ScanCallback() {
        override fun onScanFailed(errorCode: Int) {
            runOnUiThread {
                mScanning = false
                mHandler?.removeCallbacks(stopScanTask)
                invalidateOptionsMenu()
                Log.e(TAG, "BLE scan failed: $errorCode")
                Toast.makeText(this@MainActivity, "Bluetooth scan failed ($errorCode). Try again shortly.", Toast.LENGTH_LONG).show()
            }
        }

        override fun onScanResult(callbackType: Int, result: ScanResult) {
            runOnUiThread {
                if (!mDeviceAddressesMAC.contains(result.device.address)) {
                    if (result.device.name != null
                            && (result.device.name.lowercase(Locale.ROOT).contains("nrf52_")
                                    || result.device.name.lowercase(Locale.ROOT).contains("m17"))
                    ) {
                        addDevice(result)
                    }
                }
            }
            super.onScanResult(callbackType, result)
        }
    }

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_device_scan)
        //Set Orientation in Landscape
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        //Set up action bar:
        if (actionBar != null) actionBar!!.setDisplayHomeAsUpEnabled(false)
        val actionBar = actionBar
        actionBar!!.setBackgroundDrawable(ColorDrawable(Color.parseColor("#1E293B")))
        actionBar.title = "Sensors"
        //Set orientation of device based on screen type/size:
        //Flag to keep screen on (stay-awake):
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        //Set up timer handler:
        mHandler = Handler()

        //Initialize scanningDeviceListView Adapter:
        val scanningDeviceListView = findViewById<ListView>(R.id.scanningList)
        val selectedDeviceListView = findViewById<ListView>(R.id.selectedList)
        //Check for BLE Support
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            Toast.makeText(this, R.string.ble_not_supported, Toast.LENGTH_SHORT).show()
            finish()
        }
        //Initialize Bluetooth manager
        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        mBluetoothAdapter = bluetoothManager.adapter
        if (mBluetoothAdapter == null) {
            Toast.makeText(this, R.string.error_bluetooth_not_supported, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val connectButton = findViewById<Button>(R.id.connectButton)
        //Initialize list view adapter:
        scannedDeviceAdapter = ScannedDeviceAdapter(this, R.layout.scanning_item, ArrayList())
        selectedDeviceAdapter = ScannedDeviceAdapter(this, R.layout.scanning_item, ArrayList())
        scanningDeviceListView.adapter = scannedDeviceAdapter
        selectedDeviceListView.adapter = selectedDeviceAdapter
        // Click Item Listener:
        scanningDeviceListView.onItemClickListener =
                AdapterView.OnItemClickListener { _, _, position, _ ->
                    val item = scannedDeviceAdapter!!.getItem(position)
                    if (item != null) {
                        if (!mDeviceAddressesMAC.contains(item.deviceMac)) {
                            if (mDevicesSelectedCount >= SensorGroupPolicy.MAX_DEVICES) {
                                Toast.makeText(this, "Up to 6 sensors.", Toast.LENGTH_SHORT).show()
                                return@OnItemClickListener
                            }
                            mDeviceNames.add(item.displayName.toString())
                            mDeviceAddressesMAC.add(item.deviceMac)
                            mDevicesSelectedCount++
                            scannedDeviceAdapter!!.remove(position)
                            scannedDeviceAdapter!!.notifyDataSetChanged()
                            selectedDeviceAdapter!!.add(item)
                            selectedDeviceAdapter!!.notifyDataSetChanged()
                            updateSelection()
                        } else {
                            Toast.makeText(
                                    this@MainActivity, "Device Already in List!",
                                    Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
        // When device is selected, remove from selected list and add to scanning list:
        selectedDeviceListView.onItemClickListener =
                AdapterView.OnItemClickListener { _, _, position, _ ->
                    val item = selectedDeviceAdapter!!.getItem(position)
                    if (item != null) {
                        if (mDeviceAddressesMAC.contains(item.deviceMac)) {
                            val index = mDeviceAddressesMAC.indexOf(item.deviceMac)
                            mDeviceNames.removeAt(index)
                            mDeviceAddressesMAC.removeAt(index)
                            mDevicesSelectedCount--
                            selectedDeviceAdapter!!.remove(position)
                            selectedDeviceAdapter!!.notifyDataSetChanged()
                            scannedDeviceAdapter!!.add(item)
                            scannedDeviceAdapter!!.notifyDataSetChanged()
                            updateSelection()
                        } else {
                            Toast.makeText(
                                    this@MainActivity, "Device Not in List!",
                                    Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
        connectButton.setOnClickListener {
            connectBLEDevices()
        }
        updateSelection()
    }

    private fun updateSelection() {
        findViewById<TextView>(R.id.selectionCount).text = "Selected $mDevicesSelectedCount/6 · tap to remove"
        findViewById<Button>(R.id.connectButton).apply {
            isEnabled = mDevicesSelectedCount in 1..SensorGroupPolicy.MAX_DEVICES
            text = if (mDevicesSelectedCount == 0) "Connect" else "Connect ($mDevicesSelectedCount)"
        }
    }

    private fun connectBLEDevices() {
        if (mDevicesSelectedCount > 0) {
            if (mScanning) {
                if (mBluetoothAdapter!!.isEnabled)
                    mBluetoothAdapter!!.bluetoothLeScanner.stopScan(mScanCallback)
                mScanning = false
            }
            //Send intent
            if (mDeviceAddressesMAC.isNotEmpty()) {
                val selectedDeviceArray = mDeviceAddressesMAC.toTypedArray()
                val selectedDeviceNames = mDeviceNames.toTypedArray()
                val intent = Intent(this@MainActivity, DeviceControlActivity::class.java)
                intent.putExtra(INTENT_DEVICES_KEY, selectedDeviceArray)
                intent.putExtra(INTENT_DEVICES_NAMES, selectedDeviceNames)
                startActivity(intent)
            } else {
                Toast.makeText(this@MainActivity, "No Devices Selected!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun checkPermissions(requestIfMissing: Boolean = true): Boolean {
        val deniedPermissions = PERMISSIONS_LIST.filter {
            ContextCompat.checkSelfPermission(
                    this,
                    it
            ) != PackageManager.PERMISSION_GRANTED
        }
        if (deniedPermissions.isNotEmpty()) {
            // Returning from a denied permission dialog must not open it again.
            if (requestIfMissing && !permissionRequestPending) {
                permissionsRequested = true
                permissionRequestPending = true
                ActivityCompat.requestPermissions(
                    this,
                    deniedPermissions.toTypedArray(),
                    MULTIPLE_PERMISSIONS_REQUEST
                )
            }
            return false
        }
        return true
    }

    override fun onPause() {
        activityResumed = false
        super.onPause()
        scanLeDevice(false)
        scannedDeviceAdapter!!.clear()
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        /*
         * Ensures Bluetooth is enabled on the device - if not enabled - fire intent to display a
         * dialog to ask permission enable
         */
        if (!permissionRequestPending && checkPermissions(!permissionsRequested)) {
            if (!mBluetoothAdapter!!.isEnabled) {
                if (!mBluetoothAdapter!!.isEnabled) {
                    val enableBt = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                    startActivityForResult(enableBt, REQUEST_ENABLE_BT)
                    return
                }
            }
            scanLeDevice(true)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_device_scan, menu)
        menu.add(Menu.NONE,R.id.action_export,400,"Recordings").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        if (!mScanning) {
            menu.findItem(R.id.menu_stop).isVisible = false
            menu.findItem(R.id.menu_scan).isVisible = true
            menu.findItem(R.id.menu_refresh).actionView = null
        } else {
            menu.findItem(R.id.menu_stop).isVisible = true
            menu.findItem(R.id.menu_scan).isVisible = false
            menu.findItem(R.id.menu_refresh).setActionView(
                    R.layout.actionbar_progress
            )
        }
        return true
    }

    private fun scanLeDevice(enable: Boolean) {
        if (enable && !checkPermissions()) return
        mHandler?.removeCallbacks(stopScanTask)
        val adapter = mBluetoothAdapter ?: return
        if (enable) {
            if (mScanning) {
                mHandler?.postDelayed(stopScanTask, SCAN_PERIOD)
                return
            }
            if (!adapter.isEnabled) {
                Toast.makeText(this, "Turn on Bluetooth before scanning.", Toast.LENGTH_LONG).show()
                return
            }
            val scanner = adapter.bluetoothLeScanner ?: return
            try {
                scanner.startScan(mScanCallback)
                mScanning = true
                Log.i(TAG, "BLE scan started")
                mHandler?.postDelayed(stopScanTask, SCAN_PERIOD)
            } catch (e: SecurityException) {
                mScanning = false
                Log.e(TAG, "Scan permission denied", e)
                Toast.makeText(this, "Allow location permission in this app's settings, then retry Scan.", Toast.LENGTH_LONG).show()
            } catch (e: IllegalStateException) {
                mScanning = false
                Log.e(TAG, "Bluetooth unavailable", e)
                Toast.makeText(this, "Bluetooth is unavailable. Turn it on and retry.", Toast.LENGTH_LONG).show()
            }
        } else {
            val wasScanning = mScanning
            mScanning = false
            if (wasScanning) {
                try {
                    if (adapter.isEnabled) adapter.bluetoothLeScanner?.stopScan(mScanCallback)
                } catch (e: SecurityException) {
                    Log.w(TAG, "Scan permission was revoked", e)
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "Bluetooth stopped while scanning", e)
                }
            }
        }
        invalidateOptionsMenu()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != MULTIPLE_PERMISSIONS_REQUEST) return
        permissionRequestPending = false
        if (checkPermissions(false)) {
            if (activityResumed) scanLeDevice(true)
        } else {
            Toast.makeText(this, "Location and storage permissions are required. Enable them in app settings, then tap Scan.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        mHandler?.removeCallbacks(stopScanTask)
        super.onDestroy()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        //if user chose not to enable BT
        if (requestCode == REQUEST_ENABLE_BT && resultCode == RESULT_CANCELED) {
            finish()
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_export -> {
                scanLeDevice(false)
                startActivity(Intent(this,com.jiim.mahmoodms.throughput.v3ui.V3ExportActivity::class.java))
            }
            R.id.menu_scan -> {
                scannedDeviceAdapter!!.clear()
                scanLeDevice(true)
            }
            R.id.menu_stop -> scanLeDevice(false)
        }
        return true
    }

    companion object {
        private val TAG = MainActivity::class.java.simpleName
        private const val MULTIPLE_PERMISSIONS_REQUEST = 139
        private const val SCAN_PERIOD: Long = 10000
        private const val REQUEST_ENABLE_BT = 12
        const val INTENT_DEVICES_KEY = "DEVICES_TO_PARSE"
        const val INTENT_DEVICES_NAMES = "DEVICE_NAMES_TO_PARSE"
        val PERMISSIONS_LIST = arrayOf(
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
    }
}
