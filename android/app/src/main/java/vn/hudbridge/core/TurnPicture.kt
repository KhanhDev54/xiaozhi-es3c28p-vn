package vn.hudbridge.core

import java.util.Base64

/**
 * Hình mũi tên lấy từ thông báo của app bản đồ, gửi nguyên sang HUD bằng bản tin `pic`: [SIZE]×[SIZE] điểm,
 * mỗi điểm 1 bit, theo hàng, bit cao trước. Vừa một frame HLP/1.
 */
data class TurnPicture(val bits: String) {
    /** Bản tin state nhắc lại số này để HUD biết hình nào đang đúng. */
    val id: Int get() = (bits.hashCode() and 0x7fffffff).coerceAtLeast(1)

    fun message(): String = "{\"v\":1,\"t\":\"pic\",\"id\":$id,\"b\":\"$bits\"}\n"

    companion object {
        const val SIZE = 48
        private const val MARGIN = 1

        /**
         * @param alpha độ đục 0..255 của từng điểm ảnh.
         * @return null nếu không giống mũi tên: hình trống, hoặc nền đặc nên không tách được nét.
         */
        fun from(alpha: IntArray, w: Int, h: Int): TurnPicture? {
            require(alpha.size == w * h)
            var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
            for (y in 0 until h) for (x in 0 until w) if (alpha[y * w + x] >= 128) {
                x0 = minOf(x0, x); x1 = maxOf(x1, x); y0 = minOf(y0, y); y1 = maxOf(y1, y)
            }
            val side = maxOf(x1 - x0, y1 - y0) + 1
            if (side < 8) return null
            // Cắt lề thừa để mũi tên to hết ô, giữ nguyên tỉ lệ và nằm giữa.
            val inner = SIZE - 2 * MARGIN
            val left = (x0 + x1 + 1 - side) / 2.0
            val top = (y0 + y1 + 1 - side) / 2.0
            val step = side.toDouble() / inner
            val bytes = ByteArray(SIZE * SIZE / 8)
            var on = 0
            for (y in 0 until inner) for (x in 0 until inner) {
                var sum = 0
                for (sy in 0 until SAMPLES) for (sx in 0 until SAMPLES) {
                    val px = Math.floor(left + (x + (sx + 0.5) / SAMPLES) * step).toInt()
                    val py = Math.floor(top + (y + (sy + 0.5) / SAMPLES) * step).toInt()
                    if (px in 0 until w && py in 0 until h) sum += alpha[py * w + px]
                }
                if (sum >= 128 * SAMPLES * SAMPLES) {
                    val i = (y + MARGIN) * SIZE + x + MARGIN
                    bytes[i / 8] = (bytes[i / 8].toInt() or (0x80 shr (i % 8))).toByte()
                    on++
                }
            }
            if (on * 100 < inner * inner * 5 || on * 100 > inner * inner * 65) return null
            return TurnPicture(Base64.getEncoder().encodeToString(bytes))
        }

        private const val SAMPLES = 4
    }
}
