package com.jiim.mahmoodms.throughput.protocol

enum class V3Phase {
    NEW, MTU, CCCD, ADC_READ, READY, CLOCK_WRITE, CLOCK_READ, START, CONFIRM,
    RUN, HEALTH, STOP, DRAIN, AUDIT, CLOSED, FAILED;

    val terminal: Boolean get() = this == CLOSED || this == FAILED
    val active: Boolean get() = this in setOf(CLOCK_WRITE, CLOCK_READ, START, CONFIRM, RUN, HEALTH, STOP, DRAIN, AUDIT)
}

enum class V3Command(val wireValue: Int) { START(1), STOP(2) }
enum class V3DeviceStatus(val wireValue: Int) {
    RUNNING(2), DRAINING(3), TRANSPORT_FAULT(4), INCOMPLETE(5), COMPLETE(6)
}
