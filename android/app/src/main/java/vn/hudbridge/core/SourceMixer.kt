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
    private val navStaleMs: Long = 60_000,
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
        entries.filter { (_, e) -> now - e.at < navStaleMs }.keys.toList()

    /** Kết quả gộp: [navigating] = có tuyến đang chỉ đường; [at] = mốc cập nhật của nguồn chỉ đường. */
    data class Picked(val info: NavInfo?, val navigating: Boolean, val at: Long)

    @Synchronized fun pick(now: Long): Picked {
        val fresh = entries.filterValues { now - it.at < navStaleMs }
        val waze = fresh[WAZE_MOD]
        val nav = when {
            waze != null && waze.navigating && now - waze.at < extraStaleMs -> waze
            else -> fresh.values.filter { it.navigating && it !== waze }.maxByOrNull { it.at }
                ?: waze?.takeIf { it.navigating }
        }
        val extra = waze?.takeIf { now - it.at < extraStaleMs }?.info
        if (nav == null) {
            // Không dẫn đường: vẫn gửi giới hạn tốc độ / cảnh báo nếu Waze Mod có.
            return Picked(extra, false, waze?.at ?: 0L)
        }
        var info = nav.info
        if (extra != null && info !== extra) {
            info = info.copy(
                limitKmh = info.limitKmh ?: extra.limitKmh,
                alerts = info.alerts.ifEmpty { extra.alerts },
                speedKmh = info.speedKmh ?: extra.speedKmh,
            )
        }
        return Picked(info, true, nav.at)
    }

    companion object {
        const val WAZE_MOD = "waze-mod"
    }
}
