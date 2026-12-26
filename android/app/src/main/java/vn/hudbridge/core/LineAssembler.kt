package vn.hudbridge.core

import java.io.ByteArrayOutputStream

/**
 * Ghép các mảnh BLE thành từng dòng. Ghép theo byte rồi mới đổi sang chữ: một mảnh có thể kết thúc giữa
 * chữ có dấu, đổi từng mảnh riêng sẽ làm hỏng chữ đó.
 */
class LineAssembler(private val maxBytes: Int = 2048) {
    private val buffer = ByteArrayOutputStream()

    /** Các dòng vừa đủ, đã bỏ khoảng trắng hai đầu; dòng trống bị bỏ. */
    fun feed(bytes: ByteArray): List<String> {
        val lines = ArrayList<String>()
        for (b in bytes) {
            if (b == '\n'.code.toByte()) {
                val line = String(buffer.toByteArray(), Charsets.UTF_8).trim()
                buffer.reset()
                if (line.isNotEmpty()) lines += line
            } else {
                if (buffer.size() >= maxBytes) buffer.reset()
                buffer.write(b.toInt())
            }
        }
        return lines
    }

    fun reset() = buffer.reset()
}
