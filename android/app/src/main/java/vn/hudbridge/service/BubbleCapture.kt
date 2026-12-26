package vn.hudbridge.service

import android.accessibilityservice.AccessibilityService
import android.annotation.TargetApi
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import vn.hudbridge.core.NavInfo
import vn.hudbridge.core.Pixels
import vn.hudbridge.core.SourceMixer
import vn.hudbridge.core.VietMapBubbleReader
import java.util.concurrent.Executors

/**
 * Chụp màn hình qua dịch vụ Trợ năng (Android 11+) để đọc bong bóng nổi của VietMap Live.
 * Ảnh chỉ nằm trong bộ nhớ, đọc xong là bỏ: không lưu, không gửi đi đâu.
 */
class BubbleCapture(private val service: AccessibilityService) {
    companion object {
        /** Số lần chụp liên tiếp không thấy bong bóng thì bỏ số cũ. */
        private const val LOST_AFTER = 4
        /** Android không trả lời lần chụp trong chừng này thì coi như mất, chụp lại. */
        private const val CAPTURE_TIMEOUT_MS = 10_000L

        @Volatile var status = "chưa chạy"
            private set
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val reader = VietMapBubbleReader()
    private var buffer = IntArray(0)
    private var lastSummary = ""
    @Volatile private var busy = false
    private var captureAt = 0L
    @Volatile private var missed = 0
    @Volatile private var active = false

    /** Gọi mỗi giây trên luồng chính (Android giới hạn khoảng 1 ảnh mỗi giây trên Android 11). */
    fun tick() {
        if (!Prefs.bubbleEnabled(service)) return stop()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            status = "cần Android 11 trở lên"
            return
        }
        if (service.getSystemService(PowerManager::class.java)?.isInteractive == false) {
            status = "màn hình đang tắt, không đọc được"
            return lost()
        }
        val now = SystemClock.elapsedRealtime()
        if (busy && now - captureAt < CAPTURE_TIMEOUT_MS) return
        busy = true
        captureAt = now
        active = true
        try {
            capture()
        } catch (e: Exception) {
            busy = false
            failed("lỗi chụp màn hình: ${e.message}")
        }
    }

    fun stop() {
        if (!active) return
        active = false
        status = "chưa chạy"
        lastSummary = ""
        NavBus.end(SourceMixer.VIETMAP_BUBBLE)
    }

    fun close() {
        stop()
        worker.shutdown()
    }

    @TargetApi(Build.VERSION_CODES.R)
    private fun capture() = service.takeScreenshot(
        // Ảnh có thể tới sau khi dịch vụ đã tắt và worker đã đóng: bỏ ảnh đó.
        Display.DEFAULT_DISPLAY, { if (!worker.isShutdown) worker.execute(it) },
        object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(shot: AccessibilityService.ScreenshotResult) {
                try {
                    val pixels = shot.hardwareBuffer.use { hw ->
                        val hard = Bitmap.wrapHardwareBuffer(hw, shot.colorSpace) ?: return failed("không lấy được ảnh")
                        val soft = hard.copy(Bitmap.Config.ARGB_8888, false)
                        hard.recycle()
                        val w = soft.width
                        val h = soft.height
                        if (buffer.size != w * h) buffer = IntArray(w * h)
                        soft.getPixels(buffer, 0, w, 0, 0, w, h)
                        soft.recycle()
                        Pixels(buffer, w, h)
                    }
                    if (active) publish(reader.readSteady(pixels))
                } catch (e: Exception) {
                    failed("lỗi đọc ảnh: ${e.message}")
                } finally {
                    busy = false
                }
            }

            override fun onFailure(code: Int) {
                busy = false
                // Chụp dày quá thì bỏ qua lượt này, lượt sau chụp tiếp.
                if (code != AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) failed("Android không cho chụp màn hình (mã $code)")
            }
        },
    )

    private fun publish(r: VietMapBubbleReader.Reading?) {
        if (r == null) {
            status = "không thấy bong bóng VietMap trên màn hình"
            return lost()
        }
        missed = 0
        status = "đang đọc, giới hạn ${r.limitKmh ?: "không rõ"}"
        NavBus.update(
            SourceMixer.VIETMAP_BUBBLE,
            NavInfo(source = "VietMap Live (bong bóng)", limitKmh = r.limitKmh, alerts = r.alerts),
            navigating = false,
        )
        log("giới hạn=${r.limitKmh} cảnh báo=${r.alerts.map { a -> "${a.kind}${a.value?.let { "($it)" } ?: ""}" }.sorted()}" +
            r.icons.joinToString("") { "\n  hình chưa biết: $it" })
    }

    private fun failed(why: String) {
        status = why
        log(why)
        lost()
    }

    private fun lost() {
        if (++missed == LOST_AFTER) {
            NavBus.end(SourceMixer.VIETMAP_BUBBLE)
            log("mất bong bóng ($status)")
        }
    }

    /** Khoảng cách đổi mỗi giây nên không ghi, kẻo nhật ký đầy. */
    private fun log(summary: String) {
        if (summary == lastSummary) return
        lastSummary = summary
        NavBus.log("Bong bóng VietMap: $summary")
    }
}
