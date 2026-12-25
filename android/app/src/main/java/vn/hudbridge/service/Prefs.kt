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
    /** Gói Waze Mod muốn dùng khi máy có nhiều bản; null = tự chọn. */
    fun wazeModPackage(ctx: Context): String? = sp(ctx).getString("waze_mod_pkg", null)
    fun setWazeModPackage(ctx: Context, v: String) = sp(ctx).edit().putString("waze_mod_pkg", v).apply()

    fun setWazeModEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("waze_mod", v).apply()

    /** Lấy giới hạn tốc độ / camera từ OpenStreetMap (gửi vị trí gần đúng tới máy chủ Overpass). */
    fun osmLimits(ctx: Context) = sp(ctx).getBoolean("osm_limits", false)
    fun setOsmLimits(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("osm_limits", v).apply()

    /** Chỉ báo vượt tốc khi vượt giới hạn quá số km/h này. */
    fun overspeedToleranceKmh(ctx: Context) = sp(ctx).getInt("over_tol", 3)
    fun setOverspeedToleranceKmh(ctx: Context, v: Int) = sp(ctx).edit().putInt("over_tol", v).apply()

    /** Chỗ rẽ mà chữ không nói rõ: vẽ nguyên hình của Google Maps lên HUD. */
    fun turnPicture(ctx: Context) = sp(ctx).getBoolean("turn_picture", true)
    fun setTurnPicture(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("turn_picture", v).apply()

    /** Tự bật gửi sang HUD khi một app bản đồ bắt đầu dẫn đường. */
    fun autoStart(ctx: Context) = sp(ctx).getBoolean("auto_start", true)
    fun setAutoStart(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("auto_start", v).apply()

    fun vehicle(ctx: Context) = vn.hudbridge.core.Vehicle.of(sp(ctx).getString("vehicle", null))
    fun setVehicle(ctx: Context, v: vn.hudbridge.core.Vehicle) = sp(ctx).edit().putString("vehicle", v.key).apply()

    /** Tốc độ tối đa người dùng tự đặt cho từng loại xe (0 = không đặt). */
    fun maxKmh(ctx: Context, v: vn.hudbridge.core.Vehicle) = sp(ctx).getInt("max_${v.key}", 0)
    fun setMaxKmh(ctx: Context, v: vn.hudbridge.core.Vehicle, kmh: Int) = sp(ctx).edit().putInt("max_${v.key}", kmh).apply()

    /** Bố cục HUD cần đổi theo loại xe vừa chọn, chờ tới khi nối được HUD (null = không có). */
    fun wantedLayout(ctx: Context) = sp(ctx).getString("wanted_layout", null)
    fun setWantedLayout(ctx: Context, v: String?) = sp(ctx).edit().putString("wanted_layout", v).apply()

    /** Quãng đường theo ngày (xem TripLog). */
    fun tripLog(ctx: Context) = sp(ctx).getString("trip_log", "") ?: ""
    fun setTripLog(ctx: Context, v: String) = sp(ctx).edit().putString("trip_log", v).apply()

    /** Đọc bong bóng VietMap bằng ảnh chụp màn hình; tắt cho tới khi người dùng tự bật. */
    fun bubbleEnabled(ctx: Context) = sp(ctx).getBoolean("vm_bubble", false)
    fun setBubbleEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("vm_bubble", v).apply()

    /** Mã widget VietMap Live đã gắn (0 = chưa gắn). */
    fun vietmapWidgetId(ctx: Context) = sp(ctx).getInt("vm_widget_id", 0)
    fun setVietmapWidgetId(ctx: Context, v: Int) = sp(ctx).edit().putInt("vm_widget_id", v).apply()
}
