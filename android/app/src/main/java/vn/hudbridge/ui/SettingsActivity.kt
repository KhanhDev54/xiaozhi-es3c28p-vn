package vn.hudbridge.ui

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import vn.hudbridge.R
import vn.hudbridge.core.HudSetting
import vn.hudbridge.core.NavSources
import vn.hudbridge.service.BubbleCapture
import vn.hudbridge.service.HudService
import vn.hudbridge.service.NavBus
import vn.hudbridge.service.Prefs
import vn.hudbridge.service.VietMapReaderService
import vn.hudbridge.service.VietMapWidget
import vn.hudbridge.service.WazeModClient

/** Mọi tuỳ chọn: cài đặt của chính HUD (đọc và ghi qua Bluetooth), tốc độ, nguồn dữ liệu, chẩn đoán. */
class SettingsActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var ui: Ui
    private lateinit var hudList: LinearLayout
    private lateinit var hudStatus: TextView
    private lateinit var sources: TextView
    private lateinit var vietmap: TextView
    private lateinit var raw: TextView
    private lateinit var log: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingWidgetId = savedInstanceState?.getInt("widget") ?: 0
        ui = Ui(this)
        val root = ui.screen()
        ui.add(root, ui.text("Cài đặt", 24f, bold = true), 4)

        val hud = ui.card(root, "Màn hình HUD")
        hudStatus = ui.text("", 14f, Ui.DIM)
        hud.addView(hudStatus)
        hudList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hud.addView(hudList)

        val vehicle = Prefs.vehicle(this)
        val speed = ui.card(root, "Tốc độ")
        ui.number(
            speed, "Tốc độ tối đa của mình (${vehicle.label.lowercase()}), km/h", "Để trống = theo biển báo",
            Prefs.maxKmh(this, vehicle).takeIf { it > 0 }?.toString() ?: "",
        ) { Prefs.setMaxKmh(this, vehicle, it.toIntOrNull()?.coerceIn(0, 200) ?: 0) }
        ui.number(
            speed, "Báo vượt tốc khi quá giới hạn bao nhiêu km/h", "Mặc định 3",
            Prefs.overspeedToleranceKmh(this).toString(),
        ) { Prefs.setOverspeedToleranceKmh(this, it.toIntOrNull()?.coerceIn(0, 30) ?: 3) }

        val vm = ui.card(root, "VietMap Live")
        vietmap = ui.text("", 14f, Ui.DIM)
        vm.addView(vietmap)
        ui.switch(
            vm, "Đọc bong bóng VietMap",
            "Dùng cho VietMap 3.4.4 trở lên, bản đã bỏ widget. Trong lúc gửi sang HUD, app chụp màn hình mỗi giây để đọc " +
                "bong bóng. Ảnh chỉ xử lý trong máy, không lưu, không gửi đi. Cần Android 11 và màn hình phải sáng.",
            Prefs.bubbleEnabled(this),
        ) {
            Prefs.setBubbleEnabled(this, it)
            if (it && !VietMapReaderService.connected) openAccessibility()
        }
        ui.add(vm, ui.button("Mở cài đặt Trợ năng") { openAccessibility() })
        // VietMap từ 3.4.4 không còn widget nào để gắn.
        if (VietMapWidget.providers(this).isNotEmpty()) {
            ui.add(vm, ui.button("Gắn widget Cảnh báo (VietMap bản cũ)") { pickVietMapWidget() })
        }

        val maps = ui.card(root, "App bản đồ")
        sources = ui.text("", 14f, Ui.DIM)
        maps.addView(sources)
        ui.switch(
            maps, "Nhận cả app dẫn đường khác", "Ví dụ Gofar, nếu app đó đánh dấu thông báo là dẫn đường.",
            Prefs.acceptAllNavApps(this),
        ) { Prefs.setAcceptAllNavApps(this, it) }
        ui.field(
            maps, "Thêm tên gói app, cách nhau dấu phẩy", "vd vn.gofar.app",
            Prefs.extraPackages(this).sorted().joinToString(", "),
        ) { text ->
            Prefs.setExtraPackages(this, text.split(',', ' ', '\n').map { it.trim() }.filter { it.contains('.') }.toSet())
        }
        ui.switch(maps, "Dùng Waze Mod nếu có cài", "Giới hạn tốc độ và camera. Áp dụng ở lần Bắt đầu sau.", Prefs.wazeModEnabled(this)) {
            Prefs.setWazeModEnabled(this, it)
        }
        ui.add(maps, ui.button("Cấp quyền Waze Mod") { requestWazeMod() })
        ui.switch(
            maps, "Bù dữ liệu từ OpenStreetMap",
            "Giới hạn tốc độ và camera khi app bản đồ không có. App sẽ gửi vị trí gần đúng tới máy chủ Overpass; " +
                "dữ liệu Việt Nam có thể thiếu. Áp dụng ở lần Bắt đầu sau.",
            Prefs.osmLimits(this),
        ) { Prefs.setOsmLimits(this, it) }
        ui.switch(
            maps, "Dùng hình Google Maps cho chỗ rẽ lạ",
            "Khi Google Maps không ghi rõ rẽ hướng nào, HUD hiện nguyên hình trên điện thoại. Tắt nếu hình trên HUD bị lạ. Cần firmware 1.3.0 trở lên.",
            Prefs.turnPicture(this),
        ) { Prefs.setTurnPicture(this, it) }
        ui.switch(maps, "Tự bật khi app bản đồ bắt đầu dẫn đường", null, Prefs.autoStart(this)) {
            Prefs.setAutoStart(this, it)
        }

        val debug = ui.card(root, "Khi HUD hiện sai")
        debug.addView(ui.text("Sao chép nhật ký rồi gửi cho người sửa app. Nhật ký có tên đường bạn vừa đi.", 14f, Ui.DIM))
        ui.add(debug, ui.button("Sao chép nhật ký") { copyDebug() })
        val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        ui.add(debug, ui.button("Xem nhật ký") {
            details.visibility = if (details.visibility == View.GONE) View.VISIBLE else View.GONE
        })
        raw = mono()
        log = mono()
        ui.add(details, ui.text("Thông báo dẫn đường gần nhất", 13f, Ui.DIM, bold = true))
        details.addView(raw)
        ui.add(details, ui.text("Nhật ký", 13f, Ui.DIM, bold = true))
        details.addView(log)
        debug.addView(details)
    }

    private fun mono() = ui.text("", 11f, Ui.DIM).apply {
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
    }

    override fun onResume() {
        super.onResume()
        // Vừa quay lại từ hộp cấp quyền Waze Mod: để dịch vụ kết nối lại ngay.
        if (HudService.running && Permissions.granted(this)) runCatching { HudService.start(this, false) }
        main.post(refresh)
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("widget", pendingWidgetId)
    }

    private val refresh = object : Runnable {
        override fun run() {
            renderHud()
            renderStatus()
            main.postDelayed(this, 1000)
        }
    }

    // ---- Cài đặt của HUD ----

    private var shown: List<HudSetting>? = null

    private fun renderHud() {
        val config = NavBus.hudConfig
        val settings = config?.settings ?: emptyList()
        hudStatus.text = when {
            settings.isEmpty() -> "Bấm Bắt đầu ở màn hình chính và chờ nối HUD để chỉnh tại đây."
            config?.error != null -> config.error
            else -> "Lưu trên HUD, giữ nguyên khi tắt nguồn."
        }
        if (settings == shown) return // đang kéo thanh trượt thì đừng dựng lại
        shown = settings
        hudList.removeAllViews()
        settings.forEach(::addSetting)
    }

    private fun change(setting: HudSetting, value: Any) {
        if (NavBus.hudConfig?.change(setting.id, value) != true) {
            Toast.makeText(this, "HUD đang bận hoặc mất kết nối, thử lại nhé", Toast.LENGTH_SHORT).show()
            shown = null // vẽ lại đúng giá trị thật
        }
    }

    private fun addSetting(s: HudSetting) {
        when (s.kind) {
            HudSetting.Kind.TOGGLE -> ui.switch(hudList, s.label, s.description, s.value as Boolean) { change(s, it) }
            HudSetting.Kind.SELECTION -> {
                val current = s.options.indexOfFirst { it.first == s.value }
                val name = s.options.getOrNull(current)?.second ?: s.value.toString()
                ui.add(hudList, ui.button("${s.label}: $name") {
                    AlertDialog.Builder(this).setTitle(s.label)
                        .setSingleChoiceItems(s.options.map { it.second }.toTypedArray(), current) { d, i ->
                            d.dismiss()
                            change(s, s.options[i].first)
                        }.show()
                })
            }
            HudSetting.Kind.NUMBER -> {
                val value = s.value as Int
                val label = ui.text("${s.label}: $value")
                ui.add(hudList, label, 12)
                ui.add(hudList, SeekBar(this).apply {
                    // Bước quá mịn thì khó kéo trúng: tối đa khoảng 40 nấc, và không lệch lưới của HUD.
                    val step = s.step * ((s.max - s.min) / s.step / 40 + 1).let { if (it > 1) 50 else 1 }
                    max = (s.max - s.min) / step
                    progress = (value - s.min) / step
                    contentDescription = s.label
                    minimumHeight = ui.dp(40)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                            if (fromUser) label.text = "${s.label}: ${s.min + p * step}"
                        }
                        override fun onStartTrackingTouch(bar: SeekBar) {}
                        override fun onStopTrackingTouch(bar: SeekBar) = change(s, s.min + bar.progress * step)
                    })
                }, 0)
                s.description?.let { hudList.addView(ui.text(it, 13f, Ui.DIM)) }
            }
        }
    }

    // ---- Trạng thái nguồn dữ liệu ----

    private fun renderStatus() {
        val installed = NavSources.KNOWN.filter { isInstalled(it.packageName) }.map { it.label }.distinct()
        sources.text = "Đã cài: ${installed.joinToString().ifEmpty { "không thấy app nào trong danh sách" }}\n" +
            "Waze Mod: ${NavBus.wazeModStatus}"
        val widget = if (!HudService.running && VietMapWidget.isBound(this)) "đã gắn, đọc khi bấm Bắt đầu" else VietMapWidget.status
        val bubble = when {
            !Prefs.bubbleEnabled(this) -> "đang tắt"
            !VietMapReaderService.connected -> "chờ bật Trợ năng"
            !HudService.running -> "đọc khi bấm Bắt đầu"
            else -> BubbleCapture.status
        }
        vietmap.text = "Bong bóng: $bubble\nTrợ năng: ${if (VietMapReaderService.connected) "đang bật" else "chưa bật"}" +
            if (VietMapWidget.providers(this).isEmpty()) "" else "\nWidget: $widget"
        raw.text = NavBus.lastRawNotification
        log.text = NavBus.logText()
    }

    private fun openAccessibility() {
        Toast.makeText(this, "Bật \"${getString(R.string.vietmap_reader_label)}\"", Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun isInstalled(pkg: String) = try {
        packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun requestWazeMod() {
        val hosts = WazeModClient.hosts(this)
        when (hosts.size) {
            0 -> Toast.makeText(this, "Chưa thấy Waze Mod V14 trở lên. Waze trên CH Play không dùng được.", Toast.LENGTH_LONG).show()
            1 -> askWazeMod(hosts[0].packageName)
            else -> AlertDialog.Builder(this)
                .setTitle("Dùng bản Waze Mod nào?")
                .setItems(hosts.map { "${it.applicationInfo.loadLabel(packageManager)} (${it.packageName})" }.toTypedArray()) { _, i ->
                    askWazeMod(hosts[i].packageName)
                }
                .show()
        }
    }

    private fun askWazeMod(pkg: String) {
        Prefs.setWazeModPackage(this, pkg)
        try {
            startActivity(Intent(WazeModClient.REQUEST_ACCESS_ACTION).setPackage(pkg))
        } catch (_: Exception) {
            Toast.makeText(this, "Không mở được hộp hỏi quyền. Mở Waze Mod một lần rồi thử lại.", Toast.LENGTH_LONG).show()
        }
    }

    private fun copyDebug() {
        val text = "== Thông báo ==\n${NavBus.lastRawNotification}\n\n== Gửi ==\n${NavBus.lastSentLine}\n\n" +
            "== Widget VietMap Live ==\n${NavBus.lastVietMapWidget}\n\n" +
            "== Màn hình VietMap Live ==\n${NavBus.lastVietMapTree}\n\n== Nhật ký ==\n${NavBus.logText()}"
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("hud", text))
        Toast.makeText(this, "Đã sao chép", Toast.LENGTH_SHORT).show()
    }

    // ---- Gắn widget VietMap Live (cách của bong bóng TomJerry Auto) ----

    private var pendingWidgetId = 0

    private fun pickVietMapWidget() {
        val list = VietMapWidget.providers(this)
        if (list.isEmpty()) {
            Toast.makeText(this, "Không thấy widget nào của VietMap. Hãy cài và mở VietMap Live trước.", Toast.LENGTH_LONG).show()
            return
        }
        // Widget "Cảnh báo" thường là cái cần chọn; nếu có nhiều thì cho người dùng chọn.
        if (list.size == 1) {
            bindWidget(list[0])
            return
        }
        val names = list.map { "${it.loadLabel(packageManager)} (${it.provider.shortClassName})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Chọn widget Cảnh báo của VietMap")
            .setItems(names) { _, i -> bindWidget(list[i]) }
            .show()
    }

    private fun bindWidget(info: android.appwidget.AppWidgetProviderInfo) {
        val host = VietMapWidget.host(this)
        val id = host.allocateAppWidgetId()
        pendingWidgetId = id
        if (AppWidgetManager.getInstance(this).bindAppWidgetIdIfAllowed(id, info.provider)) {
            configureWidget(id)
            return
        }
        try {
            startActivityForResult(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider),
                REQ_BIND,
            )
        } catch (e: ActivityNotFoundException) {
            host.deleteAppWidgetId(id)
            Toast.makeText(this, "Máy không cho gắn widget: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun configureWidget(id: Int) {
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
        if (info?.configure == null) {
            widgetDone(id)
            return
        }
        try {
            startActivityForResult(
                Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                    .setComponent(info.configure)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                REQ_CONFIGURE,
            )
        } catch (e: Exception) {
            widgetDone(id)
        }
    }

    private fun widgetDone(id: Int) {
        VietMapWidget.saveBound(this, id)
        Toast.makeText(this, "Đã gắn widget VietMap", Toast.LENGTH_SHORT).show()
        NavBus.log("Đã gắn widget VietMap (id $id)")
        if (HudService.running) VietMapWidget.start(this)
        renderStatus()
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val id = pendingWidgetId
        if (id <= 0) return
        when (requestCode) {
            REQ_BIND -> if (AppWidgetManager.getInstance(this).getAppWidgetInfo(id) != null) {
                configureWidget(id)
            } else {
                VietMapWidget.host(this).deleteAppWidgetId(id)
                Toast.makeText(this, "Chưa được phép gắn widget", Toast.LENGTH_LONG).show()
            }
            REQ_CONFIGURE -> widgetDone(id)
        }
    }

    private companion object {
        const val REQ_BIND = 41
        const val REQ_CONFIGURE = 42
    }
}
