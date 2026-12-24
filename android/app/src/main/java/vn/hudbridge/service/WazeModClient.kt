package vn.hudbridge.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import vn.hudbridge.core.SourceMixer
import vn.hudbridge.core.WazeModMapper
import java.util.concurrent.Executors

/**
 * Nhận dẫn đường, giới hạn tốc độ và cảnh báo từ Data API của Waze Mod (V14 trở lên), theo tài liệu
 * https://wazemod.io.vn/tai-lieu/lien-ket-ung-dung. Tài liệu đánh số hàm từ 1; mã transact của Android = số đó + 1.
 * Người dùng phải cho phép một lần: mở [REQUEST_ACCESS_ACTION].
 *
 * Waze Mod chỉ gửi khi số liệu đổi, nên xe đứng yên thì im lặng: cứ [POLL_MS] hỏi lại một lần để biết nó còn chạy
 * và giữ số đang hiện. Cách làm học từ TomJerry Auto.
 *
 * Waze trên CH Play không có API này; khi đó app vẫn đọc thông báo của Waze nhưng thông tin ít hơn.
 *
 * Trạng thái của lớp này chỉ đổi trên luồng chính; lệnh gửi sang Waze Mod chạy ở luồng [io] để không làm đứng app.
 */
class WazeModClient(private val context: Context) {

    companion object {
        private const val BIND_ACTION = "com.wazemod.api.action.BIND"
        const val REQUEST_ACCESS_ACTION = "com.wazemod.api.action.REQUEST_ACCESS"
        private const val DESCRIPTOR = "com.wazemod.api.IWazeModData"
        private const val LISTENER_DESCRIPTOR = "com.wazemod.api.IWazeModListener"
        private const val TX_VERSION = 2
        private const val TX_SNAPSHOT = 3
        private const val TX_REGISTER = 4
        private const val TX_UNREGISTER = 5
        private const val TX_ON_UPDATE = 2
        private const val TX_ON_REVOKED = 3
        private const val POLL_MS = 3_000L
        /** Bản tin cũ hơn mức này thì coi như Waze Mod đã dừng. */
        private const val VALID_MS = 15_000L

        /** Các bản Waze Mod trên máy (bản thường, bản Dual…), tìm theo action như tài liệu yêu cầu. */
        fun hosts(ctx: Context): List<ServiceInfo> = try {
            ctx.packageManager.queryIntentServices(Intent(BIND_ACTION), 0).mapNotNull { it.serviceInfo }
        } catch (e: Exception) {
            emptyList()
        }

        /** Bản người dùng đã chọn, không có thì bản đầu tiên. */
        fun host(ctx: Context): ServiceInfo? {
            val all = hosts(ctx)
            return all.firstOrNull { it.packageName == Prefs.wazeModPackage(ctx) } ?: all.firstOrNull()
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var conn: Conn? = null
    private var running = false
    /** Chưa được phép hoặc bản quá cũ: thôi thử cho tới khi [retry]. */
    private var refused = false
    private var lastStatus = ""

    fun start() {
        running = true
        retry()
    }

    /** Thử lại sau khi người dùng vừa cấp quyền, cài hoặc đổi bản Waze Mod. */
    fun retry() {
        if (!running) return
        refused = false
        if (conn != null && conn?.packageName != host(context)?.packageName) disconnect()
        tick.run()
    }

    fun stop() {
        running = false
        main.removeCallbacks(tick)
        disconnect()
        io.shutdown() // lệnh huỷ đăng ký đã xếp hàng vẫn chạy nốt
        status("đã tắt")
    }

    private fun status(s: String) {
        NavBus.wazeModStatus = s
        if (s != lastStatus) NavBus.log("Waze Mod: $s")
        lastStatus = s
    }

    private val tick = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            if (!running || refused) return
            main.postDelayed(this, POLL_MS)
            val c = conn
            if (c == null) bind() else c.poll()
        }
    }

    private fun bind() {
        val host = host(context)
        if (host == null) {
            status("không thấy Waze Mod V14 trở lên (Waze thường vẫn đọc qua thông báo)")
            return
        }
        val c = Conn(host.packageName)
        conn = c
        val ok = try {
            context.bindService(
                Intent(BIND_ACTION).setComponent(ComponentName(host.packageName, host.name)), c, Context.BIND_AUTO_CREATE,
            )
        } catch (e: SecurityException) {
            false
        }
        if (ok) status("đang kết nối…") else {
            status("không kết nối được, sẽ thử lại")
            disconnect()
        }
    }

    private fun disconnect() {
        val c = conn ?: return
        conn = null
        c.close()
        NavBus.end(SourceMixer.WAZE_MOD)
    }

    private fun refuse(c: Conn, why: String) {
        if (conn !== c) return
        refused = true
        disconnect()
        status(why)
    }

    private fun onSnapshot(c: Conn, b: Bundle?) {
        if (conn !== c || b == null) return
        try {
            val snap = BundleSnapshot(b)
            val now = SystemClock.elapsedRealtime()
            val time = snap.long("timestamp") ?: now
            // Câu trả lời của lần hỏi có thể tới sau một bản tin mới hơn: bỏ, kẻo mất cảnh báo vừa hiện.
            if (now - time > VALID_MS || time < c.lastTime) return
            c.lastTime = minOf(time, now)
            NavBus.update(SourceMixer.WAZE_MOD, WazeModMapper.toNavInfo(snap), WazeModMapper.isNavigating(snap))
            status("đang nhận dữ liệu")
        } catch (e: Exception) {
            status("số liệu lạ, bỏ qua (${e.javaClass.simpleName})")
        }
    }

    private inner class Conn(val packageName: String) : ServiceConnection {
        /** Chỉ dùng trên luồng io. */
        private var remote: IBinder? = null
        private var polling = false
        /** Mốc của bản tin mới nhất đã nhận; chỉ dùng trên luồng chính. */
        var lastTime = 0L

        private val listener = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                when (code) {
                    TX_ON_UPDATE -> {
                        data.enforceInterface(LISTENER_DESCRIPTOR)
                        val b = readBundle(data)
                        main.post { onSnapshot(this@Conn, b) }
                        return true
                    }
                    TX_ON_REVOKED -> {
                        data.enforceInterface(LISTENER_DESCRIPTOR)
                        main.post { refuse(this@Conn, "đã bị thu hồi quyền, bấm \"Cấp quyền Waze Mod\" để cấp lại") }
                        return true
                    }
                }
                return super.onTransact(code, data, reply, flags)
            }
        }

        override fun onServiceConnected(name: ComponentName?, service: IBinder) = onIo {
            try {
                if (call(service, TX_VERSION) { it.readInt() } < 1) {
                    main.post { refuse(this, "bản quá cũ, cần V14 trở lên") }
                    return@onIo
                }
                val first = call(service, TX_SNAPSHOT) { readBundle(it) }
                call(service, TX_REGISTER, listener) {}
                remote = service
                main.post { onSnapshot(this, first) }
            } catch (e: SecurityException) {
                main.post { denied() }
            } catch (e: Exception) {
                // Bỏ kết nối hỏng, lượt sau kết nối lại từ đầu.
                main.post {
                    if (conn === this) {
                        disconnect()
                        status("lỗi khi kết nối (${e.javaClass.simpleName}), sẽ thử lại")
                    }
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // Giữ kết nối: Android tự gọi lại onServiceConnected khi Waze Mod chạy lại.
            onIo { remote = null }
            if (conn !== this) return
            NavBus.end(SourceMixer.WAZE_MOD)
            status("Waze Mod đã tắt, chờ chạy lại…")
        }

        /** Waze Mod vừa được cập nhật: kết nối này không dùng lại được, lượt sau kết nối mới. */
        override fun onBindingDied(name: ComponentName?) {
            if (conn === this) disconnect()
        }

        override fun onNullBinding(name: ComponentName?) = denied()

        private fun denied() = refuse(this, "chưa được phép, bấm \"Cấp quyền Waze Mod\" trong Cài đặt")

        fun poll() {
            if (polling) return
            polling = true
            onIo {
                var b: Bundle? = null
                var denied = false
                try {
                    b = remote?.let { r -> call(r, TX_SNAPSHOT) { readBundle(it) } }
                } catch (e: SecurityException) {
                    denied = true
                } catch (_: Exception) {
                    // Waze Mod vừa tắt: onServiceDisconnected sẽ lo
                }
                main.post {
                    polling = false
                    if (denied) denied() else onSnapshot(this, b)
                }
            }
        }

        fun close() {
            onIo {
                val r = remote ?: return@onIo
                remote = null
                runCatching { call(r, TX_UNREGISTER, listener) {} }
            }
            runCatching { context.unbindService(this) }
        }

        private fun onIo(block: () -> Unit) {
            if (!io.isShutdown) io.execute(block)
        }
    }

    private fun <T> call(binder: IBinder, code: Int, listener: IBinder? = null, read: (Parcel) -> T): T {
        val req = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            req.writeInterfaceToken(DESCRIPTOR)
            if (listener != null) req.writeStrongBinder(listener)
            if (!binder.transact(code, req, reply, 0)) throw IllegalStateException("Waze Mod không hiểu lệnh $code")
            reply.readException()
            return read(reply)
        } finally {
            req.recycle()
            reply.recycle()
        }
    }

    /** Bundle trong AIDL có một số đứng trước: 0 = null. */
    private fun readBundle(p: Parcel): Bundle? =
        if (p.readInt() == 0) null else p.readBundle(WazeModClient::class.java.classLoader)

    private class BundleSnapshot(private val b: Bundle) : WazeModMapper.Snapshot {
        override fun bool(key: String) = b.getBoolean(key, false)
        override fun int(key: String): Int? = if (b.containsKey(key)) b.getInt(key) else null
        override fun long(key: String): Long? = if (b.containsKey(key)) b.getLong(key) else null
        override fun string(key: String): String? = b.getString(key)

        @Suppress("DEPRECATION")
        override fun list(key: String): List<WazeModMapper.Snapshot> = when (val v = b.get(key)) {
            is Array<*> -> v.toList()
            is List<*> -> v
            else -> emptyList()
        }.filterIsInstance<Bundle>().map { BundleSnapshot(it) }
    }
}
