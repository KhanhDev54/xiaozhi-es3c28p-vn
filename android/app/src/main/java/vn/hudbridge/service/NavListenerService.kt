package vn.hudbridge.service

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import vn.hudbridge.core.IconClassifier
import vn.hudbridge.core.NavInfo
import vn.hudbridge.core.NavSources
import vn.hudbridge.core.NavTextParser
import vn.hudbridge.core.Turn
import vn.hudbridge.core.TurnPicture

/**
 * Đọc thông báo dẫn đường của các app bản đồ (Google Maps, Waze, VietMap,
 * OsmAnd, Organic Maps, HERE, Sygic… và mọi app có thông báo loại dẫn đường).
 *
 * Ý tưởng đọc giao diện thông báo (RemoteViews) khi phần chữ trong extras trống
 * lấy từ dự án maisonsmd/esp32-google-maps (giấy phép MIT).
 */
class NavListenerService : NotificationListenerService() {

    companion object {
        /**
         * Gói → khoá của thông báo đang chỉ đường; một app có thể có thêm thông báo khác (chia sẻ vị trí, đang
         * chạy…). Chỉ dùng trên luồng chính.
         */
        private val navKeys = HashMap<String, String>()

        val navigating get() = navKeys.isNotEmpty()
    }

    override fun onListenerConnected() {
        NavBus.log("Đã được cấp quyền đọc thông báo")
        navKeys.clear()
        NavBus.mixer.endNotificationSources()
        runCatching { activeNotifications }.getOrNull()?.filter { accepts(it) }?.forEach { handle(it) }
    }

    override fun onListenerDisconnected() {
        navKeys.clear()
        NavBus.mixer.endNotificationSources()
        NavBus.log("Mất quyền đọc thông báo, đang xin kết nối lại")
        runCatching { requestRebind(android.content.ComponentName(this, NavListenerService::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Thông báo đang chỉ đường đổi thành thông báo thường (vd "Đã đến nơi"): lượt dẫn đường đã xong.
        if (accepts(sbn)) handle(sbn) else endIfNavigating(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        endIfNavigating(sbn)
    }

    private fun endIfNavigating(sbn: StatusBarNotification) {
        if (navKeys[sbn.packageName] != sbn.key) return
        navKeys.remove(sbn.packageName)
        HudService.stoppedByUser = false
        NavBus.end(sbn.packageName)
        NavBus.log("${NavSources.label(sbn.packageName)} kết thúc dẫn đường")
    }

    private fun isNavLike(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return false
        return n.category == Notification.CATEGORY_NAVIGATION || sbn.isOngoing ||
            (n.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
    }

    private fun accepts(sbn: StatusBarNotification): Boolean {
        val pkg = sbn.packageName ?: return false
        if (pkg == packageName) return false
        val n = sbn.notification
        return when {
            NavSources.isKnown(pkg) || pkg in Prefs.extraPackages(this) -> isNavLike(sbn)
            // App lạ: chỉ nhận khi app tự đánh dấu thông báo là "dẫn đường".
            Prefs.acceptAllNavApps(this) -> n.category == Notification.CATEGORY_NAVIGATION
            else -> false
        }
    }

    private fun handle(sbn: StatusBarNotification) {
        try {
            val n = sbn.notification
            val ex = n.extras
            var title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            var text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString()
            var sub = ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
            var icon: Bitmap? = n.getLargeIcon()?.loadDrawable(this)?.let { toBitmap(it) }

            if (title.isNullOrBlank() && text.isNullOrBlank()) {
                val views = readRemoteViews(sbn)
                title = views["title"] ?: title
                text = views["text"] ?: text
                sub = views["header_text"] ?: sub
            }
            if (icon == null) icon = readRemoteIcon(sbn)

            val source = NavSources.label(sbn.packageName)
            var info = NavTextParser.parse(title, text, sub).copy(source = source)
            var turnSource = "chữ"
            // Chỉ đoán hướng từ hình khi có khoảng cách: biểu tượng của thông báo khác không phải mũi tên rẽ.
            if (info.turn == Turn.NONE && info.distanceM != null && !info.rerouting && icon != null) {
                // Chữ không nói rõ rẽ kiểu gì thì để HUD vẽ nguyên hình, chắc hơn đoán. Rẽ kiểu quen thuộc thì
                // HUD tự vẽ, rõ hơn. Chỉ Google Maps: hình của app khác có thể là biểu tượng app.
                val picture = if (sbn.packageName == NavSources.GOOGLE_MAPS && Prefs.turnPicture(this)) turnPicture(icon) else null
                info = info.copy(turn = classifyIcon(icon), picture = picture)
                turnSource = "hình mũi tên"
            }
            // Thông báo không có chữ chỉ đường nào (vd "Waze đang chạy") thì không coi là đang dẫn đường.
            val navigating = info.turn != Turn.NONE || info.distanceM != null || info.rerouting
            val navKey = navKeys[sbn.packageName]
            if (navigating) {
                navKeys[sbn.packageName] = sbn.key
                NavBus.update(sbn.packageName, info, true)
            } else if (navKey == null || navKey == sbn.key) {
                // Thông báo phụ của cùng app không được ghi đè chỉ đường đang có.
                navKeys.remove(sbn.packageName)
                NavBus.update(sbn.packageName, info, false)
            }
            if (navigating) maybeAutoStart()

            NavBus.lastRawNotification = buildString {
                appendLine("app     = $source (${sbn.packageName})")
                appendLine("loại    = ${n.category} ongoing=${sbn.isOngoing}")
                appendLine("title   = $title")
                appendLine("text    = $text")
                appendLine("subText = $sub")
                appendLine("icon    = ${icon?.let { "${it.width}x${it.height}" } ?: "không có"}")
                appendLine("hình    = ${info.picture?.data ?: "không gửi"}")
                appendLine("extras  = ${ex.keySet().sorted().joinToString()}")
                append("=> ${describe(info)} (hướng theo $turnSource, dẫn đường=$navigating)")
            }
        } catch (e: Exception) {
            NavBus.log("Lỗi đọc thông báo ${sbn.packageName}: ${e.message}")
        }
    }

    /**
     * Tự bật dịch vụ gửi HUD khi có dẫn đường (ý tưởng từ Garminuino / RideLink:
     * không phải mở app mỗi lần lên xe). Android 12+ có thể chặn bật dịch vụ nền
     * từ đây; khi đó ghi nhật ký và người dùng bấm Bắt đầu trong app.
     */
    private fun maybeAutoStart() {
        if (HudService.running || HudService.stoppedByUser || !Prefs.autoStart(this)) return
        val needed = buildList {
            add(android.Manifest.permission.ACCESS_FINE_LOCATION)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                add(android.Manifest.permission.BLUETOOTH_SCAN)
                add(android.Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
        if (needed.any { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastAutoStartTry < 30_000) return
        lastAutoStartTry = now
        try {
            HudService.start(this, demo = false)
            NavBus.log("Tự bật gửi sang HUD vì có dẫn đường")
        } catch (e: Exception) {
            NavBus.log("Không tự bật được (${e.javaClass.simpleName}); mở app và bấm Bắt đầu")
        }
    }

    private var lastAutoStartTry = 0L

    private fun describe(i: NavInfo) =
        "rẽ=${i.turn} còn=${i.distanceM}m đường=${i.street} đến=${i.eta} " +
            "thời gian=${i.remainingMin}p quãng=${i.remainingM}m lốiRa=${i.roundaboutExit}"

    /** Bitmap HARDWARE không cho đọc điểm ảnh. */
    private fun readable(bmp: Bitmap): Bitmap? =
        if (bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.ARGB_8888, false) else bmp

    private fun turnPicture(bmp: Bitmap): TurnPicture? {
        val soft = readable(bmp) ?: return null
        val px = IntArray(soft.width * soft.height)
        soft.getPixels(px, 0, soft.width, 0, 0, soft.width, soft.height)
        for (i in px.indices) px[i] = px[i] ushr 24
        return TurnPicture.from(px, soft.width, soft.height)
    }

    private fun classifyIcon(bmp: Bitmap): Turn {
        val size = 48
        val soft = readable(bmp) ?: return Turn.NONE
        val scaled = Bitmap.createScaledBitmap(soft, size, size, true)
        val px = IntArray(size * size)
        scaled.getPixels(px, 0, size, 0, 0, size, size)
        val opaque = BooleanArray(px.size) { (px[it] ushr 24) > 100 }
        return IconClassifier.classify(opaque, size, size)
    }

    // ----- Đọc giao diện thông báo khi extras trống -----

    private fun inflate(sbn: StatusBarNotification): Pair<Context, ViewGroup>? {
        val mapsCtx = createPackageContext(sbn.packageName, Context.CONTEXT_IGNORE_SECURITY)
        val builder = Notification.Builder.recoverBuilder(this, sbn.notification)
        val rv = builder.createBigContentView() ?: builder.createContentView() ?: return null
        val inflater = mapsCtx.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        val group = inflater.inflate(rv.layoutId, null) as? ViewGroup ?: return null
        rv.reapply(mapsCtx, group)
        return mapsCtx to group
    }

    private fun readRemoteViews(sbn: StatusBarNotification): Map<String, String> {
        val out = HashMap<String, String>()
        try {
            val (ctx, group) = inflate(sbn) ?: return out
            walk(group) { v ->
                if (v is TextView && v.id > 0) {
                    val name = runCatching { ctx.resources.getResourceEntryName(v.id) }.getOrNull()
                    if (name != null && !v.text.isNullOrBlank()) out[name] = v.text.toString()
                }
            }
        } catch (e: Exception) {
            NavBus.log("Không đọc được giao diện thông báo: ${e.message}")
        }
        return out
    }

    private fun readRemoteIcon(sbn: StatusBarNotification): Bitmap? = try {
        val (ctx, group) = inflate(sbn) ?: null to null
        var found: Bitmap? = null
        if (ctx != null && group != null) walk(group) { v ->
            if (found == null && v is ImageView && v.id > 0) {
                val name = runCatching { ctx.resources.getResourceEntryName(v.id) }.getOrNull()
                if (name == "right_icon" || name == "icon") found = v.drawable?.let { toBitmap(it) }
            }
        }
        found
    } catch (e: Exception) {
        null
    }

    private fun walk(v: View, f: (View) -> Unit) {
        f(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), f)
    }

    private fun toBitmap(d: Drawable): Bitmap? {
        if (d is BitmapDrawable) return d.bitmap
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: return null
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: return null
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        d.setBounds(0, 0, w, h)
        d.draw(c)
        return b
    }
}
