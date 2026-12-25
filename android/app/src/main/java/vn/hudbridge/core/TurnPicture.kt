package vn.hudbridge.core

import java.util.Base64

/**
 * Hình mũi tên lấy từ thông báo của app bản đồ, gửi nguyên sang HUD bằng bản tin `pic`: [SIZE]×[SIZE] điểm,
 * mỗi điểm 4 bit độ đục để mép mượt, theo hàng, nửa byte cao trước; chia [PARTS] mảnh cho vừa frame HLP/1.
 */
data class TurnPicture(val data: String) {
    /** Bản tin state nhắc lại số này để HUD biết hình nào đang đúng. */
    val id: Int get() = (data.hashCode() and 0x7fffffff).coerceAtLeast(1)

    fun messages(): List<String> = data.chunked(data.length / PARTS).mapIndexed { i, part ->
        "{\"v\":1,\"t\":\"pic\",\"id\":$id,\"i\":$i,\"b\":\"$part\"}\n"
    }

    companion object {
        const val SIZE = 60
        const val PARTS = 6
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
            val bytes = ByteArray(SIZE * SIZE / 2)
            var on = 0
            for (y in 0 until SIZE) for (x in 0 until SIZE) {
                var sum = 0
                for (sy in 0 until SAMPLES) for (sx in 0 until SAMPLES) {
                    val px = Math.floor(left + (x - MARGIN + (sx + 0.5) / SAMPLES) * step).toInt()
                    val py = Math.floor(top + (y - MARGIN + (sy + 0.5) / SAMPLES) * step).toInt()
                    if (px in 0 until w && py in 0 until h) sum += alpha[py * w + px]
                }
                val level = Math.round(sum * 15.0 / (255 * SAMPLES * SAMPLES)).toInt()
                if (level >= 8) on++
                val i = y * SIZE + x
                bytes[i / 2] = (bytes[i / 2].toInt() or (level shl if (i % 2 == 0) 4 else 0)).toByte()
            }
            if (on * 100 < inner * inner * 5 || on * 100 > inner * inner * 65) return null
            return TurnPicture(Base64.getEncoder().encodeToString(bytes))
        }

        private const val SAMPLES = 4
    }
}
