package vn.hudbridge

import org.junit.Assert.assertEquals
import org.junit.Test
import vn.hudbridge.core.HlpEncoder
import vn.hudbridge.core.TripLog
import java.time.LocalDate

class TripLogTest {
    private val day = LocalDate.of(2026, 1, 1)

    @Test fun sumsAcrossDaysAndMonths() {
        val t = TripLog("2025-12-31,12000,1800\n2025-11-30,5000,60\nhỏng")
        repeat(600) { t.add(day, 10f, 1.0) }
        t.add(day, 0.3f, 100.0) // GPS trôi khi đứng yên
        assertEquals(
            "{\"t\":\"trip\",\"m\":1,\"lm\":12,\"today\":[6.0,10],\"yday\":[12.0,30]," +
                "\"month\":[6.0,10],\"prev\":[12.0,30],\"cur\":[6.0,10]}\n", t.message(day))
        assertEquals("2025-12-31,12000,1800\n2026-01-01,6000,600", t.save(day))
    }

    @Test fun hiCarriesClock() =
        assertEquals("{\"v\":1,\"t\":\"hi\",\"unix\":1767225600,\"tz\":420}\n", HlpEncoder.hi(1767225600, 420))
}
