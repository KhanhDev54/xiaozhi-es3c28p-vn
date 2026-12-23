package vn.hudbridge.core

/** Câu chỉ đường ngắn để hiện trong app. */
object TurnText {
    fun describe(s: HudState): String? {
        if (!s.nav) return null
        val distance = s.distanceM?.takeIf { it >= 0 }?.let(::distance)
        return listOfNotNull(name(s), distance, s.street).joinToString(" · ").ifEmpty { null }
    }

    fun distance(m: Int): String = if (m >= 1000) "${m / 1000},${m % 1000 / 100} km" else "$m m"

    private fun name(s: HudState): String? = when (s.turn) {
        Turn.NONE -> null
        Turn.CONTINUE -> "Đi thẳng"
        Turn.LEFT -> "Rẽ trái"
        Turn.RIGHT -> "Rẽ phải"
        Turn.SLIGHT_LEFT -> "Chếch trái"
        Turn.SLIGHT_RIGHT -> "Chếch phải"
        Turn.SHARP_LEFT -> "Ngoặt trái"
        Turn.SHARP_RIGHT -> "Ngoặt phải"
        Turn.U_TURN, Turn.U_TURN_RIGHT -> "Quay đầu"
        Turn.ROUNDABOUT, Turn.ROUNDABOUT_LEFT, Turn.ROUNDABOUT_RIGHT, Turn.ROUNDABOUT_STRAIGHT ->
            "Vòng xuyến" + (s.roundaboutExit?.let { ", lối ra $it" } ?: "")
        Turn.KEEP_LEFT -> "Giữ làn trái"
        Turn.KEEP_RIGHT -> "Giữ làn phải"
        Turn.EXIT_LEFT -> "Lối ra bên trái"
        Turn.EXIT_RIGHT -> "Lối ra bên phải"
        Turn.ARRIVE -> "Đến nơi"
        Turn.FERRY -> "Lên phà"
    }
}
