package vn.hudbridge.core

/**
 * Gộp dữ liệu từ nhiều ứng dụng bản đồ thành một trạng thái gửi HUD.
 *
 * - Chỉ đường: lấy từ nguồn đang dẫn đường được cập nhật gần nhất
 *   (Waze Mod được ưu tiên nếu đang dẫn đường).
 * - Giới hạn tốc độ / cảnh báo: nếu nguồn chỉ đường không có (vd Google Maps)
 *   mà Waze Mod đang chạy thì lấy từ Waze Mod.
 */
class SourceMixer(
    // App bản đồ có thể im lặng nhiều phút (kẹt xe, đường cao tốc thẳng). Nguồn thông báo được kết thúc
    // khi thông báo bị gỡ, nên mốc này chỉ để phòng hờ.
    private val navStaleMs: Long = 15 * 60_000,
    private val wazeNavStaleMs: Long = 60_000,
    private val extraStaleMs: Long = 10_000,
) {
    private data class Entry(val info: NavInfo, val navigating: Boolean, val at: Long)

    private val entries = LinkedHashMap<String, Entry>()

    @Synchronized fun update(sourceKey: String, info: NavInfo, navigating: Boolean, now: Long) {
        entries[sourceKey] = Entry(info, navigating, now)
    }

    @Synchronized fun end(sourceKey: String) {
        entries.remove(sourceKey)
    }

    @Synchronized fun activeSources(now: Long): List<String> =
        entries.filter { (k, e) -> now - e.at < (if (k in EXTRA_SOURCES) extraStaleMs else navStaleMs) }.keys.toList()

    /** Xoá mọi nguồn đọc từ thông báo (khi mất quyền đọc thông báo hoặc đọc lại từ đầu). */
    @Synchronized fun endNotificationSources() {
        entries.keys.retainAll(EXTRA_SOURCES.toSet())
    }

    /** Kết quả gộp: [navigating] = có tuyến đang chỉ đường; [at] = mốc cập nhật của nguồn chỉ đường. */
    data class Picked(val info: NavInfo?, val navigating: Boolean, val at: Long)

    @Synchronized fun pick(now: Long): Picked {
        val fresh = entries.filterValues { now - it.at < navStaleMs }
        val waze = fresh[WAZE_MOD]
        val nav = when {
            waze != null && waze.navigating && now - waze.at < extraStaleMs -> waze
            else -> fresh.filter { (k, e) -> e.navigating && k !in EXTRA_SOURCES }.values.maxByOrNull { it.at }
                ?: waze?.takeIf { it.navigating && now - it.at < wazeNavStaleMs }
        }
        // Nguồn phụ cho giới hạn tốc độ / cảnh báo: Waze Mod trước, rồi widget, bong bóng, màn hình VietMap Live.
        val extras = EXTRA_SOURCES.mapNotNull { fresh[it] }.filter { now - it.at < extraStaleMs }
        val extraLimit = extras.firstNotNullOfOrNull { it.info.limitKmh }
        val extraAlerts = extras.map { it.info.alerts }.firstOrNull { it.isNotEmpty() } ?: emptyList()
        val extraSpeed = extras.firstNotNullOfOrNull { it.info.speedKmh }
        if (nav == null) {
            // Không dẫn đường: vẫn gửi giới hạn tốc độ / cảnh báo nếu nguồn phụ có.
            val first = extras.firstOrNull() ?: return Picked(null, false, 0L)
            return Picked(
                first.info.copy(limitKmh = extraLimit, alerts = extraAlerts, speedKmh = extraSpeed),
                false, first.at,
            )
        }
        var info = nav.info
        info = info.copy(
            limitKmh = info.limitKmh ?: extraLimit,
            alerts = info.alerts.ifEmpty { extraAlerts },
            speedKmh = info.speedKmh ?: extraSpeed,
        )
        return Picked(info, true, nav.at)
    }

    companion object {
        const val WAZE_MOD = "waze-mod"
        /** Giới hạn tốc độ / cảnh báo đọc từ cửa sổ VietMap Live qua dịch vụ Trợ năng. */
        const val VIETMAP_SCREEN = "vietmap-screen"
        /** Giới hạn tốc độ / cảnh báo đọc từ widget VietMap Live mà HUD Bridge tự gắn. */
        const val VIETMAP_WIDGET = "vietmap-widget"
        /** Giới hạn tốc độ / cảnh báo đọc từ ảnh bong bóng nổi của VietMap Live. */
        const val VIETMAP_BUBBLE = "vietmap-bubble"
        private val EXTRA_SOURCES = listOf(WAZE_MOD, VIETMAP_WIDGET, VIETMAP_BUBBLE, VIETMAP_SCREEN)
    }
}
