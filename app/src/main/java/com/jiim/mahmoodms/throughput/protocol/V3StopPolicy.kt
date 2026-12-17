package com.jiim.mahmoodms.throughput.protocol

// Worker-owned actions; a command already submitted cannot be retracted.
object V3StopPolicy {
    enum class Action { SEND_STOP, ABORT_START, DEFER_UNTIL_IDLE, NONE }
    fun decide(phase: V3Phase, afterClock: V3Phase): Action = when (phase) {
        V3Phase.READY, V3Phase.START, V3Phase.CONFIRM -> Action.ABORT_START
        V3Phase.RUN -> Action.SEND_STOP
        V3Phase.HEALTH -> Action.DEFER_UNTIL_IDLE
        V3Phase.CLOCK_WRITE, V3Phase.CLOCK_READ -> when (afterClock) {
            V3Phase.START -> Action.ABORT_START
            V3Phase.RUN -> Action.DEFER_UNTIL_IDLE
            else -> Action.NONE
        }
        else -> Action.NONE
    }
}
