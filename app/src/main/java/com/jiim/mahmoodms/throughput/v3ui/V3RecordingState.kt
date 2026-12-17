package com.jiim.mahmoodms.throughput.v3ui

import com.jiim.mahmoodms.throughput.SensorGroupPolicy
import com.jiim.mahmoodms.throughput.protocol.V3Phase

// UI labels never change acquisition settings or the group start gate.
data class V3RecordingState(
    val status: String,
    val recordLabel: String,
    val recordEnabled: Boolean,
    val connectionLabel: String,
    val connectionEnabled: Boolean,
    val reconnect: Boolean
) {
    companion object {
        fun from(expected: List<String>, phases: Map<String, V3Phase>, connected: Boolean,
                 attention: Boolean = false, requested: Boolean = false): V3RecordingState {
            val ready = expected.count { phases[it] == V3Phase.READY }
            val finishing = phases.values.any { it in setOf(V3Phase.STOP, V3Phase.DRAIN, V3Phase.AUDIT) }
            val active = phases.values.any { it.active } || (requested && ready > 0)
            val ended = phases.values.any { it.terminal } || attention
            val allReady = connected && SensorGroupPolicy.valid(expected) && phases.keys == expected.toSet() && ready == expected.size
            val status = when {
                finishing -> "Finishing…"
                attention -> "Needs attention"
                active -> "Recording"
                ended -> "Stopped · reconnect for a new recording"
                allReady -> "Ready · ${expected.size} sensors"
                connected -> "Connecting · $ready/${expected.size} ready"
                else -> "Disconnected"
            }
            return V3RecordingState(status, if (active) "Stop" else "Start recording",
                !finishing && (active || (allReady && !ended && !requested)),
                if (ended) "Reconnect" else if (connected) "Disconnect" else "Connect",
                !active, ended)
        }
    }
}
