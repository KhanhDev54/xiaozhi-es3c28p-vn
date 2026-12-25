package vn.hudbridge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OsmTest {
    // Đoạn đường thẳng hướng bắc qua (10.7700, 106.7000) dài ~1 km, giới hạn 50, hai chiều.
    private val northRoad = OsmRoads.Way(listOf(OsmRoads.Point(10.7700, 106.7000), OsmRoads.Point(10.7790, 106.7000)), 50)
    // Đường một chiều hướng đông, giới hạn 80, cắt ngang ở 10.7750.
    private val eastOneway = OsmRoads.Way(listOf(OsmRoads.Point(10.7750, 106.6950), OsmRoads.Point(10.7750, 106.7050)), 80, oneway = 1)
    private val cam = OsmRoads.Camera(OsmRoads.Point(10.7760, 106.7000), 50)
    private val roads = OsmRoads(listOf(northRoad, eastOneway), listOf(cam))

    @Test fun maxspeedParsing() {
        assertEquals(50, OsmRoads.parseMaxspeed("50"))
        assertEquals(80, OsmRoads.parseMaxspeed("50 mph"))
        assertEquals(60, OsmRoads.parseMaxspeed("60 km/h"))
        assertNull(OsmRoads.parseMaxspeed("VN:urban"))
        assertNull(OsmRoads.parseMaxspeed("none"))
        assertNull(OsmRoads.parseMaxspeed(null))
    }

    @Test fun limitByPositionAndHeading() {
        // Đi về hướng bắc trên đường 50, cách 5 m.
        assertEquals(50, roads.limitAt(10.7720, 106.70005, 0f))
        // Đi về nam trên đường hai chiều vẫn là 50.
        assertEquals(50, roads.limitAt(10.7720, 106.70005, 180f))
        // Ở ngã tư, đi về đông -> đường một chiều 80.
        assertEquals(80, roads.limitAt(10.77502, 106.6990, 90f))
        // Đi ngược chiều đường một chiều -> không nhận.
        assertNull(roads.limitAt(10.77502, 106.6990, 270f))
        // Xa đường quá 25 m -> không biết.
        assertNull(roads.limitAt(10.7720, 106.7010, 0f))
    }

    @Test fun camerasAheadOnly() {
        val ahead = roads.camerasAhead(10.7720, 106.7000, 0f)
        assertEquals(1, ahead.size)
        assertEquals(2, ahead[0].kind)
        assertEquals(50, ahead[0].value)
        assertTrue(ahead[0].distanceM in 430..460)
        // Đã đi qua camera, đang đi tiếp lên bắc -> không còn.
        assertTrue(roads.camerasAhead(10.7780, 106.7000, 0f).isEmpty())
    }

    @Test fun overpassJson() {
        val json = """{"elements":[
          {"type":"way","id":1,"tags":{"highway":"primary","maxspeed":"60","oneway":"yes"},
           "geometry":[{"lat":10.1,"lon":106.1},{"lat":10.2,"lon":106.1}]},
          {"type":"way","id":2,"tags":{"highway":"residential","maxspeed":"VN:urban"},
           "geometry":[{"lat":10.1,"lon":106.1},{"lat":10.2,"lon":106.1}]},
          {"type":"node","id":3,"lat":10.15,"lon":106.1,"tags":{"highway":"speed_camera","maxspeed":"60"}}
        ]}"""
        val r = OverpassParser.parse(json)
        assertEquals(1, r.ways.size)
        assertEquals(60, r.ways[0].maxspeed)
        assertEquals(1, r.ways[0].oneway)
        assertEquals(1, r.cameras.size)
        assertEquals(60, r.cameras[0].maxspeed)
    }

    @Test fun overspeedTolerance() {
        val s = HudState(nav = false, speedKmh = 52, limitKmh = 50)
        assertTrue(HlpEncoder.state(s, 1).contains("\"over\":1"))
        assertTrue(HlpEncoder.state(s.copy(overToleranceKmh = 3), 1).contains("\"over\":0"))
    }
}
