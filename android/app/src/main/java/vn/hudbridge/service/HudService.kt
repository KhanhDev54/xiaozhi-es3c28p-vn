package vn.hudbridge.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import vn.hudbridge.ble.HudBleClient
import vn.hudbridge.core.HlpEncoder
import vn.hudbridge.core.DistanceTracker
import vn.hudbridge.core.HudConfig
import vn.hudbridge.core.HudState
import vn.hudbridge.core.TripLog
import vn.hudbridge.core.TurnPicture
import vn.hudbridge.ui.MainActivity
import java.time.LocalDate
import kotlin.math.roundToInt

/** Dịch vụ chạy nền: giữ kết nối BLE với HUD, đọc GPS, gửi trạng thái 2 lần mỗi giây. */
class HudService : Service() {

    companion object {
        const val EXTRA_DEMO = "demo"
        private const val CHANNEL = "hud"
        private const val TICK_MS = 500L
        private const val PING_MS = 5000L
        private const val CLOCK_MS = 30 * 60_000L
        private const val TRIP_MS = 20_000L
        /** Gửi lại hình mũi tên, phòng khi HUD vừa khởi động lại hoặc bản tin trước bị rơi. */
        private const val PICTURE_MS = 60_000L
        /** Không thấy HUD lâu chừng này (thường là đã tắt xe) thì thôi đọc GPS, Waze Mod và bong bóng cho đỡ tốn pin. */
        private const val REST_AFTER_MS = 3 * 60_000L
        /** HUD tắt lâu hơn chừng này rồi mới có lại thì tính là chuyến đi mới. */
        private const val NEW_TRIP_AFTER_MS = 30 * 60_000L

        @Volatile var running = false
            private set

        /** Đang nghỉ vì không thấy HUD; vẫn tìm HUD và tự chạy tiếp khi nối lại. */
        @Volatile var resting = false
            private set

        /** Người dùng bấm Dừng giữa lúc đang dẫn đường: không tự bật lại cho tới khi lượt dẫn đường này kết thúc. */
        @Volatile var stoppedByUser = false

        fun start(ctx: Context, demo: Boolean) {
            stoppedByUser = false
            val i = Intent(ctx, HudService::class.java).putExtra(EXTRA_DEMO, demo)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            stoppedByUser = NavListenerService.navigating
            ctx.stopService(Intent(ctx, HudService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var ble: HudBleClient
    private var locationManager: LocationManager? = null
    private var lastFix: Location? = null
    private var lastPing = 0L
    private var demo: DemoRoute? = null
    private var wazeMod: WazeModClient? = null
    private var osm: OsmLimitProvider? = null
    private lateinit var config: HudConfig
    private val distance = DistanceTracker()
    private lateinit var trip: TripLog
    private var lastTripTick = 0L
    private var lastTripSend = 0L
    private var lastClock = 0L
    private var wasReady = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        trip = TripLog(Prefs.tripLog(this))
        ble = HudBleClient(
            this,
            onStatus = { s -> NavBus.bleStatus = s; NavBus.log("BLE: $s") },
            onLine = { line -> if (!config.onLine(line) && !line.contains("\"pong\"")) NavBus.log("HUD gửi: $line") },
        )
        config = HudConfig(send = { ble.sendInOrder(it) }, requestRefresh = ::sayHi)
        NavBus.hudConfig = config
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startAsForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Gọi lại khi đang chạy chỉ để xin lại quyền GPS chạy nền, không đổi chế độ mô phỏng.
        if (!running) {
            demo = if (intent?.getBooleanExtra(EXTRA_DEMO, false) == true) DemoRoute(Prefs.vehicle(this).demoSpeedKmh) else null
            running = true
            ble.start()
            lastReady = SystemClock.elapsedRealtime()
            startSources()
            main.post(tick)
            NavBus.log(if (demo != null) "Bắt đầu (chế độ mô phỏng)" else "Bắt đầu")
        } else {
            // Người dùng vừa mở app: chạy lại các nguồn, thử lại Waze Mod nếu vừa được cấp quyền.
            lastReady = SystemClock.elapsedRealtime()
            wake()
            wazeMod?.retry()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        Prefs.setTripLog(this, trip.save(LocalDate.now()))
        main.removeCallbacks(tick)
        stopSources()
        resting = false
        ble.stop()
        NavBus.hudConfig = null
        NavBus.hudReady = false
        NavBus.lastState = null
        NavBus.speedKmh = null
        NavBus.bleStatus = "Chưa chạy"
        NavBus.log("Đã dừng")
        super.onDestroy()
    }

    /**
     * Android 14+ ném lỗi nếu khai báo kiểu "location" khi app đang ở nền (tự bật lúc có dẫn đường, hoặc hệ
     * thống khởi động lại dịch vụ). Khi đó chạy với kiểu "connectedDevice"; GPS có lại khi mở app.
     */
    private fun startAsForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "HUD", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("HUD Bridge đang chạy")
            .setContentText("Đang gửi dẫn đường sang HUD")
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            val device = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            try {
                startForeground(1, n, device or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } catch (e: Exception) {
                NavBus.log("GPS chưa chạy nền được (${e.javaClass.simpleName}); mở app HUD Bridge một lần để có tốc độ")
                try {
                    startForeground(1, n, device)
                } catch (e2: Exception) {
                    NavBus.log("Không chạy nền được (${e2.javaClass.simpleName}); mở app và bấm Bắt đầu")
                    return false
                }
            }
        } else {
            startForeground(1, n)
        }
        return true
    }

    // ---------- Nguồn số liệu ----------

    private var lastReady = 0L
    private var restingSince = 0L

    private fun startSources() {
        startGps()
        if (Prefs.wazeModEnabled(this)) wazeMod = WazeModClient(this).also { it.start() }
        if (Prefs.osmLimits(this)) osm = OsmLimitProvider()
        VietMapWidget.start(this)
    }

    private fun stopSources() {
        locationManager?.removeUpdates(locationListener)
        lastFix = null
        wazeMod?.stop()
        wazeMod = null
        VietMapWidget.stop()
        osm?.shutdown()
        osm = null
    }

    private fun wake() {
        if (!resting) return
        resting = false
        if (SystemClock.elapsedRealtime() - restingSince > NEW_TRIP_AFTER_MS) trip.startNew()
        startSources()
        NavBus.log("Chạy lại GPS và các nguồn số liệu")
    }

    private fun restIfAlone(now: Long) {
        if (ble.ready) {
            lastReady = now
            wake()
        } else if (!resting && now - lastReady > REST_AFTER_MS) {
            resting = true
            restingSince = now
            stopSources()
            NavBus.log("Không thấy HUD ${REST_AFTER_MS / 60_000} phút: tạm nghỉ, nối lại HUD thì chạy tiếp")
        }
    }

    // ---------- GPS ----------

    // Phải cài đủ các hàm: Android 10 trở xuống không có bản mặc định, tắt GPS giữa chừng sẽ làm app văng.
    private val locationListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            lastFix = loc
            osm?.onLocation(loc)
        }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) = NavBus.log("GPS đang tắt")
        @Deprecated("API < 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    }

    @SuppressLint("MissingPermission")
    private fun startGps() {
        val lm = getSystemService(LocationManager::class.java)
        locationManager = lm
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 0f, locationListener, Looper.getMainLooper())
        } catch (e: Exception) {
            NavBus.log("Không bật được GPS: ${e.message}")
        }
    }

    /** Tốc độ km/h nếu có bản tin GPS trong 5 giây gần nhất. */
    private fun currentSpeedKmh(): Int? {
        val f = lastFix ?: return null
        val ageMs = (SystemClock.elapsedRealtimeNanos() - f.elapsedRealtimeNanos) / 1_000_000
        if (ageMs > 5000 || !f.hasSpeed()) return null
        // Đứng yên GPS vẫn nhảy 1-2 km/h.
        return (f.speed * 3.6f).roundToInt().let { if (it < 3) 0 else it }
    }

    // ---------- Vòng gửi ----------

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                sendOnce()
            } catch (e: Exception) {
                NavBus.log("Lỗi: ${e.message}")
            }
            main.postDelayed(this, TICK_MS)
        }
    }

    private fun sendOnce() {
        val now = SystemClock.elapsedRealtime()
        restIfAlone(now)
        val vehicle = Prefs.vehicle(this)
        val state: HudState = vehicle.apply(demo?.next(TICK_MS) ?: withOsm(buildState(now)), Prefs.maxKmh(this, vehicle))
            .copy(overToleranceKmh = Prefs.overspeedToleranceKmh(this))
        NavBus.speedKmh = state.speedKmh
        NavBus.lastState = state
        val today = LocalDate.now()
        if (demo == null && lastTripTick != 0L && currentSpeedKmh() != null) {
            trip.add(today, lastFix?.speed ?: 0f, (now - lastTripTick).coerceAtMost(3000) / 1000.0)
        }
        lastTripTick = now
        val tripDue = now - lastTripSend > TRIP_MS
        if (tripDue) {
            lastTripSend = now
            Prefs.setTripLog(this, trip.save(today))
        }
        val justConnected = ble.ready && !wasReady
        wasReady = ble.ready
        NavBus.hudReady = ble.ready
        if (!ble.ready) {
            config.reset()
            return
        }
        if (justConnected || now - lastClock > CLOCK_MS) {
            lastClock = now
            sayHi()
        }
        applyWantedLayout()
        if (justConnected || tripDue) ble.sendTrip(trip.message(today))
        if (now - lastPing > PING_MS) {
            lastPing = now
            ble.sendOther(HlpEncoder.ping())
        }
        val picture = state.picture
        if (picture != null && (justConnected || picture != sentPicture || now - lastPicture > PICTURE_MS)) {
            sentPicture = picture
            lastPicture = now
            ble.sendInOrder(picture.messages())
        }
        val line = HlpEncoder.state(state, now) // ts là uptime ms (32 bit), không phải giờ hệ thống
        NavBus.lastSentLine = line.trim()
        ble.sendState(line)
    }

    private var sentPicture: TurnPicture? = null
    private var lastPicture = 0L

    /** Gửi giờ cho HUD; HUD đáp lại bằng danh sách cài đặt hiện có. */
    private fun sayHi() {
        val t = System.currentTimeMillis()
        ble.sendOther(HlpEncoder.hi(t / 1000, java.util.TimeZone.getDefault().getOffset(t) / 60_000))
    }

    /** Đổi bố cục theo loại xe người dùng vừa chọn, một lần; sau đó họ vẫn tự đổi lại được. */
    private fun applyWantedLayout() {
        val wanted = Prefs.wantedLayout(this) ?: return
        if (config.settings.isEmpty() || config.saving) return
        config.change("layout", wanted) // firmware cũ không có bố cục này thì thôi
        Prefs.setWantedLayout(this, null)
    }

    /** Bổ sung giới hạn tốc độ / camera từ OSM khi nguồn dẫn đường không có. */
    private fun withOsm(s: HudState): HudState {
        val p = osm ?: return s
        val f = lastFix?.takeIf { currentSpeedKmh() != null } ?: return s
        return s.copy(
            limitKmh = s.limitKmh ?: p.limit(f),
            alerts = s.alerts.ifEmpty { p.cameras(f) },
        )
    }

    private fun buildState(now: Long): HudState {
        val picked = NavBus.mixer.pick(now)
        val info = picked.info
        val speed = currentSpeedKmh() ?: info?.speedKmh
        if (info == null) return HudState(nav = false, speedKmh = speed)
        if (!picked.navigating) {
            // Không có tuyến, nhưng nguồn (Waze Mod) vẫn có giới hạn tốc độ / cảnh báo.
            return HudState(nav = false, speedKmh = speed, limitKmh = info.limitKmh, alerts = info.alerts)
        }

        // App bản đồ chỉ cập nhật thông báo vài giây một lần; giữa hai lần thì
        // trừ dần khoảng cách theo tốc độ GPS để số trên HUD chạy mượt hơn.
        val dst = distance.next(info.distanceM, picked.at, now, if (currentSpeedKmh() != null) lastFix?.speed else null)
        return HudState(
            nav = true,
            speedKmh = speed,
            limitKmh = info.limitKmh,
            turn = info.turn,
            distanceM = dst,
            roundaboutExit = info.roundaboutExit,
            street = info.street,
            eta = info.eta,
            remainingMin = info.remainingMin,
            remainingM = info.remainingM,
            alerts = info.alerts,
            thenTurn = info.thenTurn,
            currentStreet = info.currentStreet,
            lanes = info.lanes,
            picture = info.picture,
        )
    }
}
