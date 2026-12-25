package vn.hudbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vn.hudbridge.core.VietMapScreenParser
import vn.hudbridge.core.VietMapWidgetParser
import vn.hudbridge.core.VietMapWidgetParser.Field

class VietMapWidgetTest {
    private fun base() = linkedMapOf(
        "speed_limit_widget_text_view" to Field("60"),
        "current_speed_textview" to Field("57"),
        "unit_textView" to Field("km/h"),
    )

    @Test fun limitAndSpeed() {
        val i = VietMapWidgetParser.parse(base())!!
        assertEquals(60, i.limitKmh)
        assertEquals(57, i.speedKmh)
        assertEquals(0, i.alerts.size)
    }

    @Test fun notVietMapWidget() {
        assertNull(VietMapWidgetParser.parse(mapOf("title" to Field("Hello"))))
    }

    @Test fun placeholders() {
        val i = VietMapWidgetParser.parse(linkedMapOf(
            "speed_limit_widget_text_view" to Field("--"),
            "current_speed_textview" to Field("--"),
        ))!!
        assertNull(i.limitKmh)
        assertNull(i.speedKmh)
    }

    @Test fun speedSignAheadAndIconAlert() {
        val f = base().apply {
            put("al_upcoming_alert_left", Field())
            put("warning_speed_limit", Field())
            put("warning_speed_limit_widget_text_view", Field("80"))
            put("warning_speed_distance_text_view", Field("350m"))
            put("al_upcoming_alert_right", Field())
            put("second_warning_speed_limit", Field(shown = false))
            put("second_speed_limit_widget_text_view", Field("50"))
            put("second_warning_alert_image", Field(iconKey = "ic:abc"))
            put("second_warning_speed_distance_text_view", Field("1,2 km"))
        }
        val i = VietMapWidgetParser.parse(f, mapOf("ic:abc" to 2))!!
        assertEquals(2, i.alerts.size)
        assertEquals(8, i.alerts[0].kind)
        assertEquals(80, i.alerts[0].value)
        assertEquals(350, i.alerts[0].distanceM)
        assertEquals(2, i.alerts[1].kind)
        assertEquals(1200, i.alerts[1].distanceM)
    }

    @Test fun hiddenSlotIgnored() {
        val f = base().apply {
            put("al_upcoming_alert_left", Field(shown = false))
            put("warning_speed_distance_text_view", Field("200m"))
            put("warning_alert_image", Field(iconKey = "ic:1"))
        }
        assertEquals(0, VietMapWidgetParser.parse(f)!!.alerts.size)
    }

    @Test fun unknownIconIsGeneric() {
        val f = base().apply {
            put("warning_alert_image", Field(iconKey = "ic:zz"))
            put("warning_speed_distance_text_view", Field("500"))
        }
        val a = VietMapWidgetParser.parse(f)!!.alerts.single()
        assertEquals(VietMapWidgetParser.ALERT_GENERIC, a.kind)
        assertEquals(500, a.distanceM)
    }

    @Test fun screenParserUsesWidgetIds() {
        val p = "vn.vietmap.live:id/"
        val nodes = listOf(
            VietMapScreenParser.Node(p + "warning_speed_limit_widget_text_view", "80", null),
            VietMapScreenParser.Node(p + "speed_limit_widget_text_view", "50", null),
            VietMapScreenParser.Node(p + "current_speed_textview", "45", null),
            VietMapScreenParser.Node(p + "warning_speed_distance_text_view", "300 m", null),
        )
        val i = VietMapScreenParser.parse(nodes)
        assertEquals(50, i.limitKmh)
        assertNull(i.speedKmh)
        assertEquals(80, i.alerts.single().value)
    }
}
