package vn.hudbridge.core

/**
 * Đọc số liệu từ widget "Cảnh báo" của VietMap Live khi HUD Bridge tự gắn
 * (host) widget đó, giống cách bong bóng tốc độ của TomJerry Auto làm.
 *
 * Tên các view lấy theo TomJerry Auto (WidgetHud.java), đã chạy thực tế với
 * VietMap Live: speed_limit_widget_text_view, current_speed_textview,
 * unit_textView, và hai ô cảnh báo phía trước (al_upcoming_alert_left/right).
 * VietMap có thể đổi tên view ở phiên bản mới.
 */
object VietMapWidgetParser {
    /** Một view trong widget: chữ (nếu là TextView), có đang hiện hay không, và mã biểu tượng (nếu là ImageView). */
    data class Field(val text: String? = null, val shown: Boolean = true, val iconKey: String? = null)

    private class Slot(
        val container: String, val limitBox: String, val limitText: String,
        val image: String, val distance: String,
    )

    private val SLOTS = listOf(
        Slot("al_upcoming_alert_left", "warning_speed_limit", "warning_speed_limit_widget_text_view",
            "warning_alert_image", "warning_speed_distance_text_view"),
        Slot("al_upcoming_alert_right", "second_warning_speed_limit", "second_speed_limit_widget_text_view",
            "second_warning_alert_image", "second_warning_speed_distance_text_view"),
    )

    /** Tên view mà widget VietMap phải có thì mới coi là widget đúng. */
    val KEY_VIEWS = setOf("speed_limit_widget_text_view", "current_speed_textview")

    /**
     * [fields]: tên view (phần sau ":id/") → nội dung.
     * [iconKinds]: mã biểu tượng → mã cảnh báo hud_alert_t (học dần từ nhật ký).
     * Trả về null nếu không phải widget VietMap.
     */
    fun parse(fields: Map<String, Field>, iconKinds: Map<String, Int> = emptyMap()): NavInfo? {
        val limitF = fields["speed_limit_widget_text_view"]
        val speedF = fields["current_speed_textview"]
        if (limitF?.text == null && speedF?.text == null) return null
        val limit = num(limitF?.text)?.takeIf { it in 5..150 && limitF?.shown != false }
        val speed = num(speedF?.text)?.takeIf { it in 0..300 && speedF?.shown != false }
        val alerts = SLOTS.mapNotNull { slot(fields, it, iconKinds) }
        return NavInfo(source = "VietMap Live (widget)", limitKmh = limit, speedKmh = speed, alerts = alerts)
    }

    private fun slot(fields: Map<String, Field>, s: Slot, iconKinds: Map<String, Int>): Alert? {
        if (fields[s.container]?.shown == false) return null
        val distText = fields[s.distance]?.takeIf { it.shown }?.text?.trim().orEmpty()
        if (distText.isEmpty() || distText == "--") return null
        val dist = distanceM(distText) ?: 0
        val box = fields[s.limitBox]
        if (box == null || box.shown) {
            num(fields[s.limitText]?.text)?.takeIf { it in 5..150 }?.let {
                return Alert(ALERT_SPEED_SIGN, dist, it)
            }
        }
        val icon = fields[s.image]?.takeIf { it.shown }?.iconKey
        val kind = icon?.let { iconKinds[it] } ?: ALERT_GENERIC
        return Alert(kind, dist)
    }

    /** hud_alert_t: HUD_ALERT_SPEED_DROP (biển giới hạn phía trước, kèm số). */
    const val ALERT_SPEED_SIGN = 8
    /** hud_alert_t: HUD_ALERT_HAZARD, dùng khi chưa nhận ra biểu tượng. */
    const val ALERT_GENERIC = 4

    private val DIST = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)?""", RegexOption.IGNORE_CASE)

    fun distanceM(s: String): Int? {
        val m = DIST.find(s) ?: return null
        val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return Math.round(if (m.groupValues[2].lowercase() == "km") n * 1000 else n).toInt()
    }

    private fun num(s: String?): Int? = s?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() && it.length <= 3 }?.toInt()

    /** Dạng chữ để ghi nhật ký. */
    fun dump(fields: Map<String, Field>): String = fields.entries.joinToString("\n") { (k, f) ->
        "$k | ${f.text ?: ""} | ${if (f.shown) "hiện" else "ẩn"}${f.iconKey?.let { " | icon=$it" } ?: ""}"
    }
}
