package vn.hudbridge.core

import org.junit.Test
import vn.hudbridge.service.DemoRoute
import java.io.File

/**
 * Ghi ra các dòng HLP/1 mà app sẽ gửi, để đối chiếu bằng bộ giải mã C của
 * firmware wazehud (test/host/decode_dump.c). Chỉ chạy khi có -Dhlp.dump=<file>.
 */
class DumpFramesTest {
    @Test fun dump() {
        val out = System.getProperty("hlp.dump") ?: return
        val lines = StringBuilder()
        val demo = DemoRoute()
        var ts = 0L
        repeat(400) { lines.append(HlpEncoder.state(demo.next(500), ts)); ts += 500 }
        val samples = listOf(
            Triple("300 m", "Rẽ trái vào Võ Văn Kiệt", "12 phút · 4,1 km · 08:42"),
            Triple("1,2 km", "Tại vòng xuyến, đi theo lối ra thứ 3 vào Điện Biên Phủ", "1 giờ 5 phút · 52 km · 2:05 CH"),
            Triple("", "Đang tính lại tuyến đường...", ""),
        )
        for ((t, x, s) in samples) {
            val n = NavTextParser.parse(t, x, s)
            lines.append(HlpEncoder.state(HudState(nav = true, speedKmh = 38, turn = n.turn, distanceM = n.distanceM,
                roundaboutExit = n.roundaboutExit, street = n.street, eta = n.eta, remainingMin = n.remainingMin,
                remainingM = n.remainingM), ts))
            ts += 500
        }
        val rich = HudState(nav = true, speedKmh = 48, limitKmh = 50, turn = Turn.LEFT, distanceM = 90, street = "Hàm Nghi",
            currentStreet = "Lê Lợi", thenTurn = Turn.RIGHT, lanes = listOf(Lane(5, 4), Lane(1, 0)),
            alerts = listOf(Alert(8, 400, 60), Alert(5, 700, severity = 3, delayMin = 6), Alert(2, -1)))
        lines.append(HlpEncoder.state(rich, ts))
        lines.append(HlpEncoder.state(HudState(nav = false, speedKmh = 0), ts))
        File(out).writeText(lines.toString())
    }
}
