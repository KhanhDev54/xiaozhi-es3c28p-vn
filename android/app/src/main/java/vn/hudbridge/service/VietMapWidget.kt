package vn.hudbridge.service

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import vn.hudbridge.core.SourceMixer
import vn.hudbridge.core.VietMapWidgetParser

/**
 * Gắn widget "Cảnh báo" của VietMap Live vào HUD Bridge (không cần đặt widget
 * ra màn hình chính) rồi đọc giới hạn tốc độ, tốc độ và hai cảnh báo phía trước.
 * Cách làm học từ bong bóng tốc độ của TomJerry Auto: VietMap tự cập nhật
 * widget, HUD Bridge chỉ đọc lại các ô chữ trong đó.
 *
 * Không cần quyền Trợ năng, nên không vướng "cài đặt bị hạn chế" của Android 13+.
 */
object VietMapWidget {
    const val HOST_ID = 0x48554442 // "HUDB"
    private const val POLL_MS = 500L
    private const val DUMP_EVERY_MS = 15_000L

    private var host: Host? = null
    private var view: AppWidgetHostView? = null
    private val main = Handler(Looper.getMainLooper())
    private val names = HashMap<Int, String>()
    private var lastSummary = ""
    private var lastDump = 0L
    /** Lần cuối VietMap thật sự cập nhật widget. */
    private var lastPush = 0L
    private const val STALE_MS = 10_000L

    @Volatile var status: String = "Chưa gắn"
        private set

    private class Host(ctx: Context) : AppWidgetHost(ctx, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
            HostView(context)
    }

    private class HostView(ctx: Context) : AppWidgetHostView(ctx) {
        override fun updateAppWidget(remoteViews: RemoteViews?) {
            super.updateAppWidget(remoteViews)
            lastPush = SystemClock.elapsedRealtime()
            main.removeCallbacks(pollNow)
            main.post(pollNow)
        }
    }

    fun host(ctx: Context): AppWidgetHost =
        host ?: Host(ctx.applicationContext).also { host = it }

    /** Các widget của VietMap đang cài trên máy. */
    fun providers(ctx: Context): List<AppWidgetProviderInfo> = try {
        AppWidgetManager.getInstance(ctx).installedProviders.filter {
            it.provider.packageName.lowercase().contains("vietmap")
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun isBound(ctx: Context): Boolean {
        val id = Prefs.vietmapWidgetId(ctx)
        return id > 0 && AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id) != null
    }

    /** Bắt đầu đọc (gọi từ HudService khi chạy). */
    fun start(ctx: Context) {
        main.post {
            val id = Prefs.vietmapWidgetId(ctx)
            val info = if (id > 0) AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id) else null
            if (info == null) {
                status = "Chưa gắn"
                return@post
            }
            try {
                val h = host(ctx)
                h.startListening()
                if (view == null) {
                    view = h.createView(ctx.applicationContext, id, info).also {
                        // Đo và bố trí ngoài màn hình để các view con có kích thước, giống khi nằm trên màn hình chính.
                        val w = View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY)
                        val hh = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY)
                        it.measure(w, hh)
                        it.layout(0, 0, 720, 360)
                    }
                }
                status = "Đã gắn: ${info.loadLabel(ctx.packageManager)}"
                NavBus.log("Widget VietMap: bắt đầu đọc (${info.provider.shortClassName})")
                main.removeCallbacks(poll)
                main.post(poll)
            } catch (e: Exception) {
                status = "Lỗi: ${e.message}"
                NavBus.log("Widget VietMap lỗi: ${e.message}")
            }
        }
    }

    fun stop() {
        main.post {
            main.removeCallbacks(poll)
            try {
                host?.stopListening()
            } catch (_: Exception) {
            }
            view = null
            NavBus.end(SourceMixer.VIETMAP_WIDGET)
        }
    }

    /** Lưu widget vừa gắn; xoá widget cũ nếu có. */
    fun saveBound(ctx: Context, id: Int) {
        val old = Prefs.vietmapWidgetId(ctx)
        if (old > 0 && old != id) try {
            host(ctx).deleteAppWidgetId(old)
        } catch (_: Exception) {
        }
        Prefs.setVietmapWidgetId(ctx, id)
        view = null
        names.clear()
        status = "Đã gắn, đọc khi bấm Bắt đầu"
    }

    private val pollNow = Runnable { read() }
    private val poll = object : Runnable {
        override fun run() {
            read()
            main.postDelayed(this, POLL_MS)
        }
    }

    private fun read() {
        val root = view ?: return
        val fields = LinkedHashMap<String, VietMapWidgetParser.Field>()
        index(root, root, fields)
        val info = VietMapWidgetParser.parse(fields)
        val now = SystemClock.elapsedRealtime()
        if (now - lastDump > DUMP_EVERY_MS) {
            lastDump = now
            NavBus.lastVietMapWidget = VietMapWidgetParser.dump(fields)
        }
        if (info == null) {
            if (lastSummary != "none") {
                lastSummary = "none"
                NavBus.log("Widget VietMap: chưa thấy ô giới hạn/tốc độ (có thể sai widget)")
            }
            return
        }
        // VietMap tắt thì widget vẫn giữ số cũ: xe đang chạy mà widget không được cập nhật thì bỏ số đó.
        val moving = (info.speedKmh ?: 0) > 0 || (NavBus.speedKmh ?: 0) > 5
        if (moving && now - lastPush > STALE_MS) {
            NavBus.end(SourceMixer.VIETMAP_WIDGET)
            if (lastSummary != "stale") {
                lastSummary = "stale"
                NavBus.log("Widget VietMap: ngừng cập nhật, bỏ số cũ (VietMap Live còn chạy không?)")
            }
            return
        }
        if (info.limitKmh == null && info.alerts.isEmpty()) {
            NavBus.end(SourceMixer.VIETMAP_WIDGET)
        } else {
            NavBus.update(SourceMixer.VIETMAP_WIDGET, info, navigating = false)
        }
        val summary = "giới hạn=${info.limitKmh} tốc độ=${info.speedKmh} cảnh báo=" +
            info.alerts.joinToString { "${it.kind}${it.value?.let { v -> "($v)" } ?: ""}@${it.distanceM}m" }
        if (summary != lastSummary) {
            lastSummary = summary
            NavBus.log("Widget VietMap: $summary")
        }
    }

    private fun index(v: View, root: View, out: MutableMap<String, VietMapWidgetParser.Field>) {
        if (v.id != View.NO_ID) {
            val n = names.getOrPut(v.id) {
                try {
                    v.resources.getResourceEntryName(v.id)
                } catch (e: Exception) {
                    ""
                }
            }
            if (n.isNotEmpty()) {
                out[n] = VietMapWidgetParser.Field(
                    text = (v as? TextView)?.text?.toString(),
                    shown = shown(v, root),
                    iconKey = (v as? ImageView)?.let { iconKey(it) },
                )
            }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) index(v.getChildAt(i), root, out)
    }

    private fun shown(v: View, root: View): Boolean {
        var p: View? = v
        while (p != null) {
            if (p.visibility != View.VISIBLE) return false
            if (p === root) break
            p = p.parent as? View
        }
        return true
    }

    // Mỗi lần VietMap cập nhật là một Drawable mới; khoá yếu để không giữ lại mãi.
    private val iconCache = java.util.WeakHashMap<Any, String>()

    /** Dấu vân tay nhỏ của biểu tượng cảnh báo (8×8, đen trắng), để học dần biểu tượng nào là loại cảnh báo nào. */
    private fun iconKey(iv: ImageView): String? {
        val d = iv.drawable ?: return null
        iv.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { return "desc:$it" }
        return iconCache.getOrPut(d) {
            try {
                val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                val old = d.copyBounds()
                d.setBounds(0, 0, 8, 8)
                d.draw(c)
                d.bounds = old
                var bits = 0L
                var i = 0
                for (y in 0 until 8) for (x in 0 until 8) {
                    val px = bmp.getPixel(x, y)
                    val a = px ushr 24
                    val lum = ((px shr 16 and 255) + (px shr 8 and 255) + (px and 255)) / 3
                    if (a > 128 && lum < 160) bits = bits or (1L shl i)
                    i++
                }
                bmp.recycle()
                "ic:" + java.lang.Long.toHexString(bits)
            } catch (e: Exception) {
                "ic:?"
            }
        }
    }
}
