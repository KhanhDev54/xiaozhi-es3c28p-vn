package vn.hudbridge.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import vn.hudbridge.service.HudService
import vn.hudbridge.core.NavSources
import vn.hudbridge.service.NavListenerService
import vn.hudbridge.service.Prefs
import vn.hudbridge.service.WazeModClient
import vn.hudbridge.service.NavBus
import vn.hudbridge.service.VietMapWidget
import android.appwidget.AppWidgetManager
import android.app.AlertDialog

class MainActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var raw: TextView
    private lateinit var log: TextView
    private lateinit var startStop: Button
    private lateinit var demo: CheckBox
    private lateinit var notifBtn: Button
    private lateinit var permBtn: Button
    private lateinit var sources: TextView

    private val runtimePermissions: Array<String>
        get() = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()

    /** Từ chối quyền hiện thông báo thì app vẫn chạy được. */
    private val requiredPermissions
        get() = runtimePermissions.filter { it != "android.permission.POST_NOTIFICATIONS" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingWidgetId = savedInstanceState?.getInt("widget") ?: 0
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun label(text: String) = TextView(this).apply {
            this.text = text
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, pad, 0, pad / 4)
        }
        fun mono() = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
        }

        notifBtn = Button(this).apply {
            text = "1. Cho phép đọc thông báo app bản đồ"
            setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        permBtn = Button(this).apply {
            text = "2. Cho phép Bluetooth và vị trí"
            setOnClickListener { requestPermissions(runtimePermissions, 1) }
        }
        demo = CheckBox(this).apply { text = "Chế độ mô phỏng (thử HUD không cần app bản đồ)" }
        sources = TextView(this)
        val acceptAll = CheckBox(this).apply {
            text = "Nhận cả app dẫn đường khác (vd Gofar) nếu app đó đánh dấu thông báo là dẫn đường"
            isChecked = Prefs.acceptAllNavApps(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setAcceptAllNavApps(this@MainActivity, v) }
        }
        val extraPkg = EditText(this).apply {
            hint = "Thêm tên gói app, cách nhau dấu phẩy (vd vn.gofar.app)"
            setText(Prefs.extraPackages(this@MainActivity).sorted().joinToString(", "))
        }
        val saveExtra = Button(this).apply {
            text = "Lưu danh sách app thêm"
            setOnClickListener {
                val set = extraPkg.text.split(',', ' ', '\n').map { it.trim() }.filter { it.contains('.') }.toSet()
                Prefs.setExtraPackages(this@MainActivity, set)
                Toast.makeText(this@MainActivity, "Đã lưu ${set.size} app", Toast.LENGTH_SHORT).show()
            }
        }
        val wazeMod = CheckBox(this).apply {
            text = "Dùng Waze Mod (giới hạn tốc độ, camera) nếu có cài"
            isChecked = Prefs.wazeModEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setWazeModEnabled(this@MainActivity, v) }
        }
        val maxSpeed = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        fun showMax() {
            val v = Prefs.maxKmh(this, Prefs.vehicle(this))
            maxSpeed.setText(if (v > 0) v.toString() else "")
        }
        val vehicleGroup = android.widget.RadioGroup(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (v in vn.hudbridge.core.Vehicle.entries) {
                addView(android.widget.RadioButton(this@MainActivity).apply { id = v.ordinal + 1; text = v.label })
            }
            check(Prefs.vehicle(this@MainActivity).ordinal + 1)
            setOnCheckedChangeListener { _, id ->
                vn.hudbridge.core.Vehicle.entries.getOrNull(id - 1)?.let { Prefs.setVehicle(this@MainActivity, it); showMax() }
            }
        }
        showMax()
        maxSpeed.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) =
                Prefs.setMaxKmh(this@MainActivity, Prefs.vehicle(this@MainActivity), e?.toString()?.toIntOrNull()?.coerceIn(0, 200) ?: 0)
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        val vietmapWidget = Button(this).apply {
            text = "Gắn widget Cảnh báo của VietMap Live (khuyên dùng)"
            setOnClickListener { pickVietMapWidget() }
        }
        val vietmapReader = Button(this).apply {
            text = "Bật đọc màn hình / bong bóng VietMap Live (Trợ năng)"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val osm = CheckBox(this).apply {
            text = "Lấy giới hạn tốc độ + camera từ OpenStreetMap khi app bản đồ không có (gửi vị trí gần đúng tới máy chủ Overpass; dữ liệu VN có thể thiếu)"
            isChecked = Prefs.osmLimits(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setOsmLimits(this@MainActivity, v) }
        }
        val autoStart = CheckBox(this).apply {
            text = "Tự bật gửi sang HUD khi app bản đồ bắt đầu dẫn đường"
            isChecked = Prefs.autoStart(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setAutoStart(this@MainActivity, v) }
        }
        val tolerance = EditText(this).apply {
            hint = "Báo vượt tốc khi quá giới hạn bao nhiêu km/h (mặc định 3)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(Prefs.overspeedToleranceKmh(this@MainActivity).toString())
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(e: android.text.Editable?) {
                    e?.toString()?.toIntOrNull()?.coerceIn(0, 30)?.let { Prefs.setOverspeedToleranceKmh(this@MainActivity, it) }
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        val wazeConsent = Button(this).apply {
            text = "Cấp quyền Waze Mod"
            setOnClickListener {
                try {
                    startActivity(Intent(WazeModClient.REQUEST_ACCESS_ACTION).setPackage(WazeModClient.WAZE_PACKAGE))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(this@MainActivity, "Máy chưa cài Waze Mod", Toast.LENGTH_LONG).show()
                }
            }
        }
        startStop = Button(this).apply { setOnClickListener { toggle() } }
        status = TextView(this).apply { textSize = 16f }
        raw = mono()
        log = mono()
        val copy = Button(this).apply {
            text = "Sao chép nhật ký (gửi cho người sửa app)"
            setOnClickListener { copyDebug() }
        }

        root.addView(notifBtn)
        root.addView(permBtn)
        root.addView(demo)
        root.addView(startStop)
        root.addView(status)
        root.addView(label("Loại xe"))
        root.addView(vehicleGroup)
        root.addView(TextView(this).apply { text = "Tốc độ tối đa của mình với loại xe này (km/h, để trống = theo biển báo)" })
        root.addView(maxSpeed)
        root.addView(label("App bản đồ"))
        root.addView(sources)
        root.addView(acceptAll)
        root.addView(extraPkg)
        root.addView(saveExtra)
        root.addView(wazeMod)
        root.addView(wazeConsent)
        root.addView(vietmapWidget)
        root.addView(vietmapReader)
        root.addView(label("Tuỳ chọn (áp dụng khi bấm Bắt đầu lại)"))
        root.addView(osm)
        root.addView(autoStart)
        root.addView(TextView(this).apply { text = "Ngưỡng vượt tốc (km/h)" })
        root.addView(tolerance)
        root.addView(label("Thông báo Google Maps gần nhất"))
        root.addView(raw)
        root.addView(label("Nhật ký"))
        root.addView(copy)
        root.addView(log)
        // Android 15 vẽ app tràn dưới thanh trạng thái, phải chừa lề.
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(root) })
    }

    override fun onResume() {
        super.onResume()
        // Dịch vụ tự bật lúc app ở nền có thể chưa được dùng GPS; mở app thì xin lại.
        if (HudService.running && hasRuntimePermissions()) runCatching { HudService.start(this, false) }
        main.post(refresh)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("widget", pendingWidgetId)
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    private val refresh = object : Runnable {
        override fun run() {
            render()
            main.postDelayed(this, 1000)
        }
    }

    private fun hasListenerAccess(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(this, NavListenerService::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun hasRuntimePermissions() =
        requiredPermissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun render() {
        val listener = hasListenerAccess()
        val perms = hasRuntimePermissions()
        notifBtn.text = (if (listener) "✓ " else "") + "1. Cho phép đọc thông báo app bản đồ"
        permBtn.text = (if (perms) "✓ " else "") + "2. Cho phép Bluetooth và vị trí"
        startStop.text = if (HudService.running) "Dừng" else "3. Bắt đầu gửi sang HUD"
        demo.isEnabled = !HudService.running
        status.text = buildString {
            appendLine("HUD: ${NavBus.bleStatus}")
            appendLine("Tốc độ GPS: ${NavBus.speedKmh?.let { "$it km/h" } ?: "chưa có"}")
            append("Đã gửi: ${NavBus.lastSentLine.ifEmpty { "-" }}")
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val active = NavBus.mixer.activeSources(now).map { if (it == vn.hudbridge.core.SourceMixer.WAZE_MOD) "Waze Mod" else NavSources.label(it) }
        sources.text = buildString {
            appendLine("Đang nhận: ${active.ifEmpty { listOf("chưa có") }.joinToString()}")
            appendLine("Waze Mod: ${NavBus.wazeModStatus}")
            appendLine("Widget VietMap Live: ${if (!HudService.running && VietMapWidget.isBound(this@MainActivity)) "đã gắn, đọc khi bấm Bắt đầu" else VietMapWidget.status}")
            appendLine("Đọc VietMap Live (Trợ năng): ${if (vn.hudbridge.service.VietMapReaderService.connected) "đang bật" else "chưa bật"}")
            append("Đã cài: ")
            val installed = NavSources.KNOWN.filter { isInstalled(it.packageName) }.map { it.label }.distinct()
            append(installed.ifEmpty { listOf("không thấy app bản đồ nào trong danh sách") }.joinToString())
        }
        raw.text = NavBus.lastRawNotification
        log.text = NavBus.logText()
    }

    private fun isInstalled(pkg: String) = try {
        packageManager.getPackageInfo(pkg, 0); true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun toggle() {
        if (HudService.running) {
            HudService.stop(this)
        } else {
            if (!hasRuntimePermissions()) {
                requestPermissions(runtimePermissions, 1)
                return
            }
            if (!demo.isChecked && !hasListenerAccess()) {
                Toast.makeText(this, "Cần cho phép đọc thông báo trước (bước 1)", Toast.LENGTH_LONG).show()
                return
            }
            HudService.start(this, demo.isChecked)
        }
        main.postDelayed({ render() }, 300)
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
        render()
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
