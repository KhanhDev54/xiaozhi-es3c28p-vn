package vn.hudbridge.core

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Nhận ra hình trong bong bóng VietMap (camera, đèn đỏ, cấm rẽ…) bằng một "dấu" thô: chia hình thành lưới
 * [N]×[N], mỗi ô ghi một chữ theo màu chính. Dấu chịu được nền phía sau bong bóng hơi lộ qua và mọi cỡ bong bóng.
 *
 * Hình chưa có mẫu: app ghi dấu vào nhật ký, thêm một dòng vào [KNOWN] là nhận được.
 */
object BubbleIcons {
    const val N = 14

    /** W trắng, K tối, R đỏ, G xanh lá, B xanh dương, '-' lẫn màu, '.' ngoài hình tròn. Null nếu ngoài ảnh hoặc ô chỉ có một màu. */
    fun fingerprint(p: Pixels, cx: Double, cy: Double, radius: Double): String? {
        val out = StringBuilder(N * N)
        for (j in 0 until N) for (i in 0 until N) {
            val u = (i + 0.5) * 2 / N - 1
            val v = (j + 0.5) * 2 / N - 1
            if (u * u + v * v > 0.8) { // bỏ mép, nơi vòng đỏ lẫn với nền
                out.append('.')
                continue
            }
            // Trung bình diện tích, tính cả phần lẻ của điểm ảnh: bong bóng nhỏ thì mỗi ô chỉ rộng khoảng 4 điểm.
            val side = 2 * radius / N
            val ax = cx - radius + side * i
            val ay = cy - radius + side * j
            var r = 0.0
            var g = 0.0
            var b = 0.0
            for (y in floor(ay).toInt()..floor(ay + side).toInt()) for (x in floor(ax).toInt()..floor(ax + side).toInt()) {
                val part = (min(ax + side, x + 1.0) - max(ax, x.toDouble())) * (min(ay + side, y + 1.0) - max(ay, y.toDouble()))
                if (part <= 0) continue
                if (!p.has(x, y)) return null
                val c = p[x, y]
                r += (c shr 16 and 255) * part
                g += (c shr 8 and 255) * part
                b += (c and 255) * part
            }
            val area = side * side
            out.append(color((r / area).toInt(), (g / area).toInt(), (b / area).toInt()))
        }
        val s = out.toString()
        return s.takeIf { t -> t.filter { it != '.' }.toSet().size > 1 }
    }

    private fun color(r: Int, g: Int, b: Int): Char {
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        return when {
            hi - lo > 60 && r == hi && r - max(g, b) > 45 -> 'R'
            hi - lo > 60 && b == hi -> 'B'
            hi - lo > 60 && g == hi -> 'G'
            lo > 165 -> 'W'
            hi < 135 -> 'K'
            else -> '-'
        }
    }

    /** Loại hình tại (cx, cy); [print] là dấu của chính hình đó. */
    fun classify(p: Pixels, cx: Double, cy: Double, radius: Double, print: String): Int? {
        val kind = match(print)
        return if (kind == CAMERA && hasGreenLight(p, cx, cy, radius)) CAMERA_REDLIGHT else kind
    }

    /**
     * Camera đèn đỏ và camera tốc độ chỉ khác nhau ở hình nhỏ góc trên bên phải, lưới thô không phân biệt được:
     * tìm chấm xanh của cột đèn.
     */
    private fun hasGreenLight(p: Pixels, cx: Double, cy: Double, radius: Double): Boolean {
        var n = 0
        for (y in (cy - radius * 0.6).toInt()..cy.toInt()) for (x in cx.toInt()..(cx + radius * 0.6).toInt()) {
            if (!p.has(x, y)) continue
            val c = p[x, y]
            val g = c shr 8 and 255
            if (g > (c shr 16 and 255) + 30 && g > (c and 255) + 8) n++
        }
        return n > radius * radius * 0.004
    }

    /** Mã hud_alert_t của hình giống nhất, hoặc null nếu không giống hẳn hình nào. */
    fun match(print: String): Int? {
        var best = 1.0
        var other = 1.0
        var kind = 0
        for ((k, known) in KNOWN) {
            val d = difference(print, known)
            if (d < best) {
                if (k != kind) other = best
                best = d
                kind = k
            } else if (k != kind && d < other) other = d
        }
        return kind.takeIf { best < MAX_DIFF && other - best > MIN_MARGIN }
    }

    fun difference(a: String, b: String): Double {
        var sum = 0.0
        var n = 0
        for (i in a.indices) {
            if (a[i] == '.' || b[i] == '.') continue
            n++
            if (a[i] != b[i]) sum += if (a[i] == '-' || b[i] == '-') 0.4 else 1.0
        }
        return if (n == 0) 1.0 else sum / n
    }

    private const val CAMERA = 2
    private const val CAMERA_REDLIGHT = 3
    private const val MAX_DIFF = 0.10
    private const val MIN_MARGIN = 0.02

    private val KNOWN: List<Pair<Int, String>> = BUBBLE_ICONS.lines().filter { it.isNotBlank() }.map { line ->
        val (kind, _, print) = line.trim().split(' ')
        kind.toInt() to print
    }
}
