package vn.hudbridge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.hudbridge.core.VietMapScreenParser.Node

class VietMapScreenTest {
    @Test fun limitFromViewId() {
        val nodes = listOf(
            Node("vn.vietmap.live:id/current_speed", "47", null),
            Node("vn.vietmap.live:id/speed_limit_sign", null, "Biển giới hạn 60"),
        )
        assertEquals(60, VietMapScreenParser.findLimit(nodes))
    }

    @Test fun limitFromText() {
        assertEquals(80, VietMapScreenParser.findLimit(listOf(Node(null, "Tốc độ tối đa 80 km/h", null))))
        // Chỉ có tốc độ hiện tại -> không đoán.
        assertNull(VietMapScreenParser.findLimit(listOf(Node(null, "47", null), Node(null, "km/h", null))))
        // Số lẻ không phải biển tốc độ.
        assertNull(VietMapScreenParser.findLimit(listOf(Node("x:id/speed_limit", "47", null))))
    }

    @Test fun alerts() {
        val nodes = listOf(
            Node(null, "Camera phạt nguội", null),
            Node(null, "350 m", null),
            Node(null, "Cấm vượt", null),
            Node(null, "Khu dân cư 1,2 km", null),
            Node(null, "Pin 80%", null),
        )
        val a = VietMapScreenParser.findAlerts(nodes)
        assertEquals(listOf(Alert(9, 0), Alert(2, 350), Alert(23, 1200)), a)
    }

    @Test fun endOfZoneBeatsStart() {
        val a = VietMapScreenParser.findAlerts(listOf(Node(null, "Hết khu dân cư", null), Node(null, "Hết cấm vượt", null)))
        assertTrue(a.any { it.kind == 24 } && a.any { it.kind == 10 })
        assertTrue(a.none { it.kind == 23 || it.kind == 9 })
    }

    @Test fun vietmapScreenFeedsGoogleMapsRoute() {
        val m = SourceMixer()
        m.update("gm", NavInfo(turn = Turn.LEFT, distanceM = 100, source = "Google Maps"), true, 1000)
        m.update(SourceMixer.VIETMAP_SCREEN, NavInfo(source = "VietMap Live", limitKmh = 60, alerts = listOf(Alert(2, 300))), false, 1200)
        val r = m.pick(1500)
        assertEquals(Turn.LEFT, r.info!!.turn)
        assertEquals(60, r.info!!.limitKmh)
        assertEquals(listOf(Alert(2, 300)), r.info!!.alerts)
    }

    @Test fun wazeLimitPreferredOverVietmapScreen() {
        val m = SourceMixer()
        m.update(SourceMixer.VIETMAP_SCREEN, NavInfo(limitKmh = 60), false, 1000)
        m.update(SourceMixer.WAZE_MOD, NavInfo(limitKmh = 50), false, 1000)
        assertEquals(50, m.pick(1500).info!!.limitKmh)
        // Waze Mod không có giới hạn -> dùng của VietMap.
        m.update(SourceMixer.WAZE_MOD, NavInfo(speedKmh = 40), false, 1600)
        assertEquals(60, m.pick(1700).info!!.limitKmh)
    }
}
