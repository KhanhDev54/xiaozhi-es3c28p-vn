package vn.hudbridge.service

import vn.hudbridge.core.Alert
import vn.hudbridge.core.HudState
import vn.hudbridge.core.Turn

/** Chuyến đi giả để thử HUD mà không cần mở Google Maps hay chạy xe. */
class DemoRoute(private val speedKmh: Int = 42) {
    private data class Leg(val turn: Turn, val street: String, val lengthM: Int, val exit: Int? = null, val camera: Boolean = false)

    private val legs = listOf(
        Leg(Turn.CONTINUE, "Nguyễn Huệ", 400),
        Leg(Turn.RIGHT, "Lê Lợi", 300),
        Leg(Turn.SLIGHT_LEFT, "Hàm Nghi", 250),
        Leg(Turn.ROUNDABOUT, "Trần Hưng Đạo", 350, exit = 2),
        Leg(Turn.KEEP_RIGHT, "Võ Văn Kiệt", 500, camera = true),
        Leg(Turn.U_TURN, "Võ Văn Kiệt", 200),
        Leg(Turn.LEFT, "Calmette", 300),
        Leg(Turn.ARRIVE, "Điểm đến", 150),
    )
    private val totalM = legs.sumOf { it.lengthM }
    private var travelled = 0.0

    fun next(dtMs: Long): HudState {
        travelled += speedKmh / 3.6 * dtMs / 1000.0
        if (travelled >= totalM) travelled = 0.0
        var start = 0
        for (leg in legs) {
            if (travelled < start + leg.lengthM) {
                val dst = (start + leg.lengthM - travelled).toInt()
                val remaining = (totalM - travelled).toInt()
                val remainingMin = (remaining / (speedKmh / 3.6) / 60).toInt() + 1
                val eta = java.time.LocalTime.now().plusMinutes(remainingMin.toLong())
                return HudState(
                    nav = true,
                    speedKmh = speedKmh + ((travelled / 50).toInt() % 3) * 5, // có lúc vượt 50 km/h
                    limitKmh = 50,
                    turn = leg.turn,
                    distanceM = dst,
                    roundaboutExit = leg.exit,
                    street = leg.street,
                    eta = String.format("%02d:%02d", eta.hour, eta.minute),
                    remainingMin = remainingMin,
                    remainingM = remaining,
                    // Camera tốc độ (mã 2) đặt ở cuối chặng.
                    alerts = if (leg.camera) listOf(Alert(2, dst, 50)) else emptyList(),
                )
            }
            start += leg.lengthM
        }
        return HudState(nav = false)
    }
}
