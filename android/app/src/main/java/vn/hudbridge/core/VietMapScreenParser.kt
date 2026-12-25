package vn.hudbridge.core

/**
 * Đọc giới hạn tốc độ và cảnh báo từ cửa sổ của VietMap Live (màn chính hoặc
 * bong bóng nổi khi app chạy nền), qua cây giao diện mà dịch vụ Trợ năng thấy.
 *
 * Ý tưởng theo leolionart/AADisplay-DuoScreen và tuanha2002/Hudrelay2.0 (đọc
 * VietMap Live bằng AccessibilityService). Tên view và câu chữ của VietMap Live
 * không được công bố và có thể đổi theo phiên bản; các quy tắc dưới đây là ước
 * đoán, cần đối chiếu với cây giao diện thật (app ghi vào nhật ký).
 */
object VietMapScreenParser {
    data class Node(val id: String?, val text: String?, val desc: String?) {
        val all: String get() = listOfNotNull(text, desc).joinToString(" ").trim()
    }

    private val NUMBER = Regex("""(?<!\d)(\d{1,3})(?!\d)""")
    private val LIMIT_WORDS = Regex("""(giới hạn|tốc độ tối đa|tối đa|speed limit|limit)\D{0,15}(\d{1,3})""", RegexOption.IGNORE_CASE)
    private val DIST = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val SKIP = listOf("pin", "%", "wifi", "bluetooth", "km/h hiện tại")

    fun parse(nodes: List<Node>): NavInfo {
        val useful = nodes.filter { n -> n.all.isNotEmpty() || n.id != null }
        // Nếu cửa sổ dùng cùng tên view với widget "Cảnh báo" (theo TomJerry Auto) thì đọc theo tên view.
        val byId = useful.filter { it.id != null }.associate {
            it.id!!.substringAfter(":id/") to VietMapWidgetParser.Field(text = it.text ?: it.desc)
        }
        VietMapWidgetParser.parse(byId)?.let { w ->
            if (w.limitKmh != null || w.alerts.isNotEmpty()) return w.copy(source = "VietMap Live", speedKmh = null)
        }
        return NavInfo(
            source = "VietMap Live",
            limitKmh = findLimit(useful),
            alerts = findAlerts(useful),
        )
    }

    fun findLimit(nodes: List<Node>): Int? {
        // 1. View có tên chứa "limit" / "speed_sign": lấy số trong đó.
        for (n in nodes) {
            val id = n.id?.lowercase() ?: continue
            if (id.contains("warning") || id.contains("second_")) continue // biển phía trước, không phải giới hạn hiện tại
            if (!(id.contains("limit") || id.contains("speed_sign") || id.contains("max_speed") || id.contains("maxspeed"))) continue
            NUMBER.findAll(n.all).map { it.value.toInt() }.firstOrNull { isPlausibleLimit(it) }?.let { return it }
        }
        // 2. Câu chữ "giới hạn 60", "tốc độ tối đa 80 km/h".
        for (n in nodes) {
            val t = n.all
            if (SKIP.any { t.lowercase().contains(it) }) continue
            LIMIT_WORDS.find(t)?.groupValues?.get(2)?.toIntOrNull()?.takeIf { isPlausibleLimit(it) }?.let { return it }
        }
        return null
    }

    private fun isPlausibleLimit(v: Int) = v in 5..150 && v % 5 == 0

    private data class Rule(val kind: Int, val words: List<String>)

    // Mã theo hud_alert_t của firmware.
    private val RULES = listOf(
        Rule(3, listOf("đèn đỏ", "vượt đèn")),
        Rule(2, listOf("camera", "phạt nguội", "bắn tốc độ", "đo tốc độ")),
        Rule(1, listOf("cảnh sát", "csgt", "chốt")),
        Rule(10, listOf("hết cấm vượt")),
        Rule(9, listOf("cấm vượt")),
        Rule(24, listOf("hết khu dân cư")),
        Rule(23, listOf("khu dân cư")),
        Rule(12, listOf("trạm thu phí", "thu phí")),
        Rule(11, listOf("đường sắt", "giao cắt đường sắt")),
        Rule(57, listOf("trường học")),
        Rule(14, listOf("công trình", "thi công")),
    )

    fun findAlerts(nodes: List<Node>): List<Alert> {
        val out = LinkedHashMap<Int, Alert>()
        for ((i, n) in nodes.withIndex()) {
            val t = n.all.lowercase()
            if (t.isEmpty()) continue
            val rule = RULES.firstOrNull { r -> r.words.any { t.contains(it) } } ?: continue
            if (rule.kind in out) continue
            // Khoảng cách: trong cùng view, hoặc ở view ngay sau (bong bóng thường tách chữ và số).
            // Chỉ mượn số ở view sau nếu view đó không phải một cảnh báo khác. Không rõ khoảng cách = 0 (đang ở trong vùng).
            val next = nodes.getOrNull(i + 1)?.takeIf { nx ->
                val nt = nx.all.lowercase()
                RULES.none { r -> r.words.any { nt.contains(it) } }
            }
            val d = distanceIn(n.all) ?: next?.let { distanceIn(it.all) } ?: 0
            out[rule.kind] = Alert(rule.kind, d)
        }
        return out.values.sortedBy { it.distanceM }.take(4)
    }

    private fun distanceIn(s: String): Int? {
        val m = DIST.find(s) ?: return null
        val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return Math.round(if (m.groupValues[2].lowercase() == "km") n * 1000 else n).toInt()
    }

    /** Dạng chữ của cây giao diện để ghi nhật ký (giúp chỉnh quy tắc theo app thật). */
    fun dump(nodes: List<Node>, max: Int = 40): String = nodes.filter { it.all.isNotEmpty() }.take(max)
        .joinToString("\n") { "${it.id?.substringAfter(":id/") ?: "-"} | ${it.text ?: ""} | ${it.desc ?: ""}" }
}
