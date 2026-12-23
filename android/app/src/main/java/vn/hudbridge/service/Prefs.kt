package vn.hudbridge.service

import android.content.Context

/** Cài đặt người dùng. */
object Prefs {
    private const val FILE = "hud"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Nhận thông báo từ mọi app có thông báo loại "dẫn đường", kể cả app không có trong danh sách. */
    fun acceptAllNavApps(ctx: Context) = sp(ctx).getBoolean("accept_all", true)
    fun setAcceptAllNavApps(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("accept_all", v).apply()

    /** Tên gói thêm tay, vd app Gofar. */
    fun extraPackages(ctx: Context): Set<String> = sp(ctx).getStringSet("extra_pkgs", emptySet()) ?: emptySet()
    fun setExtraPackages(ctx: Context, v: Set<String>) = sp(ctx).edit().putStringSet("extra_pkgs", v).apply()

    fun wazeModEnabled(ctx: Context) = sp(ctx).getBoolean("waze_mod", true)
    fun setWazeModEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("waze_mod", v).apply()
}
