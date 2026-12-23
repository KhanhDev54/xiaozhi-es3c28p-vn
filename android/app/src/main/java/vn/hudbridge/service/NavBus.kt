package vn.hudbridge.service

import android.os.SystemClock
import vn.hudbridge.core.NavInfo
import vn.hudbridge.core.SourceMixer
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Nơi trung chuyển dữ liệu giữa bộ đọc thông báo, dịch vụ BLE và màn hình app. */
object NavBus {
    val mixer = SourceMixer()

    @Volatile var lastRawNotification: String = "(chưa nhận thông báo dẫn đường nào)"
    @Volatile var lastSentLine: String = ""
    @Volatile var bleStatus: String = "Chưa chạy"
    @Volatile var wazeModStatus: String = "Chưa bật"
    /** Cây giao diện VietMap Live gần nhất (để chỉnh quy tắc đọc). */
    @Volatile var lastVietMapTree: String = ""
    /** Các ô của widget VietMap gần nhất. */
    @Volatile var lastVietMapWidget: String = ""
    @Volatile var speedKmh: Int? = null
    /** Trạng thái vừa gửi (hoặc sắp gửi khi HUD chưa nối), để màn hình chính hiện lại. */
    @Volatile var lastState: vn.hudbridge.core.HudState? = null
    @Volatile var hudReady = false
    /** Cài đặt của HUD đang kết nối; chỉ dùng trên luồng chính. */
    @Volatile var hudConfig: vn.hudbridge.core.HudConfig? = null

    fun update(sourceKey: String, info: NavInfo, navigating: Boolean = true) =
        mixer.update(sourceKey, info, navigating, SystemClock.elapsedRealtime())

    fun end(sourceKey: String) = mixer.end(sourceKey)

    private val log = ArrayDeque<String>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.ROOT)

    fun log(msg: String) {
        synchronized(log) {
            log.addFirst("${timeFmt.format(Date())}  $msg")
            while (log.size > 80) log.removeLast()
        }
    }

    fun logText(): String = synchronized(log) { log.joinToString("\n") }
}
