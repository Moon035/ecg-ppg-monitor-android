package com.jiim.mahmoodms.throughput.protocol
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class V3ClockExchangeTest {
    private fun response() = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(65795).putInt(7).putLong(100).putLong(200).putLong(1).putLong(2).array()
    @Test fun roundTripFieldsAndUnits() {
        assertArrayEquals(byteArrayOf(3,0,0,0,7,0,0,0), V3ClockExchange.request(7))
        val r = V3ClockExchange.decode(response(),7,1_000_000,1_500_000)!!
        assertEquals(100L,r.deviceReceiveUs)
        assertEquals(200L,r.devicePreparedUs)
        assertEquals(900_000L,r.bounds.earliestOffsetNs)
        assertEquals("01000000000000000200000000000000",r.bootId)
    }
    @Test fun rejectsStaleInvalidOrTruncatedResponse() {
        assertNull(V3ClockExchange.decode(response(),8,1_000_000,1_500_000))
        assertNull(V3ClockExchange.decode(response().copyOf(23),7,1_000_000,1_500_000))
        assertNull(V3ClockExchange.decode(response().copyOf(24),7,1_000_000,1_500_000))
        val zero=response(); for(i in 24..39) zero[i]=0
        assertNull(V3ClockExchange.decode(zero,7,1_000_000,1_500_000))
        for (offset in listOf(0,1,3)) {
            val b=response(); b[offset]=2
            assertNull(V3ClockExchange.decode(b,7,1_000_000,1_500_000))
        }
        val unsupported=response(); unsupported[2]=3
        assertNull(V3ClockExchange.decode(unsupported,7,1_000_000,1_500_000))
    }
    @Test fun acceptsReadPreparationRevisionWithoutCallingItRadioTransmit() {
        val b=response(); b[2]=2
        assertEquals(2,V3ClockExchange.decode(b,7,1_000_000,1_500_000)!!.timestampRevision)
    }
    @Test fun rejectsInvalidClockOrder() {
        assertNull(V3ClockExchange.decode(response(),7,1_500_000,1_000_000))
        val b=response(); ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).putLong(16,99)
        assertNull(V3ClockExchange.decode(b,7,1_000_000,1_500_000))
    }
}
