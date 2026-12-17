package com.jiim.mahmoodms.actblelibrary

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log
import android.os.Handler
import android.os.Looper
import java.util.ArrayDeque

import java.util.HashMap
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * Created by mmahmood31 on 11/8/2017.
 * ActBle Library Object
 */

class ActBle(private val mContext: Context, private val mBluetoothManager: BluetoothManager?,
             private val mActBleListener: ActBleListener) {
    private val clients = GattClientRegistry<BluetoothGatt>()
    private data class Request(val gatt: BluetoothGatt, val characteristic: BluetoothGattCharacteristic,
        val type: Int, val descriptor: BluetoothGattDescriptor? = null, val value: ByteArray? = null)
    // Requests belong to this session, never to a previously closed GATT connection.
    private val requests = ArrayDeque<Request>()
    private var activeRequest: Request? = null
    private val queueHandler = Handler(Looper.getMainLooper())
    private var timeoutTask: Runnable? = null

    @Synchronized private fun enqueue(request: Request, start: Boolean = true) {
        requests.addLast(request)
        if (start) runProcess()
    }

    @Synchronized private fun cancelRequests(gatt: BluetoothGatt) {
        requests.removeAll { it.gatt === gatt }
        if (activeRequest?.gatt === gatt) {
            timeoutTask?.let { queueHandler.removeCallbacks(it) }
            activeRequest = null
        }
        runProcess()
    }

    /**
     * Bluetooth LE Gatt Callback Methods.
     */
    private val mBleGattCallback = object : BluetoothGattCallback() {
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            mActBleListener.onMtuChanged(gatt, mtu, status)
        }

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_DISCONNECTED) cancelRequests(gatt)
            mActBleListener.onConnectionStateChange(gatt, status, newState)
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            mActBleListener.onServicesDiscovered(gatt, status)
        }

        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            Log.d(TAG, "onCharacteristicRead: " + characteristic.uuid.toString())
            removeProcess(gatt, characteristic, ActBleProcessQueue.REQUEST_TYPE_READ_CHAR, status)
            mActBleListener.onCharacteristicRead(gatt, characteristic, status)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            Log.d(TAG, "onCharacteristicWrite: " + characteristic.uuid.toString())
            removeProcess(gatt, characteristic, ActBleProcessQueue.REQUEST_TYPE_WRITE_CHAR, status)
            mActBleListener.onCharacteristicWrite(gatt, characteristic, status)
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            mActBleListener.onCharacteristicChanged(gatt, characteristic)
        }

        override fun onDescriptorRead(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            Log.d(TAG, "onDescriptorRead: " + descriptor.characteristic.uuid.toString())
            removeProcess(gatt, descriptor.characteristic, ActBleProcessQueue.REQUEST_TYPE_READ_DESCRIPTOR, status)
            mActBleListener.onDescriptorRead(gatt, descriptor, status)
        }


        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            Log.d(TAG, "onDescriptorWrite: " + descriptor.characteristic.uuid.toString())
            removeProcess(gatt, descriptor.characteristic, ActBleProcessQueue.REQUEST_TYPE_WRITE_DESCRIPTOR, status)
            mActBleListener.onDescriptorWrite(gatt, descriptor, status)
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            mActBleListener.onReadRemoteRssi(gatt, rssi, status)
        }
    }

    /**
     * Removes process from sequential queue once completed, based on request code.
     *
     */
    @Synchronized private fun removeProcess(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic,
        requestCode: Int, status: Int) {
        val request = activeRequest ?: return
        if (request.gatt !== gatt || request.characteristic !== characteristic || request.type != requestCode) return
        timeoutTask?.let { queueHandler.removeCallbacks(it) }
        activeRequest = null
        if (status != BluetoothGatt.GATT_SUCCESS) {
            requests.removeAll { it.gatt === gatt }
            mActBleListener.onError("BLE setup failed ($status) for ${gatt.device.address}. Disconnect and reconnect.")
        }
        runProcess()
    }

    /**
     * runProcess() will execute queued BLE request if available.
     * No input params; Does not return anything.
     * Should only be called once from the device control activity.
     */
    @Synchronized fun runProcess() {
        if (activeRequest != null || requests.isEmpty()) return
        val request = requests.removeFirst()
        activeRequest = request
        val started = try {
            when (request.type) {
                ActBleProcessQueue.REQUEST_TYPE_READ_CHAR -> request.gatt.readCharacteristic(request.characteristic)
                ActBleProcessQueue.REQUEST_TYPE_WRITE_CHAR -> {
                    request.characteristic.value = request.value
                    request.gatt.writeCharacteristic(request.characteristic)
                }
                ActBleProcessQueue.REQUEST_TYPE_WRITE_DESCRIPTOR -> {
                    request.descriptor!!.value = request.value
                    request.gatt.writeDescriptor(request.descriptor)
                }
                else -> false
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "BLE permission denied", e)
            false
        }
        Log.d(TAG, "BLE request ${request.type} started=$started device=${request.gatt.device.address}")
        if (!started) {
            activeRequest = null
            requests.removeAll { it.gatt === request.gatt }
            mActBleListener.onError("BLE request could not start. Disconnect and reconnect the sensors.")
            runProcess()
            return
        }
        val timeout = Runnable {
            synchronized(this) {
                if (activeRequest === request) {
                    activeRequest = null
                    requests.removeAll { it.gatt === request.gatt }
                    mActBleListener.onError("BLE setup timed out. Disconnect and reconnect the sensors.")
                    runProcess()
                }
            }
        }
        timeoutTask = timeout
        queueHandler.postDelayed(timeout, 10000)
    }

    /**
     * Manual characteristic read of Bluetooth LE characteristic
     * @param gatt - Relevant BluetoothGatt object
     * @param characteristic - Relevant characteristic whose data is to be read.
     * Note there may be read restrictions, so double check.
     */
    fun readCharacteristic(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        enqueue(Request(gatt, characteristic, ActBleProcessQueue.REQUEST_TYPE_READ_CHAR))
    }

    /**
     * Method for writing a characteristic value for writable characteristics.
     * @param gatt - Relevant BluetoothGatt object
     * @param characteristic - Relevant characteristic whose notifications are to be written
     * @param bytes - Data to write. Note that there are restrictions on client-side BLE devices,
     * so make sure to double check parameters.
     */
    fun writeCharacteristic(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, bytes: ByteArray) {
        enqueue(Request(gatt, characteristic, ActBleProcessQueue.REQUEST_TYPE_WRITE_CHAR, value = bytes.copyOf()))
    }

    /**
     * Public access function for setting/disabling characteristic notifications for a particular
     * characteristic:
     * @param gatt - Relevant BluetoothGatt object
     * @param characteristic - Relevant characteristic whose notifications are to be enabled/disabled
     * @param enableCharacteristic - Enable (#true) or disable (#false) characteristic notifications.
     * No return value.
     */
    fun setCharacteristicNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, enableCharacteristic: Boolean) {
        if (enableCharacteristic) {
            enableNotifications(gatt, characteristic)
        } else {
            disableNotifications(gatt, characteristic)
        }
    }

    /**
     * Method to enable notification for a characteristic:
     * @param gatt - Relevant BluetoothGatt object
     * @param characteristic - Relevant characteristic whose notifications are to be enabled
     * Nothing returned
     */
    private fun enableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        if (!gatt.setCharacteristicNotification(characteristic, true)) return
        val clientConfig = characteristic.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG) ?: return
        enqueue(Request(gatt, characteristic, ActBleProcessQueue.REQUEST_TYPE_WRITE_DESCRIPTOR,
            clientConfig, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE.copyOf()), start = false)
    }

    /**
     * Method to disable notifications for a characteristic:
     * @param gatt - Relevant BluetoothGatt object
     * @param characteristic - Relevant characteristic whose notifications are to be disabled
     * No return value.
     */
    private fun disableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        // Return if issue with setting notification to disable.
        if (!gatt.setCharacteristicNotification(characteristic, false)) return
        // Get Descriptor: Return if characteristic null
        val clientConfig = characteristic.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG) ?: return
        // Set descriptor to 'DISABLE_NOTIFICATION_VALUE'
        // Create new process command/request to be queued
        // Add to process queue for sequential execution
        enqueue(Request(gatt, characteristic, ActBleProcessQueue.REQUEST_TYPE_WRITE_DESCRIPTOR,
            clientConfig, BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE.copyOf()), start = false)
    }

    /**
     * Connect to Bluetooth LE device, returns Bluetooth Gatt if present.
     * @param device - A Bluetooth Device object - requires MAC address field and name field
     * @param autoConnect - Whether or not to auto-connect to this device. Default: false
     * @return BluetoothGatt? - returns connected Bluetooth Gatt, else -> null
     */
    fun connect(device: BluetoothDevice?, autoConnect: Boolean = false): BluetoothGatt? {
        if (mBluetoothManager == null || device == null) {
            mActBleListener.onError("Bluetooth Manager is Null")
            return null
        }
        // System-wide state does not describe this application's GATT client.
        val bluetoothGatt = try {
            clients.connect(device.address,
                open = { device.connectGatt(mContext, autoConnect, mBleGattCallback) },
                release = { disconnect(it); close(it) })
        }
        catch (e: Exception) {
            mActBleListener.onError("Connection failed for ${device.address}: ${e.message}")
            return null
        }
        if (bluetoothGatt == null) mActBleListener.onError("Connection was not created for ${device.address}; retry connection")
        return bluetoothGatt
    }

    /**
     * Disconnect function for Bluetooth LE device.
     * @param bluetoothGatt - Relevant Bluetooth Gatt to disable connection to - a Bluetooth Gatt
     * returned by the {@link #connect(BluetoothDevice?, Boolean)}
     */
    fun disconnect(bluetoothGatt: BluetoothGatt) {
        cancelRequests(bluetoothGatt)
        try {
            bluetoothGatt.disconnect()
        } catch (e: Exception) {
            Log.e(TAG, "Exception: $e")
            mActBleListener.onError(e.toString())
        }

    }

    fun close(bluetoothGatt: BluetoothGatt) {
        cancelRequests(bluetoothGatt)
        try {
            bluetoothGatt.close()
            // A late close must not remove a replacement connection.
            clients.forget(bluetoothGatt.device.address, bluetoothGatt)
        } catch (e: Exception) {
            Log.e(TAG, "Exception: $e")
            mActBleListener.onError(e.toString())
        }
    }

    fun deviceCount(): Int {
        return clients.count()
    }

    /**
     * Interface for BLE Connectivity Callbacks
     */
    interface ActBleListener {
        fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {}
        fun onServicesDiscovered(gatt: BluetoothGatt, status: Int)

        fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int)

        fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int)

        fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic)

        fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int)

        fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int)

        fun onDescriptorRead(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int)

        fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int)

        fun onError(errorMessage: String)
    }

    //Constants
    companion object {
        private val TAG = ActBle::class.java.simpleName
        private val CLIENT_CHARACTERISTIC_CONFIG = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
