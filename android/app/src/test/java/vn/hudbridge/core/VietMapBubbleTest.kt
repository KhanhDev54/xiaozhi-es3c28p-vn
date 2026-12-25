package vn.hudbridge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.zip.GZIPInputStream

/** Ảnh thử do tools/make_bubble_frames.py vẽ. */
class VietMapBubbleTest {
    private fun frame(name: String): Pixels {
        val d = GZIPInputStream(javaClass.getResourceAsStream("/bubble/$name.gz")!!).readBytes()
        fun u(i: Int) = d[i].toInt() and 255
        val w = u(0) * 256 + u(1)
        val h = u(2) * 256 + u(3)
        return Pixels(IntArray(w * h) { (u(4 + it * 3) shl 16) or (u(5 + it * 3) shl 8) or u(6 + it * 3) }, w, h)
    }

    private fun sign(distance: Int, value: Int) = Alert(VietMapWidgetParser.ALERT_SPEED_SIGN, distance, value)

    @Test fun readsLimitAndSignAheadOverAMap() {
        val r = VietMapBubbleReader().read(frame("normal"))!!
        assertEquals(60, r.limitKmh)
        assertEquals(listOf(sign(134, 50)), r.alerts)
    }

    @Test fun readsRedBubbleAndKilometres() {
        val r = VietMapBubbleReader().read(frame("over"))!!
        assertEquals(80, r.limitKmh)
        assertEquals(listOf(sign(96, 70), sign(1200, 40)), r.alerts)
    }

    @Test fun readsOtherSizesAndABubbleCutByTheScreenEdge() {
        val big = VietMapBubbleReader().read(frame("big-cut-off"))!!
        assertEquals(120, big.limitKmh)
        assertEquals(listOf(sign(203, 90)), big.alerts)
        val small = VietMapBubbleReader().read(frame("small"))!!
        assertEquals(50, small.limitKmh)
        assertEquals(listOf(sign(47, 30)), small.alerts)
    }

    @Test fun roadSignWithoutBubbleIsIgnored() {
        assertNull(VietMapBubbleReader().read(frame("map-only")))
    }

    @Test fun keepsPlaceWhenLimitDisappears() {
        val reader = VietMapBubbleReader()
        assertNotNull(reader.read(frame("normal")))
        val r = reader.read(frame("no-limit"))!!
        assertNull(r.limitKmh)
        assertEquals(listOf(sign(85, 50)), r.alerts)
        assertNull(reader.read(frame("map-only"))) // bong bóng đóng thì không đọc tiếp ở chỗ cũ
    }

    @Test fun newLimitNeedsTwoEqualReads() {
        val reader = VietMapBubbleReader()
        assertNull(reader.readSteady(frame("normal"))!!.limitKmh)
        assertEquals(60, reader.readSteady(frame("normal"))!!.limitKmh)
        assertEquals(60, reader.readSteady(frame("no-limit"))!!.limitKmh)
        assertNull(reader.readSteady(frame("no-limit"))!!.limitKmh)
    }

    @Test fun everyKnownIconMatchesItself() {
        val rows = BUBBLE_ICONS.lines().filter { it.isNotBlank() }.map { it.split(' ') }
        for ((kind, name, print) in rows) assertEquals(name, kind.toInt(), BubbleIcons.match(print))
        assertNull(BubbleIcons.match(rows[0][2].replace('W', 'B')))
    }

    @Test fun bubbleFillsInForGoogleMaps() {
        val mixer = SourceMixer()
        mixer.update("maps", NavInfo(source = "Google Maps", distanceM = 200), navigating = true, now = 1000)
        mixer.update(SourceMixer.VIETMAP_BUBBLE, NavInfo(source = "b", limitKmh = 60, alerts = listOf(Alert(2, 90))), false, 1000)
        val p = mixer.pick(2000)
        assertEquals(60, p.info?.limitKmh)
        assertEquals(listOf(Alert(2, 90)), p.info?.alerts)
        assertEquals(200, p.info?.distanceM)
    }
}
