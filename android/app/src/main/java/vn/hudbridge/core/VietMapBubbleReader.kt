package vn.hudbridge.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Ảnh ARGB thuần, để bộ đọc chạy được cả trong test trên máy tính. */
class Pixels(val argb: IntArray, val w: Int, val h: Int) {
    operator fun get(x: Int, y: Int) = argb[y * w + x]
    fun has(x: Int, y: Int) = x in 0 until w && y in 0 until h
}

/**
 * Đọc bong bóng nổi 2×2 của VietMap Live từ ảnh chụp màn hình.
 *
 * VietMap Live 3.4.4 bỏ hết widget màn hình chính, còn bong bóng là cửa sổ "không chạm được" nên dịch vụ
 * Trợ năng không thấy chữ bên trong; chỉ còn cách nhìn ảnh.
 *
 * Bố cục (mọi khoảng cách tính theo r = bán kính phần trắng của biển giới hạn):
 *
 *     [ biển giới hạn ]  [ tốc độ xe ]
 *     ------- đường kẻ ngang --------      [ biển đang có hiệu lực, ]
 *     [ cảnh báo 1    ]  [ cảnh báo 2 ]    [ xếp dọc bên phải       ]
 *       khoảng cách        khoảng cách
 *
 * Cách tìm: đĩa trắng tròn có vòng đỏ bao quanh, và có đường kẻ ngang đúng chỗ bên dưới. Nhờ vậy bong bóng
 * nằm đâu, cỡ nào cũng đọc được. Chữ không khớp mẫu rõ ràng thì bỏ, không đoán.
 */
class VietMapBubbleReader {
    /** Vị trí bong bóng: tâm và bán kính phần trắng của biển giới hạn. */
    data class Spot(val cx: Double, val cy: Double, val r: Double)

    /** [icons]: mã các hình chưa nhận ra, để ghi nhật ký và bổ sung mẫu sau. */
    data class Reading(val spot: Spot, val limitKmh: Int?, val alerts: List<Alert>, val icons: List<String>)

    private var last: Spot? = null
    private var shownLimit: Int? = null
    private var pendingLimit: Int? = null

    /** Như [read], nhưng giới hạn mới phải đọc giống nhau hai lần liền mới nhận, phòng một ảnh bị che hay đang đổi số. */
    fun readSteady(p: Pixels): Reading? {
        val r = read(p) ?: return null
        if (r.limitKmh == pendingLimit) shownLimit = r.limitKmh
        pendingLimit = r.limitKmh
        return r.copy(limitKmh = shownLimit)
    }

    fun read(p: Pixels): Reading? {
        val spot = locate(p) ?: return null
        last = spot
        val (cx, cy, r) = spot
        val limit = roundSign(p, cx, cy, r * RING)?.let { readLimit(p, it) }
        val alerts = ArrayList<Alert>()
        val unknown = ArrayList<String>()
        for (dx in CELL_X) {
            val x = cx + dx * r
            val y = cy + CELL_Y * r
            val dist = distance(p, x, cy + DIST_Y * r, r) ?: continue // ô trống hiện "--"
            val number = roundSign(p, x, y, CELL_R * r)?.let { readLimit(p, it) }
            if (number != null) {
                alerts += Alert(VietMapWidgetParser.ALERT_SPEED_SIGN, dist, number)
                continue
            }
            val print = BubbleIcons.fingerprint(p, x, y, CELL_R * r) ?: continue
            val kind = BubbleIcons.classify(p, x, y, CELL_R * r, print)
            if (kind == null) unknown += print
            alerts += Alert(kind ?: VietMapWidgetParser.ALERT_GENERIC, dist)
        }
        for (i in 0..2) { // biển đang có hiệu lực: chỉ nhận hình đã biết, vì phía sau là app khác chứ không phải nền bong bóng
            val print = BubbleIcons.fingerprint(p, cx + SIDE_X * r, cy + (SIDE_Y + i * SIDE_STEP) * r, SIDE_R * r) ?: continue
            val kind = BubbleIcons.match(print) ?: continue
            if (alerts.none { it.kind == kind }) alerts += Alert(kind, 0)
        }
        return Reading(spot, limit, alerts.sortedBy { it.distanceM }.take(4), unknown)
    }

    // ---- Tìm bong bóng ----

    private fun locate(p: Pixels): Spot? {
        last?.let { s ->
            // Chỗ cũ trước: nhanh, và vẫn đúng khi VietMap tạm thời không có biển giới hạn.
            val near = roundSign(p, s.cx, s.cy, s.r * RING)
            if (near != null && abs(near.r - s.r) < s.r * 0.08 && hasDivider(p, near)) return near
            if (near == null && hasDivider(p, s)) return s
        }
        return findDiscs(p).filter { hasDivider(p, it) }.maxByOrNull { it.r }
    }

    /** Các mảng trắng liền, tròn, được vòng đỏ bao quanh. */
    private fun findDiscs(p: Pixels): List<Spot> {
        val step = max(1, min(p.w, p.h) / 540)
        val gw = p.w / step
        val gh = p.h / step
        val seen = BooleanArray(gw * gh)
        val stack = IntArray(gw * gh)
        val out = ArrayList<Spot>()
        val maxSide = min(gw, gh) / 2
        for (start in 0 until gw * gh) {
            if (seen[start] || !white(p[start % gw * step, start / gw * step])) continue
            var top = 0
            stack[top++] = start
            seen[start] = true
            var n = 0
            var x0 = gw
            var x1 = 0
            var y0 = gh
            var y1 = 0
            while (top > 0) {
                val at = stack[--top]
                val x = at % gw
                val y = at / gw
                n++
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
                for (k in 0..3) {
                    val nx = x + DX[k]
                    val ny = y + DY[k]
                    if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) continue
                    val to = ny * gw + nx
                    if (seen[to] || !white(p[nx * step, ny * step])) continue
                    seen[to] = true
                    stack[top++] = to
                }
            }
            val w = x1 - x0 + 1
            val h = y1 - y0 + 1
            if (w < 16 || w > maxSide || abs(w - h) > max(2, w / 12)) continue
            if (n.toDouble() / (w * h) !in 0.45..0.82) continue // đĩa tròn đặc là 0,785; chữ số chiếm bớt
            roundSign(p, (x0 + w / 2.0) * step, (y0 + h / 2.0) * step, w / 2.0 * step * RING)?.let { out += it }
        }
        return out
    }

    /**
     * Biển tròn viền đỏ nền trắng quanh (cx, cy), [outer] là bán kính ngoài ước lượng.
     * Đo lại tâm và bán kính phần trắng; null nếu không phải biển như vậy.
     */
    private fun roundSign(p: Pixels, cx: Double, cy: Double, outer: Double): Spot? {
        var x = cx
        var y = cy
        var r = 0.0
        repeat(2) {
            val left = whiteEdge(p, x, y, -1, 0, outer) ?: return null
            val right = whiteEdge(p, x, y, 1, 0, outer) ?: return null
            val up = whiteEdge(p, x, y, 0, -1, outer) ?: return null
            val down = whiteEdge(p, x, y, 0, 1, outer) ?: return null
            x += (right - left) / 2.0
            y += (down - up) / 2.0
            r = (left + right + up + down) / 4.0
            if (abs(left + right - up - down) > r * 0.25) return null
        }
        var ring = 0
        var inside = 0
        for (i in 0 until 48) {
            val a = 2 * PI * i / 48
            if (red(at(p, x + cos(a) * r * 1.12, y + sin(a) * r * 1.12))) ring++
            if (white(at(p, x + cos(a) * r * 0.9, y + sin(a) * r * 0.9))) inside++
        }
        return if (ring >= 44 && inside >= 44) Spot(x, y, r) else null
    }

    /** Từ ngoài vào: khoảng cách tới điểm trắng đầu tiên sau khi đã gặp vòng đỏ. */
    private fun whiteEdge(p: Pixels, cx: Double, cy: Double, dx: Int, dy: Int, outer: Double): Double? {
        var reds = 0
        var d = outer * 1.08
        while (d > outer * 0.5) {
            val c = at(p, cx + dx * d, cy + dy * d)
            if (red(c)) reds++ else if (white(c) && reds >= 2) return d + 0.5
            d -= 1.0
        }
        return null
    }

    /** Đường kẻ ngang giữa bong bóng: sáng hơn cả phía trên lẫn phía dưới, gần suốt chiều rộng. */
    private fun hasDivider(p: Pixels, s: Spot): Boolean {
        val gap = max(4, (s.r * 0.12).roundToInt())
        val reach = max(2, (s.r * 0.07).roundToInt())
        val y0 = (s.cy + DIVIDER_Y * s.r).roundToInt()
        if (y0 - reach - gap < 0 || y0 + reach + gap >= p.h) return false
        val from = (s.cx - 1.5 * s.r).roundToInt()
        val to = (s.cx + 4.2 * s.r).roundToInt()
        for (y in y0 - reach..y0 + reach) {
            var hit = 0
            var total = 0
            var x = from
            while (x <= to) {
                if (x in 0 until p.w) {
                    total++
                    val l = luma(p[x, y])
                    if (l - luma(p[x, y - gap]) > 22 && l - luma(p[x, y + gap]) > 22) hit++
                }
                x += 3
            }
            if (total * 3 >= (to - from) * 0.8 && hit >= total * 0.9) return true
        }
        return false
    }

    // ---- Đọc chữ ----

    /** Số trên biển (chữ đen nền trắng); null nếu không phải số giới hạn hợp lý. */
    private fun readLimit(p: Pixels, s: Spot): Int? {
        val t = text(p, s.cx - s.r * 0.86, s.cy - s.r * 0.5, s.cx + s.r * 0.86, s.cy + s.r * 0.5, disc = s)
        return t?.toIntOrNull()?.takeIf { it in 5..130 && it % 5 == 0 }
    }

    /** "85m", "1.2km" → mét; null nếu trống ("--") hoặc đọc không rõ. */
    private fun distance(p: Pixels, cx: Double, cy: Double, r: Double): Int? {
        val t = text(p, cx - r * 1.45, cy - r * 0.42, cx + r * 1.45, cy + r * 0.42, disc = null) ?: return null
        val m = DIST.matchEntire(t) ?: return null
        val n = m.groupValues[1].toDoubleOrNull() ?: return null
        val meters = if (m.groupValues[2] == "km") n * 1000 else n
        return meters.roundToInt().takeIf { it <= 20_000 }
    }

    /** [disc]: đọc chữ đen trong đĩa trắng này; null thì đọc chữ trắng. Cắt từng chữ theo cột trống rồi so với mẫu. Một chữ không chắc là bỏ cả chuỗi (null). */
    private fun text(p: Pixels, x0: Double, y0: Double, x1: Double, y1: Double, disc: Spot?): String? {
        val l = max(0, x0.roundToInt())
        val t = max(0, y0.roundToInt())
        val w0 = min(p.w, x1.roundToInt()) - l
        val h0 = min(p.h, y1.roundToInt()) - t
        if (w0 < 8 || h0 < 6) return null
        // Độ "có mực" 0..1. Chữ trắng: lấy kênh yếu nhất để tách khỏi cả nền tối lẫn nền đỏ khi vượt tốc.
        val raw = FloatArray(w0 * h0) { i ->
            val x = l + i % w0
            val y = t + i / w0
            when {
                disc == null -> weakest(p[x, y]).toFloat()
                hypot(x - disc.cx, y - disc.cy) > disc.r * 0.93 -> 0f // góc khung chạm vòng đỏ
                else -> 255f - luma(p[x, y])
            }
        }
        // Chữ nhỏ thì phóng to trước, để mép chữ cắt đúng hơn một điểm ảnh.
        val zoom = if (h0 < 60) 3 else 1
        val w = w0 * zoom
        val h = h0 * zoom
        val ink = if (zoom == 1) raw else enlarge(raw, w0, h0, zoom)
        val sorted = ink.copyOf().also { it.sort() }
        val lo = sorted[sorted.size / 4]
        val hi = sorted[(sorted.size * 0.985).toInt()]
        if (hi - lo < 60) return null
        for (i in ink.indices) ink[i] = ((ink[i] - lo) / (hi - lo)).coerceIn(0f, 1f)

        val boxes = ArrayList<Box>()
        var from = -1
        for (x in 0..w) {
            val on = x < w && (0 until h).any { ink[it * w + x] > 0.5f }
            if (on && from < 0) from = x
            if (!on && from >= 0) {
                val rows = (0 until h).filter { y -> (from until x).any { ink[y * w + it] > 0.5f } }
                boxes += Box(from, x, rows.first(), rows.last() + 1)
                from = -1
            }
        }
        val line = boxes.maxOfOrNull { it.h } ?: return null
        if (line < 7 * zoom) return null
        val base = boxes.filter { it.h > line * 0.8 }.maxOf { it.y1 }
        val out = StringBuilder()
        for (b in boxes) {
            if (b.h < line * 0.35) {
                // Dấu thập phân nằm sát chân chữ; còn lại (gạch ngang) thì không phải khoảng cách.
                if (b.y0 > base - line * 0.35 && b.w < line * 0.35) out.append('.') else return null
                continue
            }
            out.append(glyph(ink, w, h, b.x0, b.x1, b.y0, b.y1, b.h.toDouble() / line) ?: return null)
        }
        return out.toString().ifEmpty { null }
    }

    private fun enlarge(src: FloatArray, w: Int, h: Int, k: Int) = FloatArray(w * k * h * k) { i ->
        val x = ((i % (w * k) + 0.5f) / k - 0.5f).coerceIn(0f, w - 1f)
        val y = ((i / (w * k) + 0.5f) / k - 0.5f).coerceIn(0f, h - 1f)
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = min(w - 1, x0 + 1)
        val y1 = min(h - 1, y0 + 1)
        val fx = x - x0
        val fy = y - y0
        (src[y0 * w + x0] * (1 - fx) + src[y0 * w + x1] * fx) * (1 - fy) + (src[y1 * w + x0] * (1 - fx) + src[y1 * w + x1] * fx) * fy
    }

    private fun glyph(ink: FloatArray, w: Int, h: Int, x0: Int, x1: Int, y0: Int, y1: Int, tall: Double): Char? {
        val aspect = (x1 - x0).toDouble() / (y1 - y0)
        val v = FloatArray(GW * GH)
        for (j in 0 until GH) for (i in 0 until GW) {
            // Trung bình diện tích, tính cả phần lẻ của điểm ảnh, vì chữ nhỏ chỉ cao khoảng 20 điểm.
            val ax = x0 + (x1 - x0) * i / GW.toDouble()
            val bx = x0 + (x1 - x0) * (i + 1) / GW.toDouble()
            val ay = y0 + (y1 - y0) * j / GH.toDouble()
            val by = y0 + (y1 - y0) * (j + 1) / GH.toDouble()
            var sum = 0.0
            var area = 0.0
            for (y in ay.toInt()..min(h - 1, by.toInt())) for (x in ax.toInt()..min(w - 1, bx.toInt())) {
                val a = (min(bx, x + 1.0) - max(ax, x.toDouble())) * (min(by, y + 1.0) - max(ay, y.toDouble()))
                if (a <= 0) continue
                sum += ink[y * w + x] * a
                area += a
            }
            v[j * GW + i] = (sum / area).toFloat()
        }
        var best = 9.0
        var second = 9.0
        var ch = '?'
        for (g in GLYPHS) {
            if ((g.ch == 'm') != (tall < 0.87)) continue // chữ m thấp hơn chữ số và chữ k
            var d = 0.0
            for (i in v.indices) d += abs(v[i] - g.v[i])
            d = d / v.size + abs(aspect - g.aspect) * 0.25
            if (d < best) {
                if (g.ch != ch) second = best
                best = d
                ch = g.ch
            } else if (d < second && g.ch != ch) second = d
        }
        // Chữ rất nhỏ thì mờ, lệch mẫu nhiều hơn; vẫn nhận nếu chữ giống nhì thua xa.
        val margin = second - best
        return ch.takeIf { (best < MAX_DIFF && margin > MIN_MARGIN) || (best < MAX_DIFF_CLEAR && margin > CLEAR_MARGIN) }
    }

    private class Box(val x0: Int, val x1: Int, val y0: Int, val y1: Int) {
        val w get() = x1 - x0
        val h get() = y1 - y0
    }

    private class Glyph(val ch: Char, val aspect: Double, val v: FloatArray)

    companion object {
        /** Tỉ lệ các ô theo r, đo từ ảnh chụp VietMap Live 3.4.5. */
        const val RING = 1.25
        const val DIVIDER_Y = 1.77
        const val CELL_Y = 3.18
        const val CELL_R = 0.76
        const val DIST_Y = 4.35
        val CELL_X = doubleArrayOf(0.01, 3.01)
        const val SIDE_X = 6.05
        const val SIDE_Y = -0.4
        const val SIDE_STEP = 2.27
        const val SIDE_R = 0.95

        private const val GW = 10
        private const val GH = 14
        private const val MAX_DIFF = 0.17
        private const val MIN_MARGIN = 0.02
        private const val MAX_DIFF_CLEAR = 0.21
        private const val CLEAR_MARGIN = 0.12
        private val DIST = Regex("""(\d+(?:\.\d+)?)(km|m)""")
        private val DX = intArrayOf(1, -1, 0, 0)
        private val DY = intArrayOf(0, 0, 1, -1)

        private val GLYPHS = BUBBLE_GLYPHS.lines().map { line ->
            val (c, a, hex) = line.split(' ')
            Glyph(c[0], a.toDouble(), FloatArray(hex.length) { hex[it].digitToInt(16) / 15f })
        }

        fun luma(c: Int) = ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000
        fun weakest(c: Int) = min(c shr 16 and 255, min(c shr 8 and 255, c and 255))
        fun white(c: Int) = weakest(c) > 165 && max(c shr 16 and 255, max(c shr 8 and 255, c and 255)) - weakest(c) < 55
        fun red(c: Int): Boolean {
            val r = c shr 16 and 255
            return r > 110 && r * 10 > (c shr 8 and 255) * 15 && r * 10 > (c and 255) * 15
        }
        private fun at(p: Pixels, x: Double, y: Double): Int {
            val i = x.roundToInt()
            val j = y.roundToInt()
            return if (p.has(i, j)) p[i, j] else 0
        }
    }
}
