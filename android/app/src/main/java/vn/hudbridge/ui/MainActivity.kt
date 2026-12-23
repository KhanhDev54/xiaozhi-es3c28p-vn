package vn.hudbridge.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import vn.hudbridge.core.NavSources
import vn.hudbridge.core.SourceMixer
import vn.hudbridge.core.TurnText
import vn.hudbridge.core.Vehicle
import vn.hudbridge.service.HudService
import vn.hudbridge.service.NavBus
import vn.hudbridge.service.Prefs

/** Màn hình chính: trạng thái HUD, chọn loại xe, bật tắt. Mọi thứ còn lại nằm trong [SettingsActivity]. */
class MainActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var ui: Ui
    private lateinit var status: TextView
    private lateinit var speed: TextView
    private lateinit var limit: TextView
    private lateinit var next: TextView
    private lateinit var source: TextView
    private lateinit var setup: LinearLayout
    private lateinit var notifBtn: TextView
    private lateinit var notifHint: TextView
    private lateinit var permBtn: TextView
    private lateinit var startStop: TextView
    private lateinit var demo: TextView
    private lateinit var vehicles: Map<Vehicle, TextView>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this)
        val root = ui.screen()

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(ui.text("HUD Bridge", 24f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(ui.button("Cài đặt") { startActivity(Intent(this, SettingsActivity::class.java)) })
        ui.add(root, header, 0)

        val now = ui.card(root)
        status = ui.text("", 15f, Ui.DIM)
        now.addView(status)
        val speedRow = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        speed = ui.text("", 56f, bold = true)
        limit = ui.text("", 16f, Ui.DIM).apply { setPadding(ui.dp(10), 0, 0, ui.dp(12)) }
        speedRow.addView(speed)
        speedRow.addView(limit)
        ui.add(now, speedRow, 4)
        next = ui.text("", 18f)
        now.addView(next)
        source = ui.text("", 13f, Ui.DIM)
        ui.add(now, source, 6)

        setup = ui.card(root, "Cần làm trước khi dùng")
        notifBtn = ui.button("Cho phép đọc thông báo app bản đồ") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        ui.add(setup, notifBtn)
        notifHint = ui.text(
            "Nếu nút bật bị mờ: Cài đặt › Ứng dụng › HUD Bridge › ⋮ › Cho phép cài đặt bị hạn chế.", 13f, Ui.DIM,
        )
        ui.add(setup, notifHint, 4)
        permBtn = ui.button("Cho phép Bluetooth và vị trí") { requestPermissions(Permissions.runtime, 1) }
        ui.add(setup, permBtn)

        val vehicleCard = ui.card(root, "Loại xe")
        vehicles = Vehicle.entries.associateWith { v -> ui.button(v.label) { chooseVehicle(v) } }
        ui.row(vehicleCard, vehicles.values.toList(), 0)

        startStop = ui.button("", primary = true) { toggle(demoMode = false) }
        ui.add(root, startStop, 16)
        demo = ui.button("Chạy thử tuyến giả lập") { toggle(demoMode = true) }
        ui.add(root, demo)
    }

    override fun onResume() {
        super.onResume()
        // Dịch vụ tự bật lúc app ở nền có thể chưa được dùng GPS; mở app thì xin lại.
        if (HudService.running && Permissions.granted(this)) runCatching { HudService.start(this, false) }
        main.post(refresh)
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

    private fun chooseVehicle(v: Vehicle) {
        if (v != Prefs.vehicle(this)) {
            Prefs.setVehicle(this, v)
            Prefs.setWantedLayout(this, v.hudLayout)
        }
        render()
    }

    private fun render() {
        val running = HudService.running
        status.text = "● " + if (running) NavBus.bleStatus else "Chưa chạy"
        status.setTextColor(if (NavBus.hudReady) Ui.GREEN else if (running) Ui.AMBER else Ui.DIM)

        val state = NavBus.lastState
        speed.text = state?.speedKmh?.toString() ?: "--"
        speed.setTextColor(
            if (state?.speedKmh != null && state.limitKmh != null &&
                state.speedKmh > state.limitKmh + state.overToleranceKmh
            ) Ui.RED else Ui.TEXT,
        )
        limit.text = "km/h" + (state?.limitKmh?.let { " · giới hạn $it" } ?: "")
        next.text = state?.let { TurnText.describe(it) }
            ?: if (running) "Mở app bản đồ và chọn đường đi" else "Bấm Bắt đầu, rồi mở app bản đồ"
        val active = NavBus.mixer.activeSources(SystemClock.elapsedRealtime())
            .map { if (it == SourceMixer.WAZE_MOD) "Waze Mod" else NavSources.label(it) }
        source.text = "Nguồn: " + active.joinToString().ifEmpty { "chưa có" }

        val listener = Permissions.notificationAccess(this)
        val perms = Permissions.granted(this)
        setup.visibility = if (listener && perms) View.GONE else View.VISIBLE
        notifBtn.visibility = if (listener) View.GONE else View.VISIBLE
        notifHint.visibility = notifBtn.visibility
        permBtn.visibility = if (perms) View.GONE else View.VISIBLE

        val current = Prefs.vehicle(this)
        for ((v, b) in vehicles) {
            ui.paint(b, if (v == current) Ui.GREEN else Ui.CONTROL)
            b.isSelected = v == current
        }
        startStop.text = if (running) "Dừng" else "Bắt đầu"
        ui.paint(startStop, if (running) Ui.CONTROL else Ui.GREEN)
        demo.visibility = if (running) View.GONE else View.VISIBLE
    }

    private fun toggle(demoMode: Boolean) {
        if (HudService.running) {
            HudService.stop(this)
        } else {
            if (!Permissions.granted(this)) {
                requestPermissions(Permissions.runtime, 1)
                return
            }
            if (!demoMode && !Permissions.notificationAccess(this)) {
                Toast.makeText(this, "Cần cho phép đọc thông báo trước", Toast.LENGTH_LONG).show()
                return
            }
            HudService.start(this, demoMode)
        }
        main.postDelayed({ render() }, 300)
    }
}
