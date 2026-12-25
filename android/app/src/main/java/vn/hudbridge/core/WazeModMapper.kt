package vn.hudbridge.core

/**
 * Chuyển bản tin từ API dữ liệu của Waze Mod (Android) sang [NavInfo].
 *
 * Khoá, mã rẽ và mã cảnh báo theo tài liệu https://wazemod.io.vn/tai-lieu/lien-ket-ung-dung.
 * HLP/1 dùng chung bảng mã nên chuyển thẳng; mã lạ thành NONE / cảnh báo chung ở phía firmware.
 * Chưa kiểm chứng trên máy thật.
 */
object WazeModMapper {
    interface Snapshot {
        fun bool(key: String): Boolean
        fun int(key: String): Int?
        fun string(key: String): String?
        fun long(key: String): Long?
        fun list(key: String): List<Snapshot>
    }

    fun toNavInfo(s: Snapshot): NavInfo {
        val navigating = s.bool("navigating")
        val speed = s.int("speed")?.takeIf { it >= 0 }
        val limit = s.int("speed_limit")?.takeIf { it > 0 }
        // Waze Mod đã xếp gần trước, xa sau; giữ nguyên thứ tự, kể cả cảnh báo không rõ khoảng cách.
        val alerts = s.list("alerts").mapNotNull { a ->
            val kind = a.int("type")?.takeIf { it > 0 } ?: return@mapNotNull null
            Alert(
                kind, a.int("distance_m")?.takeIf { it >= 0 } ?: -1,
                value = a.int("value")?.takeIf { it > 0 },
                severity = a.int("jam_severity")?.takeIf { it in 1..5 },
                delayMin = a.int("jam_delay_min")?.takeIf { it > 0 },
            )
        }.take(4)

        if (!navigating) {
            return NavInfo(
                turn = Turn.NONE, street = s.string("current_street")?.ifBlank { null },
                source = "Waze", limitKmh = limit, speedKmh = speed, alerts = alerts,
            )
        }
        val turn = turn(s.int("turn"))
        val dist = s.int("turn_distance_m")?.takeIf { it >= 0 }
        val exit = s.int("roundabout_exit")?.takeIf { it > 0 }
        val current = s.string("current_street")?.ifBlank { null }
        val street = s.string("next_street")?.ifBlank { null }
        return NavInfo(
            turn = turn,
            distanceM = dist,
            roundaboutExit = exit,
            street = street ?: current,
            currentStreet = current.takeIf { street != null },
            thenTurn = turn(s.int("then_turn")),
            lanes = s.list("lanes").map { Lane(it.int("directions") ?: 0, it.int("recommended") ?: 0) }.filter { it.directions in 1..255 },
            eta = s.string("eta_clock")?.ifBlank { null },
            remainingMin = s.int("eta_minutes")?.takeIf { it >= 0 },
            remainingM = s.int("remaining_m")?.takeIf { it >= 0 },
            source = "Waze",
            limitKmh = limit,
            speedKmh = speed,
            alerts = alerts,
        )
    }

    private fun turn(code: Int?): Turn = when (code) {
        20 -> Turn.U_TURN // quay đầu ở vòng xuyến: firmware không có hình riêng
        else -> Turn.entries.firstOrNull { it.code == code } ?: Turn.NONE
    }

    /** Waze Mod đang dẫn đường hay chỉ chạy tự do (không có tuyến). */
    fun isNavigating(s: Snapshot) = s.bool("navigating")
}
