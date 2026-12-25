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
        return (Base64.getDecoder().decode(data)[i / 2].toInt() shr (if (i % 2 == 0) 4 else 0) and 15) >= 8
    }

    /** Chữ L ngược: cột bên phải, thanh ngang trên cùng; nằm lệch trong ảnh có lề rộng. */
    private val corner = image(200, 160) { x, y -> x in 60..119 && y in 40..99 && (x >= 105 || y < 55) }

    @Test fun cropsMarginAndKeepsShape() {
        val p = TurnPicture.from(corner, 200, 160)!!
        assertTrue(p.bit(2, 2)); assertTrue(p.bit(57, 57)); assertTrue(p.bit(57, 2))
        assertFalse(p.bit(10, 40)); assertFalse(p.bit(0, 0))
    }

    @Test fun fitsOneFrameAndStateRefersToIt() {
        val p = TurnPicture.from(corner, 200, 160)!!
        val parts = p.messages()
        assertEquals(TurnPicture.PARTS, parts.size)
        assertTrue(parts.all { it.length <= HlpEncoder.MAX_FRAME })
        assertEquals(p.data, parts.joinToString("") { it.substringAfter("\"b\":\"").substringBefore('"') })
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
