package vn.hudbridge.service

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import vn.hudbridge.core.SourceMixer
import vn.hudbridge.core.VietMapScreenParser

/**
 * Dịch vụ Trợ năng lấy giới hạn tốc độ và cảnh báo của VietMap Live. Người dùng phải tự bật trong
 * Cài đặt › Trợ năng. Có hai cách, tuỳ VietMap đang hiện thế nào:
 *
 * - VietMap mở toàn màn hình: đọc chữ trong cửa sổ của VietMap, không đọc cửa sổ app khác.
 * - VietMap chạy nền: bong bóng nổi là cửa sổ không chạm được nên Android không cho dịch vụ thấy chữ trong đó.
 *   Nếu người dùng bật thêm "Đọc bong bóng VietMap", [BubbleCapture] chụp màn hình mỗi giây để đọc.
 */
class VietMapReaderService : AccessibilityService() {

    companion object {
        val VIETMAP_PACKAGES = setOf("vn.vietmap.live", "vn.vietmap.vietmaplive", "com.vietmap.live")
        private const val SCAN_MS = 1000L
        private const val DUMP_EVERY_MS = 15_000L

        @Volatile var connected = false
            private set
    }

    private val main = Handler(Looper.getMainLooper())
    private var lastScan = 0L
    private var lastDump = 0L
    private var lastSummary = ""
    private val bubble by lazy { BubbleCapture(this) }

    private val periodic = object : Runnable {
        override fun run() {
            if (HudService.running && !HudService.resting) { // không đọc khi HUD không chạy, đỡ tốn pin
                scan()
                bubble.tick()
            } else {
                bubble.stop()
            }
            main.postDelayed(this, SCAN_MS)
        }
    }

    override fun onServiceConnected() {
        connected = true
        NavBus.log("Đã bật đọc VietMap Live (Trợ năng)")
        main.post(periodic)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (HudService.running && pkg in VIETMAP_PACKAGES && SystemClock.elapsedRealtime() - lastScan > 300) scan()
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        connected = false
        bubble.close()
        main.removeCallbacks(periodic)
        NavBus.end(SourceMixer.VIETMAP_SCREEN)
        super.onDestroy()
    }

    private fun scan() {
        lastScan = SystemClock.elapsedRealtime()
        val nodes = ArrayList<VietMapScreenParser.Node>()
        try {
            for (w in windows) {
                val root = w.root ?: continue
                if (root.packageName?.toString() !in VIETMAP_PACKAGES) continue
                collect(root, nodes, 0)
            }
        } catch (e: Exception) {
            return
        }
        if (nodes.isEmpty()) return
        val info = VietMapScreenParser.parse(nodes)
        if (info.limitKmh != null || info.alerts.isNotEmpty()) {
            NavBus.update(SourceMixer.VIETMAP_SCREEN, info, navigating = false)
        }
        val summary = "giới hạn=${info.limitKmh} cảnh báo=${info.alerts.joinToString { "${it.kind}@${it.distanceM}m" }}"
        if (summary != lastSummary) {
            lastSummary = summary
            NavBus.log("VietMap màn hình: $summary")
        }
        if (lastScan - lastDump > DUMP_EVERY_MS) {
            lastDump = lastScan
            NavBus.lastVietMapTree = VietMapScreenParser.dump(nodes)
        }
    }

    private fun collect(n: AccessibilityNodeInfo, out: MutableList<VietMapScreenParser.Node>, depth: Int) {
        if (depth > 30 || out.size > 400) return
        out += VietMapScreenParser.Node(n.viewIdResourceName, n.text?.toString(), n.contentDescription?.toString())
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            collect(c, out, depth + 1)
        }
    }
}
