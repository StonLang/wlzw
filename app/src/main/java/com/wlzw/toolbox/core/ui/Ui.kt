package com.wlzw.toolbox.core.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.wlzw.toolbox.R

/* ------------------------------------------------------------------ */
/* 基础扩展                                                            */
/* ------------------------------------------------------------------ */

fun Context.dp(value: Number): Int = (value.toFloat() * resources.displayMetrics.density + 0.5f).toInt()

fun Context.color(resId: Int): Int = ContextCompat.getColor(this, resId)

fun LinearLayout.add(view: View, bottomDp: Int = 0, topDp: Int = 0) {
    val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    params.bottomMargin = context.dp(bottomDp)
    params.topMargin = context.dp(topDp)
    addView(view, params)
}

fun View.marginBottom(dp: Int): View {
    (layoutParams as? ViewGroup.MarginLayoutParams)?.let {
        it.bottomMargin = (dp * resources.displayMetrics.density).toInt()
        layoutParams = it
    }
    return this
}

/* ------------------------------------------------------------------ */
/* 输入控件扩展                                                        */
/* ------------------------------------------------------------------ */

val TextInputLayout.value: String
    get() = editText?.text?.toString()?.trim().orEmpty()

fun TextInputLayout.setValue(text: String) {
    editText?.setText(text)
}

fun TextInputLayout.numberOrNull(): Double? = value.toDoubleOrNull()

fun TextInputLayout.onChanged(action: (String) -> Unit) {
    editText?.doAfterTextChanged { action(it?.toString().orEmpty()) }
}

/* ------------------------------------------------------------------ */
/* 声明式视图工厂：各工具统一用它搭界面，保证风格一致                    */
/* ------------------------------------------------------------------ */

object Ui {

    fun column(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    fun row(ctx: Context, gravity: Int = android.view.Gravity.CENTER_VERTICAL): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity
        }

    fun card(ctx: Context, content: View, paddingDp: Int = 16): MaterialCardView {
        val card = MaterialCardView(ctx).apply {
            radius = ctx.dp(14).toFloat()
            cardElevation = 0f
            strokeWidth = ctx.dp(1)
            strokeColor = ctx.color(R.color.line)
            setCardBackgroundColor(ctx.color(R.color.card_bg))
            setContentPadding(ctx.dp(paddingDp), ctx.dp(paddingDp), ctx.dp(paddingDp), ctx.dp(paddingDp))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        card.addView(
            content,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        return card
    }

    /** 带小标题的卡片区块。 */
    fun section(ctx: Context, title: String?, content: View, paddingDp: Int = 16): MaterialCardView {
        val col = column(ctx)
        if (!title.isNullOrBlank()) col.add(label(ctx, title), bottomDp = 10)
        col.add(content)
        return card(ctx, col, paddingDp)
    }

    fun title(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 16f
        setTextColor(ctx.color(R.color.text_primary))
        typeface = Typeface.DEFAULT_BOLD
    }

    fun label(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 12f
        setTextColor(ctx.color(R.color.muted))
        letterSpacing = 0.04f
    }

    fun body(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 14f
        setTextColor(ctx.color(R.color.text_secondary))
        setLineSpacing(ctx.dp(3).toFloat(), 1f)
    }

    fun caption(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 12f
        setTextColor(ctx.color(R.color.muted))
        setLineSpacing(ctx.dp(2).toFloat(), 1f)
    }

    fun bigValue(ctx: Context, value: String, unit: String = "", colorRes: Int = R.color.text_primary): TextView =
        TextView(ctx).apply {
            textSize = 28f
            setTextColor(ctx.color(colorRes))
            typeface = Typeface.DEFAULT_BOLD
            text = if (unit.isEmpty()) value else "$value $unit"
        }

    fun divider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(ctx.color(R.color.line))
        minimumHeight = ctx.dp(1)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(1))
    }

    fun spacer(ctx: Context, heightDp: Int): View = View(ctx).apply {
        minimumHeight = ctx.dp(heightDp)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(heightDp))
    }

    fun kv(ctx: Context, key: String, value: String, valueColorRes: Int = R.color.text_primary): LinearLayout =
        row(ctx).apply {
            addView(TextView(ctx).apply {
                text = key
                textSize = 13f
                setTextColor(ctx.color(R.color.text_secondary))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(ctx).apply {
                text = value
                textSize = 13f
                gravity = android.view.Gravity.END
                setTextColor(ctx.color(valueColorRes))
                typeface = Typeface.DEFAULT_BOLD
                setLineSpacing(ctx.dp(2).toFloat(), 1f)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
            setPadding(0, ctx.dp(5), 0, ctx.dp(5))
        }

    fun field(
        ctx: Context,
        labelText: String,
        hint: String = "",
        suffix: String? = null,
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        initial: String = ""
    ): TextInputLayout {
        val til = TextInputLayout(ctx).apply {
            setHint(labelText)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            val radius = ctx.dp(10).toFloat()
            setBoxCornerRadii(radius, radius, radius, radius)
            if (!suffix.isNullOrBlank()) suffixText = suffix
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = ctx.dp(10) }
        }
        val edit = TextInputEditText(ctx).apply {
            this.inputType = inputType
            this.hint = hint
            isSingleLine = true
            textSize = 15f
            setText(initial)
        }
        til.addView(
            edit,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        return til
    }

    fun numberField(ctx: Context, labelText: String, unit: String?, initial: String = "", decimal: Boolean = true): TextInputLayout =
        field(
            ctx = ctx,
            labelText = labelText,
            suffix = unit,
            // 光功率等数值常为负数，必须允许输入负号
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
                if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0,
            initial = initial
        )

    fun textArea(ctx: Context, labelText: String, initial: String = "", lines: Int = 3): TextInputLayout {
        val til = field(ctx, labelText, initial = initial)
        til.editText?.apply {
            isSingleLine = false
            minLines = lines
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
        }
        return til
    }

    fun primaryButton(ctx: Context, text: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(ctx).apply {
            this.text = text
            isAllCaps = false
            textSize = 15f
            cornerRadius = ctx.dp(10)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }

    fun secondaryButton(ctx: Context, text: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            this.text = text
            isAllCaps = false
            textSize = 15f
            cornerRadius = ctx.dp(10)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }

    fun chipRow(ctx: Context, singleLine: Boolean = true): ChipGroup = ChipGroup(ctx).apply {
        isSingleSelection = true
        this.isSingleLine = singleLine
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    fun chip(ctx: Context, text: String, checked: Boolean = false, onSelect: (Boolean) -> Unit = {}): Chip =
        Chip(ctx).apply {
            this.text = text
            textSize = 13f
            isCheckable = true
            isChecked = checked
            chipStrokeWidth = ctx.dp(1).toFloat()
            chipStrokeColor = ColorStateList.valueOf(ctx.color(R.color.line))
            setOnCheckedChangeListener { _, isChecked -> onSelect(isChecked) }
        }

    fun badge(ctx: Context, text: String, color: Int): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 11f
        setTextColor(Color.WHITE)
        setPadding(ctx.dp(8), ctx.dp(3), ctx.dp(8), ctx.dp(3))
        background = GradientDrawable().apply {
            cornerRadius = ctx.dp(6).toFloat()
            setColor(color)
        }
    }
}

/**
 * 结果面板：key-value 列表，值可原地更新（适配轮询类工具）。
 */
class ResultPanel(context: Context) : MaterialCardView(context) {

    private val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val rows = LinkedHashMap<String, TextView>()

    init {
        radius = context.dp(14).toFloat()
        cardElevation = 0f
        strokeWidth = context.dp(1)
        strokeColor = context.color(R.color.line)
        setCardBackgroundColor(context.color(R.color.card_bg))
        setContentPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        addView(
            container,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    fun put(key: String, value: String, valueColorRes: Int = R.color.text_primary) {
        val existing = rows[key]
        if (existing != null) {
            existing.text = value
            existing.setTextColor(context.color(valueColorRes))
            return
        }
        val row = Ui.kv(context, key, value, valueColorRes)
        rows[key] = row.getChildAt(1) as TextView
        container.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    fun clear() {
        container.removeAllViews()
        rows.clear()
    }
}
