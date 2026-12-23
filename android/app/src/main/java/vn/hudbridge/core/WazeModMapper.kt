package vn.hudbridge.core

/**
 * Chuyển bản tin từ API dữ liệu của Waze Mod (Android) sang [NavInfo].
 *
 * Tên khoá lấy theo dự án phucdt1234/Vietnav-companion-app (MIT). Mã rẽ và mã
 * cảnh báo được chuyển thẳng vì giao thức HLP/1 dùng chung bảng mã với Waze Mod
 * (theo so sánh bảng mã, chưa kiểm chứng trên máy thật); mã lạ sẽ thành NONE /
 * cảnh báo chung ở phía firmware.
 */
object WazeModMapper {
    interface Snapshot {
        fun bool(key: String): Boolean
        fun int(key: String): Int?
        fun string(key: String): String?
        fun alerts(): List<Snapshot>
    }

    fun toNavInfo(s: Snapshot): NavInfo {
        val navigating = s.bool("navigating")
        val speed = s.int("speed")?.takeIf { it >= 0 }
        val limit = s.int("speed_limit")?.takeIf { it > 0 }
        val alerts = s.alerts().mapNotNull { a ->
            val kind = a.int("type") ?: a.int("class") ?: return@mapNotNull null
            val d = a.int("distance_m")?.takeIf { it >= 0 } ?: return@mapNotNull null
            if (kind <= 0) null else Alert(kind, d)
        }.sortedBy { it.distanceM }.take(4)

        if (!navigating) {
            return NavInfo(
                turn = Turn.NONE, street = s.string("current_street")?.ifBlank { null },
                source = "Waze", limitKmh = limit, speedKmh = speed, alerts = alerts,
            )
        }
        val code = s.int("turn") ?: 0
        val turn = Turn.entries.firstOrNull { it.code == code } ?: Turn.NONE
        val dist = s.int("turn_distance_m")?.takeIf { it >= 0 }
        val exit = s.int("roundabout_exit")?.takeIf { it > 0 }
        val street = s.string("next_street")?.ifBlank { null } ?: s.string("current_street")?.ifBlank { null }
        return NavInfo(
            turn = turn,
            distanceM = dist,
            roundaboutExit = exit,
            street = street,
            eta = s.string("eta_clock")?.ifBlank { null },
            remainingMin = s.int("eta_minutes")?.takeIf { it >= 0 },
            source = "Waze",
            limitKmh = limit,
            speedKmh = speed,
            alerts = alerts,
        )
    }

    /** Waze Mod đang dẫn đường hay chỉ chạy tự do (không có tuyến). */
    fun isNavigating(s: Snapshot) = s.bool("navigating")
}
