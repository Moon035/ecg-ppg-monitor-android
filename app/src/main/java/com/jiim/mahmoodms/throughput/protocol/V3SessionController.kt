package com.jiim.mahmoodms.throughput.protocol

import android.bluetooth.*
import android.os.SystemClock
import android.os.Environment
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// Owns v3 connections and callback routing; the Activity owns views only.
class V3SessionController(
    private val root: () -> File,
    private val ownsConnection: (BluetoothGatt) -> Boolean,
    private val closeConnection: (BluetoothGatt) -> Unit,
    private val attach: (BluetoothGatt, V3GattSession) -> Unit,
    private val report: (BluetoothGatt, String) -> Unit
) {
    private val sessions = ConcurrentHashMap<BluetoothGatt, V3GattSession>()
    private val gate = V3GroupGate()
    private var disposed = false
    private val sessionTokens = ConcurrentHashMap<BluetoothGatt, Any>()
    private val membership = V3GroupMembership<V3GattSession>()
    val active: Boolean get() = sessions.values.any { it.active }
    val hasSessions: Boolean get() = sessions.isNotEmpty()
    operator fun get(gatt: BluetoothGatt) = sessions[gatt]
    fun phases(): Map<String, V3Phase> = sessions.entries.associate { it.key.device.address to it.value.phase }

    @Synchronized fun discover(gatt: BluetoothGatt, status: Int): Boolean {
        if (disposed || !ownsConnection(gatt)) { closeConnection(gatt); return true }
        if (status != BluetoothGatt.GATT_SUCCESS || gatt.getService(V3GattSession.SERVICE) == null) return false
        if (!sessions.containsKey(gatt)) {
            val token = Any()
            val session = V3GattSession(gatt, root(), onFailure = {
                cancelGroup(token)
            }, closeConnection = { closeConnection(gatt) }) { report(gatt, it) }
            sessionTokens[gatt] = token
            sessions[gatt] = session
            attach(gatt, session)
            session.prepare()
        }
        return true
    }

    @Synchronized fun toggle(expected: List<String>): V3GroupGate.Action {
        if (disposed) return V3GroupGate.Action.WAIT
        val snapshot = sessions.entries.toList()
        val action = gate.decide(expected, snapshot.map { it.key.device.address to it.value.phase })
        when (action) {
            V3GroupGate.Action.START -> {
                val origin = SystemClock.elapsedRealtimeNanos()
                val epoch = System.currentTimeMillis()
                val folder = try {
                    V3CsvFiles.createFolder(File(Environment.getExternalStorageDirectory(), V3CsvFiles.DIRECTORY_NAME), epoch)
                } catch (e: Exception) {
                    snapshot.forEach { report(it.key, "CSV save failed: ${e.message}") }
                    gate.reset()
                    return V3GroupGate.Action.WAIT
                }
                val run = V3GroupRun(origin, epoch, folder)
                membership.start(run, snapshot.associate { sessionTokens.getValue(it.key) to it.value })
                if (snapshot.any { it.value.phase != V3Phase.READY }) run.cancel()
                snapshot.forEach { it.value.start(origin, run) }
            }
            V3GroupGate.Action.STOP -> {
                membership.cancel()
                snapshot.forEach { it.value.stop() }
            }
            V3GroupGate.Action.WAIT -> Unit
        }
        return action
    }

    private fun cancelGroup(token: Any) {
        membership.cancelFrom(token).forEach { it.abort("group-cancelled") }
    }
    @Synchronized fun disconnected(gatt: BluetoothGatt, status: Int) {
        sessionTokens.remove(gatt)?.let { cancelGroup(it) }
        val removed = sessions.remove(gatt)
        removed?.dispose("disconnected:$status")
    }
    @Synchronized fun dispose() {
        disposed = true
        disconnectAll()
    }
    @Synchronized fun disconnectAll() {
        membership.clear()
        val snapshot = sessions.values.toList()
        sessions.clear()
        sessionTokens.clear()
        gate.reset()
        snapshot.forEach { it.dispose("session-disconnected") }
    }
    fun read(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int, time: Long): Boolean {
        val session = sessions[gatt] ?: return false
        val bytes = characteristic.value?.copyOf() ?: byteArrayOf()
        when (characteristic.uuid) {
            V3GattSession.CLOCK -> session.clockRead(bytes, status, time)
            V3GattSession.STATUS -> session.status(bytes, status)
            V3GattSession.AUDIT -> session.audit(bytes, status)
            V3GattSession.ADC_CONFIG -> session.adcMetadata(bytes, status)
        }
        return true
    }
    fun packet(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, time: Long): Boolean {
        val session = sessions[gatt] ?: return false
        if (characteristic.uuid == V3GattSession.DATA) session.packet(characteristic.value ?: byteArrayOf(), time)
        return true
    }
    fun written(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int): Boolean {
        val session = sessions[gatt] ?: return false
        when (characteristic.uuid) {
            V3GattSession.CLOCK -> session.clockWritten(status)
            V3GattSession.COMMAND -> session.written(status)
        }
        return true
    }
    fun descriptor(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int): Boolean {
        val session = sessions[gatt] ?: return false
        if (descriptor.uuid == V3GattSession.CCCD && descriptor.characteristic.uuid == V3GattSession.DATA)
            session.descriptor(status)
        return true
    }
    fun mtu(gatt: BluetoothGatt, mtu: Int, status: Int) { sessions[gatt]?.mtu(mtu, status) }
}
