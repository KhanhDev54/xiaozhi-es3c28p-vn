package vn.hudbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.hudbridge.core.*

class VehicleTest {
    private val s = HudState(nav = true, speedKmh = 45, limitKmh = 60, alerts = listOf(Alert(2, 300), Alert(12, 500), Alert(14, 700)))

    @Test fun carKeepsAll() = assertEquals(s, Vehicle.CAR.apply(s))

    @Test fun motorbikeDropsToll() {
        val r = Vehicle.MOTORBIKE.apply(s, 50)
        assertEquals(listOf(2, 14), r.alerts.map { it.kind })
        assertEquals(50, r.limitKmh)
        assertEquals(60, Vehicle.MOTORBIKE.apply(s, 80).limitKmh)
    }

    @Test fun bicycleHasNoRoadLimit() {
        assertNull(Vehicle.BICYCLE.apply(s).limitKmh)
        assertEquals(25, Vehicle.BICYCLE.apply(s, 25).limitKmh)
        assertEquals(listOf(14), Vehicle.BICYCLE.apply(s).alerts.map { it.kind })
    }

    @Test fun unknownKeyIsCar() = assertEquals(Vehicle.CAR, Vehicle.of("x"))

    @Test fun distanceIntegratesPerTick() {
        val d = DistanceTracker()
        assertEquals(1000, d.next(1000, 0, 0, 20f))
        assertEquals(980, d.next(1000, 0, 1000, 20f))
        assertEquals(980, d.next(1000, 0, 2000, 0f)) // xe dừng: không nhảy số
        assertEquals(980, d.next(1000, 0, 3000, null))
        assertEquals(500, d.next(500, 4000, 4000, 20f))
        assertNull(d.next(null, 5000, 5000, 20f))
    }

    @Test fun navSurvivesTrafficJamButWazeModDoesNot() {
        val nav = NavInfo(turn = Turn.LEFT, distanceM = 900)
        val m = SourceMixer()
        m.update("gm", nav, true, 0)
        assertTrue(m.pick(5 * 60_000).navigating)
        m.end("gm")
        m.update(SourceMixer.WAZE_MOD, nav, true, 0)
        assertEquals(false, m.pick(5 * 60_000).navigating)
    }

    @Test fun textEdgeCases() {
        assertEquals(200, NavTextParser.parse("200\u00A0m", "Rẽ phải vào Lê Lợi", null).distanceM)
        assertEquals(1200, NavTextParser.parseDistanceM("1.200 m"))
        assertEquals(1200, NavTextParser.parseDistanceM("1,2 km"))
        assertEquals(Turn.LEFT, NavTextParser.parseTurn("Rẽ trái vào Phà Đen"))
        assertEquals(Turn.ROUNDABOUT, NavTextParser.parseTurn("Tiếp tục đi vào vòng xuyến"))
    }
}
