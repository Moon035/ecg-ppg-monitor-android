package com.jiim.mahmoodms.throughput.protocol

import com.jiim.mahmoodms.throughput.SensorGroupPolicy

// UI-thread owner. A group start is a command batch, not a synchronized trigger.
class V3GroupGate {
    enum class Action { START, STOP, WAIT }
    private var issued = false
    fun reset() { issued = false }
    fun decide(expected: List<String>, sessions: List<Pair<String, V3Phase>>): Action {
        if (issued && sessions.any { it.second == V3Phase.READY }) return Action.STOP
        if (sessions.any { it.second.active })
            return Action.STOP
        if (issued || !SensorGroupPolicy.valid(expected) ||
            sessions.size != expected.size || sessions.map { it.first }.toSet() != expected.toSet() ||
            sessions.any { it.second != V3Phase.READY }) return Action.WAIT
        issued = true
        return Action.START
    }
}
