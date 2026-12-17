package com.jiim.mahmoodms.throughput.protocol

// Allocation-bounded encoding on the packet path; no per-byte Formatter objects.
object V3Hex {
    private const val DIGITS = "0123456789abcdef"
    fun encode(bytes: ByteArray): String {
        val chars = CharArray(bytes.size*2)
        bytes.forEachIndexed { i, byte ->
            val value = byte.toInt() and 255
            chars[i*2] = DIGITS[value ushr 4]
            chars[i*2+1] = DIGITS[value and 15]
        }
        return String(chars)
    }
}
