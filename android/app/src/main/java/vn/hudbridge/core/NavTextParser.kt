package vn.hudbridge.core

import java.text.Normalizer
import java.util.Locale

/** Thông tin rút ra từ một thông báo dẫn đường của Google Maps. */
data class NavInfo(
    val turn: Turn = Turn.NONE,
    val distanceM: Int? = null,
    val roundaboutExit: Int? = null,
    val street: String? = null,
    val eta: String? = null,
    val remainingMin: Int? = null,
    val remainingM: Int? = null,
    val rerouting: Boolean = false,
    /** Ứng dụng bản đồ gửi dữ liệu, vd "Google Maps". */
    val source: String = "",
    /** Chỉ có khi nguồn cung cấp (vd Waze Mod). */
    val limitKmh: Int? = null,
    val speedKmh: Int? = null,
    val alerts: List<Alert> = emptyList(),
    /** Hướng rẽ và tên đường của chỗ rẽ kế sau chỗ này. */
    val thenTurn: Turn = Turn.NONE,
    val currentStreet: String? = null,
    val lanes: List<Lane> = emptyList(),
    val picture: TurnPicture? = null,
)

/**
 * Đọc chữ trong thông báo Google Maps (tiếng Việt và tiếng Anh).
 *
 * Google Maps không công bố định dạng thông báo. Các cụm từ bên dưới là ước đoán
 * từ cách Google Maps thường viết; cần đối chiếu với thông báo thật (xem nhật ký
 * trong app) rồi bổ sung.
 *
 *  - title:   thường là khoảng cách tới chỗ rẽ, vd "200 m"
 *  - text:    câu chỉ dẫn, vd "Rẽ phải vào Nguyễn Huệ"
 *  - subText: dòng thời gian, vd "15 phút · 7,8 km · 14:30"
 */
object NavTextParser {

    fun parse(title: String?, text: String?, subText: String?): NavInfo {
        val t = clean(title)
        val x = clean(text)
        val sub = clean(subText)

        val distance = parseDistanceM(t) ?: parseLeadingDistanceM(x)
        // Có máy để câu chỉ dẫn ở title và khoảng cách ở text: chọn câu dài hơn làm chỉ dẫn.
        val instruction = if (parseDistanceM(t) == null && t.length > x.length) t else x

        val rerouting = isRerouting(instruction)
        val turn = if (rerouting) Turn.NONE else parseTurn(instruction)
        val exit = if (turn.isRoundabout()) parseExitNumber(instruction) else null
        val street = parseStreet(instruction)

        val trip = parseTrip(sub)
        return NavInfo(
            turn = turn,
            distanceM = distance,
            roundaboutExit = exit,
            street = street,
            eta = trip.eta,
            remainingMin = trip.minutes,
            remainingM = trip.meters,
            rerouting = rerouting,
        )
    }

    /** App bản đồ hay dùng dấu cách không ngắt giữa số và đơn vị ("200\u00A0m") và ký tự hướng chữ ẩn. */
    private fun clean(s: String?): String =
        s?.replace(Regex("[\\u00A0\\u202F\\u2007\\u2009]"), " ")
            ?.replace(Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069]"), "")?.trim().orEmpty()

    // ---------- Khoảng cách ----------

    private val DISTANCE = Regex(
        """(\d+(?:[.,]\d+)?)\s*(km|m|mi|ft|yd|dặm)(?![\p{L}])""",
        RegexOption.IGNORE_CASE,
    )

    /** "200 m" -> 200, "1,2 km" -> 1200, "0.3 mi" -> 483. */
    fun parseDistanceM(s: String): Int? {
        val m = DISTANCE.find(s) ?: return null
        return toMeters(m.groupValues[1], m.groupValues[2])
    }

    private fun parseLeadingDistanceM(s: String): Int? {
        val m = DISTANCE.find(s) ?: return null
        return if (m.range.first <= 3) toMeters(m.groupValues[1], m.groupValues[2]) else null
    }

    private fun toMeters(number: String, unit: String): Int? {
        // "1.200 m" là 1200 mét (dấu phân cách hàng nghìn), không phải 1,2 mét.
        val thousands = unit.lowercase(Locale.ROOT) in setOf("m", "ft", "yd") && Regex("""\d{1,3}[.,]\d{3}""").matches(number)
        val n = (if (thousands) number.filter { it.isDigit() } else number.replace(',', '.')).toDoubleOrNull() ?: return null
        val meters = when (unit.lowercase(Locale.ROOT)) {
            "km" -> n * 1000
            "m" -> n
            "mi", "dặm" -> n * 1609.344
            "ft" -> n * 0.3048
            "yd" -> n * 0.9144
            else -> return null
        }
        return Math.round(meters).toInt()
    }

    // ---------- Hướng rẽ ----------

    /** Bỏ dấu, chữ thường, để so khớp cả khi máy hiển thị khác kiểu chữ. */
    fun fold(s: String): String {
        val lower = s.lowercase(Locale.ROOT).replace('đ', 'd')
        val noMarks = Normalizer.normalize(lower, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return " " + noMarks.replace(Regex("[^a-z0-9]+"), " ").trim() + " "
    }

    private fun String.hasAny(vararg words: String) = words.any { this.contains(" $it ") }

    private fun Turn.isRoundabout() = this == Turn.ROUNDABOUT || this == Turn.ROUNDABOUT_LEFT ||
        this == Turn.ROUNDABOUT_RIGHT || this == Turn.ROUNDABOUT_STRAIGHT

    fun isRerouting(instruction: String): Boolean {
        val f = fold(instruction)
        return f.hasAny("rerouting", "recalculating", "dang tinh lai", "tinh lai tuyen duong",
            "dang tim lai", "tim lai tuyen duong")
    }

    fun parseTurn(instruction: String): Turn {
        // Đọc phần trước tên đường trước, để tên như "Phà Đen", "Vòng Xoay…" không bị hiểu thành hướng rẽ.
        val lower = instruction.lowercase(Locale.ROOT)
        val cut = listOf(" vào ", " onto ").map { lower.indexOf(it) }.filter { it > 0 }.minOrNull()
        if (cut != null) {
            val head = turnOf(instruction.substring(0, cut))
            if (head != Turn.NONE && head != Turn.CONTINUE) return head
        }
        return turnOf(instruction)
    }

    private fun turnOf(instruction: String): Turn {
        // Bỏ phần "về phía …" vì tên điểm đến có thể chứa chữ như "Exit 5", "Phải".
        val f = fold(cutDestination(instruction))
        if (f.isBlank()) return Turn.NONE
        val left = f.hasAny("trai", "left")
        val right = f.hasAny("phai", "right")

        if (f.hasAny("diem den", "den noi", "da den", "destination", "arrive", "arrived", "you have arrived"))
            return Turn.ARRIVE
        if (f.hasAny("pha", "ferry")) return Turn.FERRY
        if (f.hasAny("vong xuyen", "bung binh", "vong xoay", "vong quay", "roundabout", "traffic circle", "rotary")) {
            return when {
                f.hasAny("di thang", "straight") -> Turn.ROUNDABOUT_STRAIGHT
                left && !right -> Turn.ROUNDABOUT_LEFT
                right && !left -> Turn.ROUNDABOUT_RIGHT
                else -> Turn.ROUNDABOUT
            }
        }
        if (f.hasAny("quay dau", "quay lai", "u turn", "uturn", "make a u", "quay xe")) {
            return if (right && !left) Turn.U_TURN_RIGHT else Turn.U_TURN
        }
        if (f.hasAny("loi ra", "duong nhanh", "exit", "ramp", "loi thoat")) {
            if (left && !right) return Turn.EXIT_LEFT
            if (right) return Turn.EXIT_RIGHT
        }
        if (f.hasAny("giu ben", "giu lan", "di ve ben", "di theo lan", "ben trai cua nga", "ben phai cua nga",
                "keep left", "keep right", "keep", "fork", "nga ba", "re nhanh")) {
            if (left && !right) return Turn.KEEP_LEFT
            if (right) return Turn.KEEP_RIGHT
        }
        if (f.hasAny("gat", "ngoat", "sharp", "re manh")) {
            if (left && !right) return Turn.SHARP_LEFT
            if (right) return Turn.SHARP_RIGHT
        }
        if (f.hasAny("chech", "re nhe", "hoi re", "nghieng", "slight", "slightly", "bear", "hoi")) {
            if (left && !right) return Turn.SLIGHT_LEFT
            if (right) return Turn.SLIGHT_RIGHT
        }
        if (left && !right) return Turn.LEFT
        if (right && !left) return Turn.RIGHT
        if (f.hasAny("di thang", "tiep tuc", "di tiep", "continue", "straight", "head", "di ve huong", "di theo"))
            return Turn.CONTINUE
        return Turn.NONE
    }

    private val DESTINATION_MARKERS = listOf(" về phía ", " hướng về ", " toward ", " towards ")

    private fun cutDestination(instruction: String): String {
        val lower = " " + instruction.lowercase(Locale.ROOT) + " "
        val i = DESTINATION_MARKERS.map { lower.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return instruction
        return if (i > 0) instruction.substring(0, i - 1) else instruction
    }

    private val ORDINALS_VI = mapOf(
        "nhat" to 1, "mot" to 1, "hai" to 2, "ba" to 3, "tu" to 4, "bon" to 4,
        "nam" to 5, "sau" to 6, "bay" to 7, "tam" to 8,
    )
    private val ORDINALS_EN = mapOf(
        "first" to 1, "second" to 2, "third" to 3, "fourth" to 4,
        "fifth" to 5, "sixth" to 6, "seventh" to 7, "eighth" to 8,
    )

    /** "đi theo lối ra thứ 2" -> 2, "take the 3rd exit" -> 3. */
    fun parseExitNumber(instruction: String): Int? {
        val f = fold(instruction)
        Regex(""" (?:loi ra|nga|exit) thu (\d+|[a-z]+) """).find(f)?.let { m ->
            val w = m.groupValues[1]
            return w.toIntOrNull() ?: ORDINALS_VI[w]
        }
        Regex(""" (\d+)(?:st|nd|rd|th) exit """).find(f)?.let { return it.groupValues[1].toIntOrNull() }
        for ((w, n) in ORDINALS_EN) if (f.contains(" $w exit ")) return n
        return null
    }

    // ---------- Tên đường ----------

    private val STREET_MARKERS = listOf(
        " vào ", " onto ", " lên ", " trên ", " to stay on ", " on ", " về phía ", " hướng về ",
        " hướng ", " toward ", " towards ",
    )
    private val STREET_CUT = listOf(" về phía ", " hướng về ", " toward ", " towards ", " rồi ", " then ")

    fun parseStreet(instruction: String): String? {
        val s = " " + instruction.replace(Regex("\\s+"), " ").trim() + " "
        if (s.isBlank()) return null
        val lower = s.lowercase(Locale.ROOT)
        var result: String? = null
        for (marker in STREET_MARKERS) {
            val i = lower.indexOf(marker)
            if (i >= 0) {
                result = s.substring(i + marker.length)
                break
            }
        }
        var r = (result ?: s).trim()
        val rl = " " + r.lowercase(Locale.ROOT) + " "
        for (cut in STREET_CUT) {
            val i = rl.indexOf(cut)
            if (i > 0) {
                r = r.substring(0, i - 1).trim()
                break
            }
        }
        r = r.trim(' ', '.', ',')
        return r.ifEmpty { null }
    }

    // ---------- Thời gian / quãng đường còn lại ----------

    data class Trip(val eta: String?, val minutes: Int?, val meters: Int?)

    private val CLOCK = Regex("""(\d{1,2}):(\d{2})\s*(sa|ch|am|pm|a\.m\.|p\.m\.)?""", RegexOption.IGNORE_CASE)
    private val HOURS = Regex("""(\d+)\s*(giờ|gio|hr|hrs|hour|hours|h)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val MINUTES = Regex("""(\d+)\s*(phút|phut|min|mins|minute|minutes|p)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val DAYS = Regex("""(\d+)\s*(ngày|ngay|day|days|d)(?![\p{L}])""", RegexOption.IGNORE_CASE)

    fun parseTrip(subText: String): Trip {
        if (subText.isBlank()) return Trip(null, null, null)
        var eta: String? = null
        var minutes: Int? = null
        var meters: Int? = null
        for (raw in subText.split('·', '•', '|')) {
            // Một phần có thể gồm nhiều số, vd "15 phút (7,8 km)": đọc xong số nào thì bỏ số đó ra.
            var part = raw.trim()
            if (part.isEmpty()) continue
            val clock = CLOCK.find(part)
            if (eta == null && clock != null) {
                var h = clock.groupValues[1].toInt()
                val mm = clock.groupValues[2]
                when (clock.groupValues[3].lowercase(Locale.ROOT).replace(".", "")) {
                    "ch", "pm" -> if (h < 12) h += 12
                    "sa", "am" -> if (h == 12) h = 0
                }
                eta = String.format(Locale.ROOT, "%02d:%s", h, mm)
                part = part.removeRange(clock.range)
            }
            val dist = if (meters == null) DISTANCE.find(part) else null
            if (dist != null) {
                meters = toMeters(dist.groupValues[1], dist.groupValues[2])
                part = part.removeRange(dist.range)
            }
            if (minutes == null) {
                val d = DAYS.find(part)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val h = HOURS.find(part)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val m = MINUTES.find(part)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                if (d + h + m > 0 || MINUTES.containsMatchIn(part)) minutes = d * 1440 + h * 60 + m
            }
        }
        return Trip(eta, minutes, meters)
    }
}
