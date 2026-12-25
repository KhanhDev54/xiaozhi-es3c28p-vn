package vn.hudbridge.core

/**
 * Mã rẽ theo `hud_turn_t` trong firmware wazehud-esp32 (firmware/main/app/hud_state.h).
 * Không được đổi số: firmware hiểu theo đúng các số này.
 */
enum class Turn(val code: Int) {
    NONE(0),
    CONTINUE(1),
    LEFT(2),
    RIGHT(3),
    SLIGHT_LEFT(4),
    SLIGHT_RIGHT(5),
    SHARP_LEFT(6),
    SHARP_RIGHT(7),
    U_TURN(8),
    U_TURN_RIGHT(9),
    ROUNDABOUT(10),
    ROUNDABOUT_LEFT(11),
    ROUNDABOUT_RIGHT(12),
    KEEP_LEFT(13),
    KEEP_RIGHT(14),
    EXIT_LEFT(15),
    EXIT_RIGHT(16),
    ARRIVE(17),
    FERRY(18),
    ROUNDABOUT_STRAIGHT(19),
}

/**
 * Một cảnh báo trên đường. [kind] theo `hud_alert_t` của firmware
 * (1 cảnh sát, 2 camera tốc độ, 3 camera đèn đỏ, 5 tai nạn, 6 kẹt xe…).
 */
data class Alert(
    val kind: Int,
    /** Mét; -1 = nguồn không cho biết. */
    val distanceM: Int,
    val value: Int? = null,
    /** Chỉ với kẹt xe: mức độ 1..5 và số phút chậm. */
    val severity: Int? = null,
    val delayMin: Int? = null,
)

/** Một làn đường, tính từ trái sang: các hướng được đi và các hướng nên đi (bit theo `hud_lane_t`: 1 thẳng, 2 chếch trái, 4 trái…). */
data class Lane(val directions: Int, val recommended: Int)

/** Một trạng thái dẫn đường gửi sang HUD (message `s` của HLP/1). Trường null thì không gửi. */
data class HudState(
    val nav: Boolean = false,
    val speedKmh: Int? = null,
    val limitKmh: Int? = null,
    val turn: Turn = Turn.NONE,
    val distanceM: Int? = null,
    val roundaboutExit: Int? = null,
    val street: String? = null,
    val eta: String? = null,
    val remainingMin: Int? = null,
    val remainingM: Int? = null,
    val alerts: List<Alert> = emptyList(),
    val thenTurn: Turn = Turn.NONE,
    /** Đường đang đi; [street] là đường sẽ rẽ vào. Chỉ có khi nguồn cho biết cả hai. */
    val currentStreet: String? = null,
    val lanes: List<Lane> = emptyList(),
    /** Hình chỗ rẽ của app bản đồ; HUD vẽ hình này thay cho hình theo [turn]. */
    val picture: TurnPicture? = null,
    /** Chỉ coi là vượt tốc khi tốc độ > giới hạn + giá trị này. */
    val overToleranceKmh: Int = 0,
) {
    val over get() = speedKmh != null && limitKmh != null && speedKmh > limitKmh + overToleranceKmh
    /** Sắp chạm hoặc vừa quá vạch mà chưa tới ngưỡng báo. Cùng mốc 5 km/h với `hud_near_limit` của firmware. */
    val near get() = !over && speedKmh != null && limitKmh != null && speedKmh > 0 && speedKmh >= limitKmh - 5
}

/** Dựng dòng JSON HLP/1 (kết thúc bằng `\n`, tối đa 512 byte). */
object HlpEncoder {
    const val MAX_FRAME = 512
    private const val MAX_STREET_CODEPOINTS = 40
    private const val MAX_LANES = 12

    fun state(s: HudState, timestampMs: Long): String {
        val f = LinkedHashMap<String, Any>()
        f["v"] = 1
        f["t"] = "s"
        f["nav"] = if (s.nav) 1 else 0
        s.speedKmh?.let { f["spd"] = it }
        s.limitKmh?.let {
            f["lim"] = it
            // Firmware đọc "over" như số (get_int), nên gửi 1/0 chứ không gửi true/false.
            if (s.speedKmh != null) f["over"] = if (s.over) 1 else 0
        }
        if (s.nav) {
            f["trn"] = s.turn.code
            f["dst"] = s.distanceM ?: -1
            s.picture?.let { f["pic"] = it.id }
            s.roundaboutExit?.let { f["exit"] = it }
            // Firmware: st = đường đang đi, st2 = đường kế tiếp. Chỉ có một tên thì để ở st.
            val street = s.street?.let { truncateCodepoints(it, MAX_STREET_CODEPOINTS) }
            val current = s.currentStreet?.let { truncateCodepoints(it, MAX_STREET_CODEPOINTS) }
            (current ?: street)?.let { f["st"] = it }
            if (current != null && street != null) f["st2"] = street
            if (s.thenTurn != Turn.NONE) f["trn2"] = s.thenTurn.code
            if (s.lanes.isNotEmpty()) {
                f["lan"] = Raw(s.lanes.take(MAX_LANES).joinToString(",", "[", "]") { "[${it.directions},${it.recommended}]" })
            }
            s.eta?.let { f["eta"] = it }
            s.remainingMin?.let { f["rmin"] = it }
            s.remainingM?.let {
                f["rm"] = it
                f["rkm"] = Math.round(it / 100.0) / 10.0
            }
        }
        if (s.alerts.isNotEmpty()) f["alrs"] = Raw(alertsJson(s.alerts.take(4)))
        f["ts"] = timestampMs
        var line = toJson(f)
        // Quá dài thì bỏ dần thứ ít cần nhất: đường đang đi, làn đường, rồi mới tới đường sẽ rẽ vào.
        val drops = listOf<() -> Unit>(
            { f.remove("st2")?.let { f["st"] = it } },
            { f.remove("lan") },
            { f.remove("st") },
        )
        for (drop in drops) {
            if (line.toByteArray(Charsets.UTF_8).size + 1 <= MAX_FRAME) break
            drop()
            line = toJson(f)
        }
        return line + "\n"
    }

    /** Giá trị đã là JSON, chèn nguyên văn. */
    private class Raw(val json: String) { override fun toString() = json }

    private fun alertsJson(list: List<Alert>) = list.joinToString(",", "[", "]") { a ->
        "{\"k\":${a.kind},\"d\":${a.distanceM}" + (a.value?.let { ",\"v\":$it" } ?: "") +
            (a.severity?.let { ",\"s\":$it" } ?: "") + (a.delayMin?.let { ",\"m\":$it" } ?: "") + "}"
    }

    /** Lời chào kèm giờ thật: HUD không có pin đồng hồ, cần giờ để hiện đồng hồ và tự đổi giao diện ngày/đêm. */
    fun hi(unixSeconds: Long, tzMinutes: Int): String =
        "{\"v\":1,\"t\":\"hi\",\"unix\":$unixSeconds,\"tz\":$tzMinutes}\n"

    fun ping(): String = "{\"v\":1,\"t\":\"ping\"}\n"

    fun truncateCodepoints(text: String, max: Int): String {
        val count = text.codePointCount(0, text.length)
        if (count <= max) return text
        return text.substring(0, text.offsetByCodePoints(0, max))
    }

    private fun toJson(fields: Map<String, Any>): String = buildString {
        append('{')
        var first = true
        for ((k, v) in fields) {
            if (!first) append(',')
            first = false
            append('"').append(k).append("\":")
            when (v) {
                is String -> appendJsonString(v)
                is Boolean -> append(if (v) "true" else "false")
                else -> append(v.toString())
            }
        }
        append('}')
    }

    private fun StringBuilder.appendJsonString(s: String) {
        append('"')
        for (c in s) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' -> append(String.format("\\u%04x", c.code))
                else -> append(c)
            }
        }
        append('"')
    }
}
