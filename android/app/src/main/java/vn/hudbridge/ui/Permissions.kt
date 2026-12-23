package vn.hudbridge.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import vn.hudbridge.service.NavListenerService

object Permissions {
    val runtime: Array<String>
        get() = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            // Android 12+ từ chối nếu xin vị trí chính xác mà không kèm vị trí gần đúng.
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()

    /** Từ chối quyền hiện thông báo thì app vẫn chạy được. */
    fun granted(ctx: Context) = runtime.filter { it != "android.permission.POST_NOTIFICATIONS" }
        .all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun notificationAccess(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(ctx, NavListenerService::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }
}
