package vn.hudbridge.core

import org.json.JSONObject

/** Một mục cài đặt do HUD công bố (`cfg_item`). [value] là Int, String hoặc Boolean. */
data class HudSetting(
    val id: String,
    val kind: Kind,
    val label: String,
    val description: String?,
    val value: Any,
    val min: Int = 0,
    val max: Int = 100,
    val step: Int = 1,
    /** Giá trị gửi đi → chữ hiện cho người dùng. */
    val options: List<Pair<String, String>> = emptyList(),
) {
    enum class Kind { TOGGLE, SELECTION, NUMBER }
}

/**
 * Bản sao cài đặt của HUD trên điện thoại, theo giao dịch `cfg_*` của HLP/1.
 *
 * HUD là bên giữ giá trị thật: app đổi một mục thì gửi lại đủ mọi mục kèm số phiên bản đang biết.
 * HUD từ chối nếu phiên bản đã cũ (vừa chỉnh trên màn cảm ứng); khi đó app xin lại danh sách bằng `hi`
 * rồi thử lại đúng một lần.
 */
class HudConfig(
    private val send: (List<String>) -> Unit,
    private val requestRefresh: () -> Unit,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private companion object {
        /** HUD không trả lời trong chừng này thì coi như lượt đổi đã mất, cho đổi lại. */
        const val ACK_TIMEOUT_MS = 6_000L
    }

    private class Pending(val id: String, val value: Any, val since: Long, var retried: Boolean = false)

    private var staging: LinkedHashMap<String, HudSetting>? = null
    private var revision = 0L
    private var transaction = 0L
    private var pending: Pending? = null

    /** Danh sách đang có; rỗng khi chưa kết nối hoặc firmware không công bố. */
    @Volatile var settings: List<HudSetting> = emptyList()
        private set

    /** Lỗi của lần đổi gần nhất, null nếu không có. */
    @Volatile var error: String? = null
        private set

    val saving get() = pending?.let { nowMs() - it.since < ACK_TIMEOUT_MS } ?: false

    fun reset() {
        staging = null
        settings = emptyList()
        pending = null
        error = null
    }

    /** Trả false nếu chưa đổi được (chưa có danh sách, đang chờ lần đổi trước, hoặc HUD không có mục này). */
    fun change(id: String, value: Any): Boolean {
        val current = settings.firstOrNull { it.id == id } ?: return false
        if (saving) return false
        if (current.kind == HudSetting.Kind.SELECTION && current.options.none { it.first == value }) return false
        if (current.value == value) return true
        error = null
        pending = Pending(id, value, nowMs())
        submit()
        return true
    }

    /** Nhận một dòng từ HUD; true nếu là message cấu hình. */
    fun onLine(line: String): Boolean {
        if (!line.contains("\"cfg_")) return false
        val o = runCatching { JSONObject(line) }.getOrNull() ?: return false
        when (o.optString("t")) {
            "cfg_begin" -> {
                staging = LinkedHashMap()
                revision = o.optLong("rev")
            }
            "cfg_item" -> parse(o)?.let { staging?.put(it.id, it) }
            "cfg_end" -> {
                settings = staging?.values?.toList() ?: return true
                staging = null
                retryPending()
            }
            "cfg_ack" -> onAck(o)
            else -> return false
        }
        return true
    }

    private fun onAck(o: JSONObject) {
        val p = pending ?: return
        if (o.optLong("tx") != transaction) return
        if (o.optBoolean("ok")) {
            revision = o.optLong("rev", revision)
            settings = settings.map { if (it.id == p.id) it.copy(value = p.value) else it }
            pending = null
        } else if (!p.retried) {
            p.retried = true
            requestRefresh()
        } else {
            error = "HUD không nhận: ${o.optString("error")}"
            pending = null
            requestRefresh()
        }
    }

    private fun retryPending() {
        val p = pending ?: return
        if (p.retried) submit()
    }

    private fun submit() {
        val p = pending ?: return
        val tx = ++transaction
        val lines = ArrayList<String>()
        lines += JSONObject().put("v", 1).put("t", "cfg_set_begin").put("tx", tx)
            .put("rev", revision).put("count", settings.size).toString() + "\n"
        for (s in settings) {
            lines += JSONObject().put("v", 1).put("t", "cfg_set").put("tx", tx).put("id", s.id)
                .put("value", if (s.id == p.id) p.value else s.value).toString() + "\n"
        }
        lines += JSONObject().put("v", 1).put("t", "cfg_set_commit").put("tx", tx).toString() + "\n"
        send(lines)
    }

    private fun parse(o: JSONObject): HudSetting? {
        val id = o.optString("id").ifEmpty { return null }
        val label = o.optString("label", id)
        val description = o.optString("description").ifEmpty { null }
        return when (o.optString("kind")) {
            "toggle" -> HudSetting(id, HudSetting.Kind.TOGGLE, label, description, o.optBoolean("value"))
            "selection" -> {
                val list = o.optJSONArray("options") ?: return null
                val options = (0 until list.length()).mapNotNull { i ->
                    list.optJSONObject(i)?.let { it.optString("value") to it.optString("label") }
                }
                HudSetting(id, HudSetting.Kind.SELECTION, label, description, o.optString("value"), options = options)
            }
            "slider", "integer" -> HudSetting(
                id, HudSetting.Kind.NUMBER, label, description, o.optInt("value"),
                o.optInt("min"), o.optInt("max", 100), o.optInt("step", 1).coerceAtLeast(1),
            )
            else -> null
        }
    }
}
