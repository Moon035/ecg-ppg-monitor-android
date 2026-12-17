package com.jiim.mahmoodms.throughput

// Connection limits are independent of sensor type.
object SensorGroupPolicy {
    const val MAX_DEVICES = 6
    fun valid(addresses: List<String>) = addresses.size in 1..MAX_DEVICES &&
        addresses.all { it.isNotBlank() } && addresses.distinct().size == addresses.size
}
