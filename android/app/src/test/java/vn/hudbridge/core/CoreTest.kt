package vn.hudbridge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavTextParserTest {

    @Test fun distances() {
        assertEquals(200, NavTextParser.parseDistanceM("200 m"))
        assertEquals(1200, NavTextParser.parseDistanceM("1,2 km"))
        assertEquals(1500, NavTextParser.parseDistanceM("1.5 km"))
        assertEquals(152, NavTextParser.parseDistanceM("500 ft"))
        assertNull(NavTextParser.parseDistanceM("15 min"))
        assertNull(NavTextParser.parseDistanceM("Rẽ trái"))
    }

    @Test fun vietnameseTurns() {
        assertEquals(Turn.LEFT, NavTextParser.parseTurn("Rẽ trái vào Lê Lợi"))
        assertEquals(Turn.RIGHT, NavTextParser.parseTurn("Rẽ phải vào Nguyễn Huệ"))
        assertEquals(Turn.SLIGHT_LEFT, NavTextParser.parseTurn("Chếch sang trái vào QL1A"))
        assertEquals(Turn.SLIGHT_RIGHT, NavTextParser.parseTurn("Rẽ nhẹ sang phải"))
        assertEquals(Turn.SHARP_RIGHT, NavTextParser.parseTurn("Rẽ gắt sang phải"))
        assertEquals(Turn.U_TURN, NavTextParser.parseTurn("Quay đầu"))
        assertEquals(Turn.KEEP_LEFT, NavTextParser.parseTurn("Giữ bên trái để đi tiếp trên Xa lộ Hà Nội"))
        assertEquals(Turn.EXIT_RIGHT, NavTextParser.parseTurn("Đi theo lối ra bên phải về phía Thủ Đức"))
        assertEquals(Turn.ROUNDABOUT, NavTextParser.parseTurn("Tại vòng xuyến, đi theo lối ra thứ 2 vào Điện Biên Phủ"))
        assertEquals(Turn.ARRIVE, NavTextParser.parseTurn("Điểm đến ở bên phải"))
        assertEquals(Turn.CONTINUE, NavTextParser.parseTurn("Đi thẳng vào Hai Bà Trưng"))
        assertEquals(Turn.FERRY, NavTextParser.parseTurn("Đi phà Cát Lái"))
        assertEquals(Turn.NONE, NavTextParser.parseTurn(""))
    }

    @Test fun englishTurns() {
        assertEquals(Turn.LEFT, NavTextParser.parseTurn("Turn left onto Main St"))
        assertEquals(Turn.SLIGHT_RIGHT, NavTextParser.parseTurn("Slight right toward Exit 5"))
        assertEquals(Turn.U_TURN, NavTextParser.parseTurn("Make a U-turn"))
        assertEquals(Turn.KEEP_RIGHT, NavTextParser.parseTurn("Keep right at the fork"))
        assertEquals(Turn.ROUNDABOUT, NavTextParser.parseTurn("At the roundabout, take the 3rd exit"))
        assertEquals(Turn.CONTINUE, NavTextParser.parseTurn("Continue onto QL1A"))
    }

    @Test fun exits() {
        assertEquals(2, NavTextParser.parseExitNumber("Tại vòng xuyến, đi theo lối ra thứ 2"))
        assertEquals(1, NavTextParser.parseExitNumber("Tại vòng xuyến, đi theo lối ra thứ nhất"))
        assertEquals(3, NavTextParser.parseExitNumber("At the roundabout, take the 3rd exit"))
        assertEquals(2, NavTextParser.parseExitNumber("At the roundabout, take the second exit"))
    }

    @Test fun streets() {
        assertEquals("Nguyễn Huệ", NavTextParser.parseStreet("Rẽ phải vào Nguyễn Huệ"))
        assertEquals("Main St", NavTextParser.parseStreet("Turn left onto Main St"))
        assertEquals("Lê Lợi", NavTextParser.parseStreet("Đi lên Lê Lợi về phía Pasteur"))
        assertEquals("Rẽ trái", NavTextParser.parseStreet("Rẽ trái"))
        assertNull(NavTextParser.parseStreet(""))
    }

    @Test fun trip() {
        val a = NavTextParser.parseTrip("15 phút · 7,8 km · 14:30")
        assertEquals("14:30", a.eta); assertEquals(15, a.minutes); assertEquals(7800, a.meters)
        val b = NavTextParser.parseTrip("1 giờ 5 phút · 52 km · Đến lúc 2:05 CH")
        assertEquals("14:05", b.eta); assertEquals(65, b.minutes); assertEquals(52000, b.meters)
        val c = NavTextParser.parseTrip("1 hr 20 min · 80 km · 9:15 AM ETA")
        assertEquals("09:15", c.eta); assertEquals(80, c.minutes); assertEquals(80000, c.meters)
    }

    @Test fun fullNotification() {
        val n = NavTextParser.parse("300 m", "Rẽ trái vào Võ Văn Kiệt", "12 phút · 4,1 km · 08:42")
        assertEquals(Turn.LEFT, n.turn)
        assertEquals(300, n.distanceM)
        assertEquals("Võ Văn Kiệt", n.street)
        assertEquals("08:42", n.eta)
        assertEquals(12, n.remainingMin)
        assertEquals(4100, n.remainingM)
        assertFalse(n.rerouting)

        val r = NavTextParser.parse("", "Đang tính lại tuyến đường...", "")
        assertTrue(r.rerouting)
        assertEquals(Turn.NONE, r.turn)
    }
}

class HlpEncoderTest {
    @Test fun stateLine() {
        val line = HlpEncoder.state(
            HudState(nav = true, speedKmh = 45, limitKmh = 40, turn = Turn.RIGHT, distanceM = 120,
                street = "Nguyễn \"Huệ\"", eta = "12:48", remainingMin = 7, remainingM = 3456),
            1000,
        )
        assertEquals(
            "{\"v\":1,\"t\":\"s\",\"nav\":1,\"spd\":45,\"lim\":40,\"over\":1,\"trn\":3,\"dst\":120," +
                "\"st\":\"Nguyễn \\\"Huệ\\\"\",\"eta\":\"12:48\",\"rmin\":7,\"rm\":3456,\"rkm\":3.5,\"ts\":1000}\n",
            line,
        )
    }

    @Test fun idleLine() {
        assertEquals("{\"v\":1,\"t\":\"s\",\"nav\":0,\"spd\":30,\"ts\":5}\n",
            HlpEncoder.state(HudState(nav = false, speedKmh = 30), 5))
    }

    private val rich = HudState(nav = true, speedKmh = 48, limitKmh = 50, turn = Turn.LEFT, distanceM = 90, street = "Hàm Nghi",
        currentStreet = "Lê Lợi", thenTurn = Turn.RIGHT, lanes = listOf(Lane(5, 4), Lane(1, 0)))

    @Test fun lanesAndStreets() {
        val line = HlpEncoder.state(rich, 1)
        for (part in listOf("\"st\":\"Lê Lợi\"", "\"st2\":\"Hàm Nghi\"", "\"trn2\":3", "\"lan\":[[5,4],[1,0]]"))
            assertTrue("$part trong $line", line.contains(part))
    }

    @Test fun overlongFrameKeepsNextStreet() {
        val line = HlpEncoder.state(rich.copy(
            street = "Ệ".repeat(40), currentStreet = "Ữ".repeat(40), lanes = List(12) { Lane(255, 128) },
            eta = "21:40", remainingMin = 120, remainingM = 123456,
            alerts = List(4) { Alert(5, 1000 + it, 60, 3, 12) }), 123456789)
        assertTrue(line.toByteArray().size <= 512)
        assertTrue(line.contains("\"st\":\"Ệ"))
        assertFalse(line.contains("Ữ"))
    }

    @Test fun amberNearLimit() {
        assertFalse(rich.copy(speedKmh = 44).near)
        assertTrue(rich.copy(speedKmh = 45).near)
        assertTrue(rich.copy(speedKmh = 52, overToleranceKmh = 3).near)
        assertFalse(rich.copy(speedKmh = 54, overToleranceKmh = 3).near)
        assertTrue(rich.copy(speedKmh = 54, overToleranceKmh = 3).over)
    }

    @Test fun streetTruncatedTo40CodePoints() {
        val long = "Đ".repeat(60)
        val line = HlpEncoder.state(HudState(nav = true, street = long), 1)
        assertTrue(line.contains("\"st\":\"" + "Đ".repeat(40) + "\""))
    }
}

class IconClassifierTest {
    private fun draw(w: Int, h: Int, points: List<Pair<Int, Int>>): BooleanArray {
        val a = BooleanArray(w * h)
        for ((x, y) in points) for (dx in -2..2) for (dy in -2..2) {
            val xx = x + dx; val yy = y + dy
            if (xx in 0 until w && yy in 0 until h) a[yy * w + xx] = true
        }
        return a
    }

    @Test fun straightUp() {
        val pts = (4 until 60).map { 32 to it }
        assertEquals(Turn.CONTINUE, IconClassifier.classify(draw(64, 64, pts), 64, 64))
    }

    @Test fun leftTurn() {
        // thân đi lên giữa, đầu bẻ sang trái ở phía trên
        val pts = (24 until 62).map { 40 to it } + (6 until 40).map { it to 14 } + (8 until 22).map { 8 to it }
        assertEquals(Turn.LEFT, IconClassifier.classify(draw(64, 64, pts), 64, 64))
    }

    @Test fun rightTurn() {
        val pts = (24 until 62).map { 24 to it } + (24 until 58).map { it to 14 } + (8 until 22).map { 56 to it }
        assertEquals(Turn.RIGHT, IconClassifier.classify(draw(64, 64, pts), 64, 64))
    }

    @Test fun uTurn() {
        val pts = (16 until 62).map { 44 to it } + (16 until 62).map { 16 to it } + (16 until 44).map { it to 14 }
        assertEquals(Turn.U_TURN, IconClassifier.classify(draw(64, 64, pts), 64, 64))
    }

    @Test fun tripPartWithSeveralNumbers() {
        val t = NavTextParser.parseTrip("15 phút (7,8 km) · Đến lúc 2:30 p.m.")
        assertEquals(NavTextParser.Trip("14:30", 15, 7800), t)
        assertEquals(NavTextParser.Trip("14:30", null, null), NavTextParser.parseTrip("2:30 p.m."))
    }

    @Test fun linesSurviveSplitInsideVietnameseLetters() {
        val text = "{\"label\":\"Xe máy (mũi tên to)\"}"
        val bytes = ("\r\n$text\n\n$text\n").toByteArray()
        for (size in 1..bytes.size) {
            val a = LineAssembler()
            val lines = bytes.toList().chunked(size).flatMap { a.feed(it.toByteArray()) }
            assertEquals("mảnh $size byte", listOf(text, text), lines)
        }
    }

    @Test fun newTripKeepsDayTotal() {
        val day = java.time.LocalDate.of(2026, 12, 26)
        val log = TripLog()
        log.add(day, 10f, 600.0)
        log.startNew()
        log.add(day, 10f, 60.0)
        val m = log.message(day)
        assertTrue(m, m.contains("\"today\":[6.6,11]") && m.contains("\"cur\":[0.6,1]"))
    }
}
