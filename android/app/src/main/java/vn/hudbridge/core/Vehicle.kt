package vn.hudbridge.core

/**
 * Loại xe đang dùng HUD. Quyết định cảnh báo nào được hiện và cách dùng giới hạn tốc độ.
 *
 * Giới hạn từ VietMap / Waze / OSM thường là giới hạn cho ô tô. App không tự suy ra giới hạn riêng
 * của xe máy; người dùng có thể đặt "tốc độ tối đa của mình" cho từng loại xe.
 */
enum class Vehicle(val key: String, val label: String, val demoSpeedKmh: Int, private val hidden: Set<Int>) {
    // Mã theo hud_alert_t của firmware.
    CAR("car", "Ô tô", 42, setOf(27, 36)), // cấm mô tô, làn mô tô
    MOTORBIKE(
        "motorbike", "Xe máy", 35,
        setOf(12, 19, 20, 26, 35, 42, 69), // thu phí, lối ra / trạm dừng cao tốc, cấm ô tô, làn ô tô, camera dây an toàn, cấm ô tô rẽ trái
    ),
    BICYCLE(
        "bicycle", "Xe đạp", 18,
        // Camera, chốt, kẹt xe, biển tốc độ, cấm vượt, thu phí, cao tốc, khu dân cư và biển riêng cho xe cơ giới.
        setOf(1, 2, 3, 6, 8, 9, 10, 12, 19, 20, 22, 23, 24, 25, 26, 27, 35, 36, 69) + (40..46),
    );

    /** Áp chế độ xe lên trạng thái sắp gửi. [maxKmh] = tốc độ tối đa người dùng tự đặt (0 = không đặt). */
    fun apply(s: HudState, maxKmh: Int = 0): HudState {
        val cap = maxKmh.takeIf { it > 0 }
        val road = if (this == BICYCLE) null else s.limitKmh
        return s.copy(
            limitKmh = listOfNotNull(road, cap).minOrNull(),
            alerts = s.alerts.filter { it.kind !in hidden },
        )
    }

    /** Bố cục HUD hợp với loại xe: xe hai bánh cần mũi tên và chữ số to. */
    val hudLayout get() = if (this == CAR) "waze" else "moto"

    companion object {
        fun of(key: String?): Vehicle = entries.firstOrNull { it.key == key } ?: CAR
    }
}
