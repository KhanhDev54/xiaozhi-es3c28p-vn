package vn.hudbridge.core

/**
 * Đoán hướng rẽ từ hình mũi tên trong thông báo Google Maps, chỉ dùng khi chữ
 * không cho biết hướng. Mũi tên của Google Maps thường đi từ dưới lên rồi bẻ
 * sang hướng rẽ, nên so trọng tâm phần trên với phần dưới của hình.
 *
 * Đây là cách đoán thô; kết quả có thể sai với các hình lạ (vòng xuyến, nhập làn).
 *
 * @param opaque mảng w*h, true nếu điểm ảnh thuộc mũi tên.
 */
object IconClassifier {

    fun classify(opaque: BooleanArray, w: Int, h: Int): Turn {
        require(opaque.size == w * h)
        val bands = 3
        val sumX = DoubleArray(bands)
        val count = IntArray(bands)
        var total = 0
        for (y in 0 until h) {
            val band = minOf(bands - 1, y * bands / h)
            for (x in 0 until w) {
                if (opaque[y * w + x]) {
                    sumX[band] += x.toDouble()
                    count[band]++
                    total++
                }
            }
        }
        if (total < w * h / 50) return Turn.NONE

        val cx = (w - 1) / 2.0
        fun center(b: Int) = if (count[b] > 0) sumX[b] / count[b] else cx
        val top = center(0)
        val bottom = center(2)

        // Quay đầu: phần dưới có hai cột tách rời (thân đi lên và đầu mũi tên đi xuống).
        if (hasTwoColumns(opaque, w, h, from = h * 2 / 3, to = h)) {
            return if (top < cx) Turn.U_TURN else Turn.U_TURN_RIGHT
        }

        val shift = (top - bottom) / w // âm = lệch trái
        return when {
            shift < -0.22 -> Turn.LEFT
            shift < -0.08 -> Turn.SLIGHT_LEFT
            shift > 0.22 -> Turn.RIGHT
            shift > 0.08 -> Turn.SLIGHT_RIGHT
            else -> Turn.CONTINUE
        }
    }

    private fun hasTwoColumns(opaque: BooleanArray, w: Int, h: Int, from: Int, to: Int): Boolean {
        val colHas = BooleanArray(w)
        for (y in from until to) for (x in 0 until w) if (opaque[y * w + x]) colHas[x] = true
        var runs = 0
        var inRun = false
        var gap = 0
        for (x in 0 until w) {
            if (colHas[x]) {
                if (!inRun) {
                    if (runs == 0 || gap >= w / 8) runs++
                    inRun = true
                }
                gap = 0
            } else {
                inRun = false
                gap++
            }
        }
        return runs >= 2
    }
}
