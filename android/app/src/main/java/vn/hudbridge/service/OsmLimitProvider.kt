package vn.hudbridge.service

import android.location.Location
import android.os.SystemClock
import vn.hudbridge.core.Alert
import vn.hudbridge.core.OsmRoads
import vn.hudbridge.core.OverpassParser
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Tải giới hạn tốc độ và camera quanh xe từ OpenStreetMap (Overpass API).
 *
 * Chỉ chạy khi người dùng bật trong app, vì vị trí gần đúng của xe được gửi tới
 * máy chủ Overpass công cộng. Mỗi lần tải một vùng bán kính 2 km, tải lại khi xe
 * đi xa tâm vùng hơn 1,2 km; giữa hai lần tải ít nhất 60 giây.
 */
class OsmLimitProvider {
    companion object {
        private const val ENDPOINT = "https://overpass-api.de/api/interpreter"
        private const val RADIUS_M = 2000
        private const val REFETCH_M = 1200f
        private const val MIN_INTERVAL_MS = 60_000L
        private const val ERROR_BACKOFF_MS = 120_000L
    }

    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var roads: OsmRoads? = null
    @Volatile private var center: Location? = null
    @Volatile private var lastFetch = 0L
    @Volatile private var busy = false

    fun onLocation(loc: Location) {
        val now = SystemClock.elapsedRealtime()
        if (busy || now - lastFetch < MIN_INTERVAL_MS) return
        val c = center
        if (c != null && roads != null && c.distanceTo(loc) < REFETCH_M) return
        busy = true
        lastFetch = now
        val lat = loc.latitude
        val lon = loc.longitude
        io.execute {
            try {
                val r = fetch(lat, lon)
                roads = r
                center = Location(loc)
                NavBus.log("OSM: ${r.ways.size} đoạn đường có giới hạn, ${r.cameras.size} camera quanh xe")
            } catch (e: Exception) {
                lastFetch = SystemClock.elapsedRealtime() - MIN_INTERVAL_MS + ERROR_BACKOFF_MS
                NavBus.log("OSM: tải lỗi (${e.message})")
            } finally {
                busy = false
            }
        }
    }

    fun limit(loc: Location): Int? =
        roads?.limitAt(loc.latitude, loc.longitude, if (loc.hasBearing() && loc.speed > 2) loc.bearing else null)

    fun cameras(loc: Location): List<Alert> =
        roads?.camerasAhead(loc.latitude, loc.longitude, if (loc.hasBearing() && loc.speed > 2) loc.bearing else null)
            ?: emptyList()

    fun shutdown() = io.shutdownNow()

    private fun fetch(lat: Double, lon: Double): OsmRoads {
        val body = "data=" + URLEncoder.encode(OsmRoads.overpassQuery(lat, lon, RADIUS_M), "UTF-8")
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("User-Agent", "HudBridge/0.2 (open-source car HUD)")
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.outputStream.use { it.write(body.toByteArray()) }
            if (conn.responseCode != 200) throw RuntimeException("HTTP ${conn.responseCode}")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            return OverpassParser.parse(text)
        } finally {
            conn.disconnect()
        }
    }
}
