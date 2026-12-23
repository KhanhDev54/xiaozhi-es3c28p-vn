package vn.hudbridge.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Giới hạn tốc độ và camera tốc độ lấy từ OpenStreetMap, dùng khi app bản đồ
 * không cung cấp (Google Maps, VietMap, OsmAnd… qua thông báo).
 *
 * Ý tưởng học từ các HUD dùng cơ sở dữ liệu camera ngoại tuyến (vd
 * WARMW00D/HUD-VAG…: tra camera theo vị trí + hướng đi). Dữ liệu OSM ở Việt
 * Nam có thể thiếu thẻ `maxspeed` trên nhiều đường; khi không có thì HUD không
 * hiện giới hạn (không đoán).
 */
class OsmRoads(val ways: List<Way>, val cameras: List<Camera>) {

    data class Point(val lat: Double, val lon: Double)
    /** [oneway] = 1 cùng chiều vẽ, -1 ngược chiều vẽ, 0 hai chiều. */
    data class Way(val points: List<Point>, val maxspeed: Int, val oneway: Int = 0)
    data class Camera(val at: Point, val maxspeed: Int?)

    /** Giới hạn tốc độ của đoạn đường gần nhất khớp hướng đi, hoặc null. */
    fun limitAt(lat: Double, lon: Double, bearingDeg: Float?, maxDistM: Double = 25.0): Int? {
        var best: Int? = null
        var bestD = maxDistM
        for (w in ways) {
            for (i in 0 until w.points.size - 1) {
                val a = w.points[i]
                val b = w.points[i + 1]
                val d = distToSegmentM(lat, lon, a, b)
                if (d >= bestD) continue
                if (bearingDeg != null && !headingMatches(bearingDeg, bearing(a, b), w.oneway)) continue
                bestD = d
                best = w.maxspeed
            }
        }
        return best
    }

    /** Camera phía trước trong [rangeM], gần nhất trước, dạng cảnh báo HLP (mã 2 = camera tốc độ). */
    fun camerasAhead(lat: Double, lon: Double, bearingDeg: Float?, rangeM: Double = 1000.0): List<Alert> {
        val here = Point(lat, lon)
        return cameras.mapNotNull { c ->
            val d = distanceM(here, c.at)
            if (d > rangeM) return@mapNotNull null
            if (bearingDeg != null && d > 30 && angleDiff(bearingDeg.toDouble(), bearing(here, c.at)) > 35) {
                return@mapNotNull null
            }
            Alert(ALERT_SPEED_CAMERA, d.toInt(), c.maxspeed)
        }.sortedBy { it.distanceM }.take(2)
    }

    companion object {
        const val ALERT_SPEED_CAMERA = 2
        private const val R = 6_371_000.0

        /** "50" -> 50, "50 mph" -> 80, "VN:urban" / "none" / "signals" -> null. */
        fun parseMaxspeed(raw: String?): Int? {
            val s = raw?.trim()?.lowercase() ?: return null
            val m = Regex("""^(\d{1,3})\s*(mph|km/h|kmh)?$""").find(s) ?: return null
            val n = m.groupValues[1].toInt()
            if (n <= 0 || n > 150) return null
            return if (m.groupValues[2] == "mph") Math.round(n * 1.609344).toInt() else n
        }

        fun parseOneway(raw: String?): Int = when (raw?.trim()?.lowercase()) {
            "yes", "true", "1" -> 1
            "-1", "reverse" -> -1
            else -> 0
        }

        fun distanceM(a: Point, b: Point): Double {
            val x = Math.toRadians(b.lon - a.lon) * cos(Math.toRadians((a.lat + b.lat) / 2))
            val y = Math.toRadians(b.lat - a.lat)
            return sqrt(x * x + y * y) * R
        }

        fun bearing(a: Point, b: Point): Double {
            val x = Math.toRadians(b.lon - a.lon) * cos(Math.toRadians((a.lat + b.lat) / 2))
            val y = Math.toRadians(b.lat - a.lat)
            return (Math.toDegrees(atan2(x, y)) + 360) % 360
        }

        fun angleDiff(a: Double, b: Double): Double {
            val d = abs(a - b) % 360
            return if (d > 180) 360 - d else d
        }

        private fun headingMatches(heading: Float, segBearing: Double, oneway: Int): Boolean {
            val fwd = angleDiff(heading.toDouble(), segBearing) <= 45
            val back = angleDiff(heading.toDouble(), (segBearing + 180) % 360) <= 45
            return when (oneway) {
                1 -> fwd
                -1 -> back
                else -> fwd || back
            }
        }

        private fun distToSegmentM(lat: Double, lon: Double, a: Point, b: Point): Double {
            // Chiếu phẳng quanh điểm hiện tại (đủ chính xác trong vài km).
            val k = cos(Math.toRadians(lat))
            fun xy(p: Point) = Pair(Math.toRadians(p.lon - lon) * k * R, Math.toRadians(p.lat - lat) * R)
            val (ax, ay) = xy(a)
            val (bx, by) = xy(b)
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else ((-ax) * dx + (-ay) * dy) / len2
            val tc = t.coerceIn(0.0, 1.0)
            return hypot(ax + tc * dx, ay + tc * dy)
        }

        /** Câu truy vấn Overpass: đường có maxspeed trong bán kính [radiusM] và camera tốc độ. */
        fun overpassQuery(lat: Double, lon: Double, radiusM: Int): String {
            val c = String.format(java.util.Locale.ROOT, "%.5f,%.5f", lat, lon)
            return "[out:json][timeout:25];(" +
                "way[highway][maxspeed](around:$radiusM,$c);" +
                "node[highway=speed_camera](around:${radiusM + 1000},$c);" +
                ");out tags geom;"
        }
    }
}
