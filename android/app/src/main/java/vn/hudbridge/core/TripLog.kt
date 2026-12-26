package vn.hudbridge.core

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** Cộng dồn quãng đường và thời gian chạy theo ngày, cho màn "Chuyến đi" của HUD. */
class TripLog(saved: String = "") {
    private class Span(var meters: Double = 0.0, var seconds: Double = 0.0)

    private val days = sortedMapOf<LocalDate, Span>()
    private var current = Span()

    init {
        for (line in saved.lines()) {
            val p = line.split(',')
            if (p.size != 3) continue
            val day = runCatching { LocalDate.parse(p[0]) }.getOrNull() ?: continue
            days[day] = Span(p[1].toDoubleOrNull() ?: continue, p[2].toDoubleOrNull() ?: continue)
        }
    }

    fun add(today: LocalDate, speedMps: Float, seconds: Double) {
        if (speedMps < MIN_MPS || seconds <= 0) return
        for (s in listOf(days.getOrPut(today) { Span() }, current)) {
            s.meters += speedMps * seconds
            s.seconds += seconds
        }
    }

    /** Bắt đầu chuyến mới: số "chuyến này" về 0, số theo ngày và tháng giữ nguyên. */
    fun startNew() {
        current = Span()
    }

    /** Dạng lưu; chỉ giữ tháng này và tháng trước. */
    fun save(today: LocalDate): String {
        val from = YearMonth.from(today).minusMonths(1).atDay(1)
        days.keys.removeAll { it < from }
        return days.entries.joinToString("\n") { (d, s) -> String.format(Locale.ROOT, "%s,%.0f,%.0f", d, s.meters, s.seconds) }
    }

    /** Bản tin {"t":"trip"} của firmware (trip_link.h): [km, phút chạy]. */
    fun message(today: LocalDate): String {
        val month = YearMonth.from(today)
        val last = month.minusMonths(1)
        fun day(d: LocalDate) = json(listOfNotNull(days[d]))
        fun month(m: YearMonth) = json(days.filterKeys { YearMonth.from(it) == m }.values)
        return "{\"t\":\"trip\",\"m\":${month.monthValue},\"lm\":${last.monthValue}," +
            "\"today\":${day(today)},\"yday\":${day(today.minusDays(1))}," +
            "\"month\":${month(month)},\"prev\":${month(last)},\"cur\":${json(listOf(current))}}\n"
    }

    private fun json(s: Collection<Span>) =
        String.format(Locale.ROOT, "[%.1f,%d]", s.sumOf { it.meters } / 1000, (s.sumOf { it.seconds } / 60).toInt())

    private companion object {
        /** Chậm hơn mức này coi như đứng yên (GPS trôi). */
        const val MIN_MPS = 0.8f
    }
}
