package com.jiim.mahmoodms.throughput.protocol

// Display-only bounded history. Recording never depends on display consumption.
class V3LiveBuffer(private val capacity: Int = 4096) {
    @Volatile var ppgAdcMetadata: PpgAdcMetadata? = null
    @Volatile var ppgMetadataSource: String = "unknown"
    @Volatile var ppgMetadataLocked: Boolean = false
    @Volatile var ppgMeasuredVdd: Double? = null
    @Volatile var ppgEndpointSummary: PpgAdcEndpointSummary? = null
    data class Point(val tickUs: Long, val value: Int, val mapping: V3LiveClock.Mapping? = null)
    data class Snapshot(val points: List<Point>, val format: Int, val receivedNs: Long, val total: Long)
    data class DisplayState(val size: Int, val receivedNs: Long, val total: Long)
    private val ticks = LongArray(capacity)
    private val values = IntArray(capacity)
    private val mappings = arrayOfNulls<V3LiveClock.Mapping>(capacity)
    private var next = 0
    private var size = 0
    private var total = 0L
    private var format = 0
    private var received = 0L
    init { require(capacity > 0) }

    // Avoid copying waveform history just to check whether a redraw is needed.
    @Synchronized fun displayState() = DisplayState(size, received, total)

    @Synchronized fun append(block: V3SampleBlock, receivedNs: Long,
                             map: ((Long) -> V3LiveClock.Mapping)? = null) {
        block.samples.forEach {
            ticks[next] = block.firstTickUs + it.deltaUs
            values[next] = it.rawValue
            mappings[next] = map?.invoke(ticks[next])
            next = (next + 1) % capacity
            size = minOf(size + 1, capacity)
            total++
        }
        format = block.sampleFormat
        received = receivedNs
    }

    @Synchronized fun snapshot(windowUs: Long = 5_000_000): Snapshot {
        require(windowUs > 0)
        if (size == 0) return Snapshot(emptyList(), format, received, total)
        val latest = ticks[(next - 1 + capacity) % capacity]
        val result = ArrayList<Point>(size)
        for (i in 0 until size) {
            val index = (next - size + i + capacity) % capacity
            if (ticks[index] >= latest - windowUs) result.add(Point(ticks[index], values[index], mappings[index]))
        }
        return Snapshot(result, format, received, total)
    }
}
