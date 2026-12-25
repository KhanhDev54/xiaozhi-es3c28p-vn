package vn.hudbridge.core

/**
 * Các ứng dụng bản đồ mà app đọc thông báo dẫn đường.
 *
 * [verified] = true: tên gói chắc chắn đúng; false: tên gói lấy từ dự án khác,
 * chưa tự kiểm chứng. Với mọi app, cách đọc chữ thông báo vẫn cần thử trên máy thật. Ứng dụng không
 * có trong danh sách vẫn đọc được nếu bật "Nhận mọi app dẫn đường" hoặc thêm
 * tên gói thủ công trong app.
 */
data class NavSource(val packageName: String, val label: String, val verified: Boolean)

object NavSources {
    const val GOOGLE_MAPS = "com.google.android.apps.maps"

    val KNOWN: List<NavSource> = listOf(
        NavSource(GOOGLE_MAPS, "Google Maps", true),
        NavSource("com.waze", "Waze", true),
        NavSource("vn.vietmap.vietmaplive", "VietMap Live", false),
        NavSource("com.vietmap.live", "VietMap Live", false),
        NavSource("vn.vietmap.live", "VietMap Live", false),
        NavSource("net.osmand", "OsmAnd", true),
        NavSource("net.osmand.plus", "OsmAnd+", true),
        NavSource("app.organicmaps", "Organic Maps", true),
        NavSource("com.here.app.maps", "HERE WeGo", true),
        NavSource("com.sygic.aura", "Sygic", true),
        NavSource("com.generalmagic.magicearth", "Magic Earth", false),
        NavSource("com.huawei.maps.app", "Petal Maps", false),
    )

    private val byPackage = KNOWN.associateBy { it.packageName }

    fun label(packageName: String): String = byPackage[packageName]?.label ?: packageName

    fun isKnown(packageName: String) = packageName in byPackage
}
