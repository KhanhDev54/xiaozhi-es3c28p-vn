package vn.hudbridge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceMixerTest {
    private val gmaps = NavInfo(turn = Turn.LEFT, distanceM = 200, street = "Lê Lợi", source = "Google Maps")
    private val vietmap = NavInfo(turn = Turn.RIGHT, distanceM = 90, street = "Hàm Nghi", source = "VietMap Live")
    private val wazeFree = NavInfo(source = "Waze", limitKmh = 60, speedKmh = 55, alerts = listOf(Alert(2, 300)))

    @Test fun nothing() {
        val r = SourceMixer().pick(1000)
        assertNull(r.info); assertFalse(r.navigating)
    }

    @Test fun mostRecentNotificationWins() {
        val m = SourceMixer()
        m.update("gm", gmaps, true, 1000)
        m.update("vm", vietmap, true, 2000)
        assertEquals("VietMap Live", m.pick(2500).info!!.source)
        m.update("gm", gmaps, true, 3000)
        assertEquals("Google Maps", m.pick(3500).info!!.source)
    }

    @Test fun staleSourceDropped() {
        val m = SourceMixer(navStaleMs = 5000)
        m.update("gm", gmaps, true, 1000)
        assertTrue(m.pick(5000).navigating)
        assertNull(m.pick(7000).info)
    }

    @Test fun wazeModAddsLimitAndCamerasToGoogleMaps() {
        val m = SourceMixer()
        m.update("gm", gmaps, true, 1000)
        m.update(SourceMixer.WAZE_MOD, wazeFree, false, 1500)
        val r = m.pick(2000)
        assertTrue(r.navigating)
        assertEquals(Turn.LEFT, r.info!!.turn)
        assertEquals(60, r.info!!.limitKmh)
        assertEquals(listOf(Alert(2, 300)), r.info!!.alerts)
    }

    @Test fun wazeModFreeDriveStillSendsLimit() {
        val m = SourceMixer()
        m.update(SourceMixer.WAZE_MOD, wazeFree, false, 1000)
        val r = m.pick(1500)
        assertFalse(r.navigating)
        assertEquals(60, r.info!!.limitKmh)
    }

    @Test fun wazeModNavigatingHasPriority() {
        val m = SourceMixer()
        m.update(SourceMixer.WAZE_MOD, wazeFree.copy(turn = Turn.U_TURN, distanceM = 50), true, 1000)
        m.update("gm", gmaps, true, 1200)
        assertEquals(Turn.U_TURN, m.pick(1500).info!!.turn)
    }

    @Test fun endRemovesSource() {
        val m = SourceMixer()
        m.update("gm", gmaps, true, 1000)
        m.end("gm")
        assertNull(m.pick(1100).info)
    }
}

class WazeModMapperTest {
    private class Fake(val m: Map<String, Any>, val list: List<Fake> = emptyList(), val lanes: List<Fake> = emptyList()) : WazeModMapper.Snapshot {
        override fun bool(key: String) = m[key] as? Boolean ?: false
        override fun int(key: String) = m[key] as? Int
        override fun string(key: String) = m[key] as? String
        override fun long(key: String) = m[key] as? Long
        override fun list(key: String): List<WazeModMapper.Snapshot> = if (key == "lanes") lanes else list
    }

    @Test fun navigating() {
        val s = Fake(
            mapOf("navigating" to true, "turn" to 3, "turn_distance_m" to 150, "next_street" to "Nguyễn Huệ",
                "eta_clock" to "21:40", "eta_minutes" to 12, "speed" to 48, "speed_limit" to 50),
            listOf(Fake(mapOf("type" to 2, "distance_m" to 120)), Fake(mapOf("type" to 8, "distance_m" to 400, "value" to 60)),
                Fake(mapOf("type" to 5)), Fake(mapOf("distance_m" to 9))),
        )
        val i = WazeModMapper.toNavInfo(s)
        assertEquals(Turn.RIGHT, i.turn)
        assertEquals(150, i.distanceM)
        assertEquals("Nguyễn Huệ", i.street)
        assertEquals("21:40", i.eta)
        assertEquals(12, i.remainingMin)
        assertEquals(50, i.limitKmh)
        assertEquals(48, i.speedKmh)
        assertEquals(listOf(Alert(2, 120), Alert(8, 400, 60), Alert(5, -1)), i.alerts)
    }

    @Test fun lanesThenTurnStreetsAndJam() {
        val i = WazeModMapper.toNavInfo(Fake(
            mapOf("navigating" to true, "turn" to 20, "then_turn" to 2, "current_street" to "Lê Lợi",
                "next_street" to "Hàm Nghi", "remaining_m" to 5400),
            listOf(Fake(mapOf("type" to 5, "distance_m" to 700, "jam_severity" to 3, "jam_delay_min" to 6))),
            listOf(Fake(mapOf("directions" to 5, "recommended" to 4)), Fake(mapOf("directions" to 0))),
        ))
        assertEquals(Turn.U_TURN, i.turn)
        assertEquals(Turn.LEFT, i.thenTurn)
        assertEquals("Lê Lợi", i.currentStreet); assertEquals("Hàm Nghi", i.street)
        assertEquals(5400, i.remainingM)
        assertEquals(listOf(Lane(5, 4)), i.lanes)
        assertEquals(listOf(Alert(5, 700, severity = 3, delayMin = 6)), i.alerts)
    }

    @Test fun unknownTurnBecomesNone() {
        val i = WazeModMapper.toNavInfo(Fake(mapOf("navigating" to true, "turn" to 99)))
        assertEquals(Turn.NONE, i.turn)
    }

    @Test fun freeDrive() {
        val s = Fake(mapOf("navigating" to false, "current_street" to "QL1A", "speed_limit" to 80))
        assertFalse(WazeModMapper.isNavigating(s))
        val i = WazeModMapper.toNavInfo(s)
        assertEquals("QL1A", i.street); assertEquals(80, i.limitKmh)
    }
}

class AlertsEncodingTest {
    @Test fun alrs() {
        val line = HlpEncoder.state(HudState(nav = false, speedKmh = 40, limitKmh = 50,
            alerts = listOf(Alert(2, 300, 50), Alert(1, 800))), 7)
        assertEquals("{\"v\":1,\"t\":\"s\",\"nav\":0,\"spd\":40,\"lim\":50,\"over\":0," +
            "\"alrs\":[{\"k\":2,\"d\":300,\"v\":50},{\"k\":1,\"d\":800}],\"ts\":7}\n", line)
    }
}
