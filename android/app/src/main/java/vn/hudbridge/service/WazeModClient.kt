package vn.hudbridge.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.RemoteException
import vn.hudbridge.core.WazeModMapper

/**
 * Nhận dữ liệu dẫn đường từ API dữ liệu của Waze Mod trên Android
 * (giới hạn tốc độ, camera, cảnh báo, hướng rẽ).
 *
 * Giao thức Binder (descriptor, mã transact) theo dự án
 * phucdt1234/Vietnav-companion-app (MIT):
 *   service  action "com.wazemod.api.action.BIND", gói com.waze
 *   data     "com.wazemod.api.IWazeModData":   4 = đăng ký listener, 5 = huỷ
 *   listener "com.wazemod.api.IWazeModListener": 2 = có bản tin (Bundle), 3 = bị thu hồi quyền
 * Lần đầu Waze Mod cần người dùng đồng ý: mở [REQUEST_ACCESS_ACTION].
 *
 * Waze bản thường (trên Google Play) không có API này; khi đó app vẫn đọc thông
 * báo của Waze như các app khác nhưng thông tin ít hơn.
 */
class WazeModClient(private val context: Context) {

    companion object {
        const val WAZE_PACKAGE = "com.waze"
        const val BIND_ACTION = "com.wazemod.api.action.BIND"
        const val REQUEST_ACCESS_ACTION = "com.wazemod.api.action.REQUEST_ACCESS"
        private const val DESCRIPTOR = "com.wazemod.api.IWazeModData"
        private const val LISTENER_DESCRIPTOR = "com.wazemod.api.IWazeModListener"
        private const val TX_REGISTER = 4
        private const val TX_UNREGISTER = 5
        private const val TX_ON_UPDATE = 2
        private const val TX_ON_REVOKED = 3

        fun isInstalled(ctx: Context): Boolean =
            ctx.packageManager.resolveService(Intent(BIND_ACTION).setPackage(WAZE_PACKAGE), 0) != null
    }

    private val main = Handler(Looper.getMainLooper())
    private var remote: IBinder? = null
    private var bound = false

    private fun status(s: String) {
        NavBus.wazeModStatus = s
        NavBus.log("Waze Mod: $s")
    }

    private val listener = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                TX_ON_UPDATE -> {
                    try { data.enforceInterface(LISTENER_DESCRIPTOR) } catch (_: SecurityException) { return false }
                    data.readInt() // cờ "có giá trị" đứng trước Bundle
                    val b = data.readBundle(WazeModClient::class.java.classLoader) ?: return true
                    val snap = BundleSnapshot(b)
                    val info = WazeModMapper.toNavInfo(snap)
                    NavBus.update(vn.hudbridge.core.SourceMixer.WAZE_MOD, info, WazeModMapper.isNavigating(snap))
                    return true
                }
                TX_ON_REVOKED -> {
                    main.post { status("bị thu hồi quyền, mở lại Waze Mod để cấp") }
                    NavBus.end(vn.hudbridge.core.SourceMixer.WAZE_MOD)
                    return true
                }
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            remote = service
            register()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
            NavBus.end(vn.hudbridge.core.SourceMixer.WAZE_MOD)
            status("Waze đã tắt, chờ kết nối lại…")
        }
    }

    fun start() {
        if (bound) return
        val intent = Intent(BIND_ACTION).setPackage(WAZE_PACKAGE)
        if (context.packageManager.resolveService(intent, 0) == null) {
            status("không thấy Waze Mod (Waze thường vẫn đọc qua thông báo)")
            return
        }
        bound = try {
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            false
        }
        status(if (bound) "đang kết nối…" else "không kết nối được")
    }

    fun stop() {
        if (!bound) return
        transact(TX_UNREGISTER)
        runCatching { context.unbindService(connection) }
        bound = false
        remote = null
        NavBus.end(vn.hudbridge.core.SourceMixer.WAZE_MOD)
        status("đã tắt")
    }

    private fun register() {
        try {
            transact(TX_REGISTER, throwing = true)
            status("đang nhận dữ liệu (giới hạn tốc độ, camera)")
        } catch (_: SecurityException) {
            status("cần cấp quyền: bấm \"Cấp quyền Waze Mod\" trong app")
        } catch (e: RemoteException) {
            status("đăng ký lỗi: ${e.message}")
        }
    }

    private fun transact(code: Int, throwing: Boolean = false) {
        val binder = remote ?: return
        val req = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            req.writeInterfaceToken(DESCRIPTOR)
            req.writeStrongBinder(listener)
            binder.transact(code, req, reply, 0)
            reply.readException()
        } catch (e: Exception) {
            if (throwing) throw e
        } finally {
            req.recycle()
            reply.recycle()
        }
    }

    private class BundleSnapshot(private val b: Bundle) : WazeModMapper.Snapshot {
        override fun bool(key: String) = b.getBoolean(key, false)
        override fun int(key: String): Int? = if (b.containsKey(key)) b.getInt(key) else null
        override fun string(key: String): String? = b.getString(key)

        @Suppress("DEPRECATION")
        override fun alerts(): List<WazeModMapper.Snapshot> =
            b.getParcelableArray("alerts")?.filterIsInstance<Bundle>()?.map { BundleSnapshot(it) } ?: emptyList()
    }
}
