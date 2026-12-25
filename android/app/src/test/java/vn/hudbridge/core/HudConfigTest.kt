package vn.hudbridge.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudConfigTest {
    private val sent = ArrayList<JSONObject>()
    private var refreshes = 0
    private var now = 0L
    private val config = HudConfig({ lines -> lines.forEach { sent += JSONObject(it) } }, { refreshes++ }, { now })

    /** Đúng dạng firmware phát ra trong hlp_device_config_publish(). */
    private fun publish(rev: Int, layout: String = "waze") = listOf(
        """{"v":1,"t":"cfg_begin","rev":$rev,"count":3,"title":"Cấu hình HUD"}""",
        """{"v":1,"t":"cfg_item","rev":$rev,"id":"brightness","kind":"slider","label":"Độ sáng","value":80,"min":10,"max":100,"step":5}""",
        """{"v":1,"t":"cfg_item","rev":$rev,"id":"layout","kind":"selection","label":"Bố cục","value":"$layout","options":[{"value":"waze","label":"Vòng tròn"},{"value":"moto","label":"Xe máy"}]}""",
        """{"v":1,"t":"cfg_item","rev":$rev,"id":"mirror","kind":"toggle","label":"Lật gương","value":false}""",
        """{"v":1,"t":"cfg_end","rev":$rev}""",
    ).forEach { assertTrue(config.onLine(it)) }

    private fun value(id: String) = config.settings.first { it.id == id }.value

    @Test fun readsPublishedSettings() {
        publish(4)
        assertEquals(listOf("brightness", "layout", "mirror"), config.settings.map { it.id })
        assertEquals(80, value("brightness"))
        assertEquals(5, config.settings[0].step)
        assertEquals("waze", value("layout"))
        assertEquals(false, value("mirror"))
        assertFalse(config.onLine("""{"v":1,"t":"pong"}"""))
    }

    @Test fun changeSendsWholeTransaction() {
        publish(4)
        assertTrue(config.change("layout", "moto"))
        assertEquals(listOf("cfg_set_begin", "cfg_set", "cfg_set", "cfg_set", "cfg_set_commit"), sent.map { it.getString("t") })
        assertEquals(4, sent[0].getInt("rev"))
        assertEquals(3, sent[0].getInt("count"))
        assertEquals("moto", sent[2].getString("value"))
        assertEquals("waze", value("layout")) // chưa xác nhận thì chưa đổi
        assertFalse(config.change("mirror", true)) // đang chờ lượt trước
        config.onLine("""{"v":1,"t":"cfg_ack","tx":${sent[0].getInt("tx")},"ok":true,"rev":5}""")
        assertEquals("moto", value("layout"))
        sent.clear()
        config.change("mirror", true)
        assertEquals(5, sent[0].getInt("rev"))
    }

    @Test fun staleRevisionRefreshesAndRetriesOnce() {
        publish(4)
        config.change("mirror", true)
        val first = sent[0].getInt("tx")
        config.onLine("""{"v":1,"t":"cfg_ack","tx":$first,"ok":false,"error":"schema revision/count mismatch"}""")
        assertEquals(1, refreshes)
        sent.clear()
        publish(9, layout = "moto") // vừa bị chỉnh trên màn HUD
        assertEquals(9, sent[0].getInt("rev"))
        assertEquals("moto", sent[2].getString("value")) // không ghi đè thay đổi trên HUD
        assertEquals(true, sent[3].get("value"))
        config.onLine("""{"v":1,"t":"cfg_ack","tx":${sent[0].getInt("tx")},"ok":false,"error":"NVS write failed"}""")
        assertFalse(config.saving)
        assertTrue(config.error!!.contains("NVS"))
    }

    @Test fun lostAckDoesNotBlockForever() {
        publish(4)
        assertTrue(config.change("mirror", true))
        now += 7_000
        assertFalse(config.saving)
        assertTrue(config.change("mirror", true))
    }

    @Test fun rejectsUnknownOption() {
        publish(4)
        assertFalse(config.change("layout", "speed"))
        assertFalse(config.change("khong_co", 1))
        assertTrue(sent.isEmpty())
    }

    @Test fun turnText() {
        val s = HudState(nav = true, turn = Turn.ROUNDABOUT, roundaboutExit = 2, distanceM = 1250, street = "Lê Lợi")
        assertEquals("Vòng xuyến, lối ra 2 · 1,2 km · Lê Lợi", TurnText.describe(s))
        assertEquals(null, TurnText.describe(HudState(speedKmh = 30)))
    }
}
