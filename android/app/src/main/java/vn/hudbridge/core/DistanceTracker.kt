package vn.hudbridge.core

import kotlin.math.roundToInt

/**
 * Trừ dần khoảng cách tới chỗ rẽ giữa hai lần app bản đồ cập nhật. Cộng dồn quãng đường theo
 * từng nhịp, vì nhân tốc độ hiện tại với cả thời gian chờ sẽ sai khi xe đổi tốc độ hoặc dừng.
 */
class DistanceTracker {
    private var base: Int? = null
    private var baseAt = 0L
    private var lastTick = 0L
    private var travelled = 0.0

    /** [updatedAt] = lúc nguồn cập nhật; [speedMps] = null khi mất GPS (giữ nguyên số). */
    fun next(distanceM: Int?, updatedAt: Long, now: Long, speedMps: Float?): Int? {
        if (distanceM != base || updatedAt != baseAt) {
            base = distanceM
            baseAt = updatedAt
            travelled = 0.0
            lastTick = updatedAt
        }
        val dt = (now - lastTick).coerceIn(0, 2000) / 1000.0
        lastTick = now
        if (speedMps != null) travelled += speedMps * dt
        return distanceM?.let { (it - travelled).roundToInt().coerceAtLeast(0) }
    }
}
