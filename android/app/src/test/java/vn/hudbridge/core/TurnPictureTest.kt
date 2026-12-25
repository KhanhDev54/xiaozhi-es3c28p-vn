package vn.hudbridge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class TurnPictureTest {
    private fun image(w: Int, h: Int, on: (Int, Int) -> Boolean) = IntArray(w * h) { if (on(it % w, it / w)) 255 else 0 }
    private fun TurnPicture.bit(x: Int, y: Int): Boolean {
        val i = y * TurnPicture.SIZE + x
        return Base64.getDecoder().decode(bits)[i / 8].toInt() shr (7 - i % 8) and 1 == 1
    }

    /** Chữ L ngược: cột bên phải, thanh ngang trên cùng; nằm lệch trong ảnh có lề rộng. */
    private val corner = image(200, 160) { x, y -> x in 60..119 && y in 40..99 && (x >= 105 || y < 55) }

    @Test fun cropsMarginAndKeepsShape() {
        val p = TurnPicture.from(corner, 200, 160)!!
        assertTrue(p.bit(2, 2)); assertTrue(p.bit(45, 45)); assertTrue(p.bit(45, 2))
        assertFalse(p.bit(10, 40)); assertFalse(p.bit(0, 0))
    }

    @Test fun fitsOneFrameAndStateRefersToIt() {
        val p = TurnPicture.from(corner, 200, 160)!!
        assertTrue(p.message().length <= HlpEncoder.MAX_FRAME)
        assertEquals(384, p.bits.length)
        assertTrue(HlpEncoder.state(HudState(nav = true, distanceM = 50, picture = p), 1).contains("\"pic\":${p.id},"))
        assertFalse(HlpEncoder.state(HudState(nav = false, picture = p), 1).contains("pic"))
        val other = TurnPicture.from(image(48, 48) { x, _ -> x in 20..28 }, 48, 48)!!
        assertNotEquals(p.id, other.id)
    }

    @Test fun rejectsBlankOrSolidIcon() {
        assertNull(TurnPicture.from(image(96, 96) { _, _ -> false }, 96, 96))
        assertNull(TurnPicture.from(image(96, 96) { _, _ -> true }, 96, 96))
    }
}
