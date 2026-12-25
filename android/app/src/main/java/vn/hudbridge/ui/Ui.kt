package vn.hudbridge.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Bộ thành phần giao diện dùng chung: nền tối, thẻ bo góc, nút to dễ bấm khi ở trên xe. */
class Ui(private val activity: Activity) {

    companion object {
        val BACKGROUND = Color.rgb(0x0E, 0x12, 0x17)
        val CARD = Color.rgb(0x1A, 0x20, 0x29)
        val CONTROL = Color.rgb(0x2A, 0x33, 0x40)
        val TEXT = Color.WHITE
        val DIM = Color.rgb(0xA3, 0xAD, 0xBA)
        val GREEN = Color.rgb(0x30, 0xD1, 0x58)
        val AMBER = Color.rgb(0xFF, 0xB3, 0x00)
        val RED = Color.rgb(0xFF, 0x6B, 0x61)
    }

    fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    /** Đặt nội dung cuộn được cho màn hình, trả về cột để thêm thẻ vào. */
    fun screen(): LinearLayout {
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true // giữ tiêu điểm, đừng để ô nhập đầu tiên bật bàn phím
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        activity.setContentView(ScrollView(activity).apply {
            setBackgroundColor(BACKGROUND)
            fitsSystemWindows = true // Android 15 vẽ app tràn dưới thanh trạng thái
            isFillViewport = true
            addView(column)
        })
        return column
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    fun card(parent: LinearLayout, title: String? = null): LinearLayout {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(CARD, 16)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        if (title != null) {
            card.addView(text(title, 13f, DIM, bold = true).apply { setPadding(0, 0, 0, dp(6)) })
        }
        parent.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        return card
    }

    fun text(value: String, size: Float = 15f, color: Int = TEXT, bold: Boolean = false) =
        TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun button(label: String, primary: Boolean = false, onClick: () -> Unit) = text(label, 16f).apply {
        gravity = Gravity.CENTER
        minHeight = dp(if (primary) 60 else 48)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        paint(this, if (primary) GREEN else CONTROL)
        if (primary) {
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
        }
    }

    /** Đổi màu nền nút; chữ tự chọn đen hoặc trắng cho dễ đọc. */
    fun paint(button: TextView, color: Int) {
        button.background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), rounded(color, 12), null)
        val light = Color.red(color) * 3 + Color.green(color) * 6 + Color.blue(color) > 1100
        button.setTextColor(if (light) Color.BLACK else TEXT)
    }

    fun add(parent: LinearLayout, view: View, top: Int = 8) {
        parent.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })
    }

    /** Hàng nút chia đều bề ngang. */
    fun row(parent: LinearLayout, views: List<View>, top: Int = 8) {
        val row = LinearLayout(activity)
        views.forEachIndexed { i, v ->
            row.addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        add(parent, row, top)
    }

    fun switch(parent: LinearLayout, label: String, hint: String?, value: Boolean, onChange: (Boolean) -> Unit): Switch {
        val s = Switch(activity).apply {
            text = label
            textSize = 15f
            setTextColor(TEXT)
            isChecked = value
            minHeight = dp(48)
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }
        add(parent, s, 4)
        if (hint != null) parent.addView(text(hint, 13f, DIM))
        return s
    }

    fun number(parent: LinearLayout, label: String, hint: String, value: String, onChange: (String) -> Unit): EditText =
        field(parent, label, hint, value, onChange).apply { inputType = InputType.TYPE_CLASS_NUMBER }

    fun field(parent: LinearLayout, label: String, hint: String, value: String, onChange: (String) -> Unit): EditText {
        add(parent, text(label), 10)
        val edit = EditText(activity).apply {
            this.hint = hint
            textSize = 15f
            setTextColor(TEXT)
            setHintTextColor(DIM)
            setText(value)
            contentDescription = label
            minHeight = dp(48)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(e: Editable?) = onChange(e?.toString() ?: "")
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        add(parent, edit, 0)
        return edit
    }
}
