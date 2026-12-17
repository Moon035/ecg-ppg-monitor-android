package com.jiim.mahmoodms.throughput.protocol

// One exchange, nominal equal clock rates. Not a drift model or a fitted offset.
object V3ClockBounds {
    data class Bounds(val earliestOffsetNs: Long, val latestOffsetNs: Long)

    fun estimate(hostSendNs: Long, deviceReceiveUs: Long,
                 deviceSendUs: Long, hostReceiveNs: Long): Bounds? {
        val terms = nominalTerms(hostSendNs, deviceReceiveUs, deviceSendUs, hostReceiveNs) ?: return null
        return terms.takeIf { it.earliestOffsetNs <= it.latestOffsetNs }
    }

    // Raw nominal terms may cross when clocks run at different rates.
    fun nominalTerms(hostSendNs: Long, deviceReceiveUs: Long,
                     deviceSendUs: Long, hostReceiveNs: Long): Bounds? {
        if (hostSendNs < 0 || deviceReceiveUs < 0 || deviceSendUs < deviceReceiveUs ||
            hostReceiveNs < hostSendNs) return null
        if (deviceSendUs > Long.MAX_VALUE / 1000L) return null
        val lower = hostSendNs - deviceReceiveUs * 1000L
        val upper = hostReceiveNs - deviceSendUs * 1000L
        return Bounds(lower, upper)
    }
}
