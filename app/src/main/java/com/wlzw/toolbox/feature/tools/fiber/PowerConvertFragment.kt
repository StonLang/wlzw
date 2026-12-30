package com.wlzw.toolbox.feature.tools.fiber

import android.content.Context
import android.graphics.Typeface
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.wlzw.toolbox.R
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.core.ui.color
import com.wlzw.toolbox.core.ui.dp
import com.wlzw.toolbox.core.ui.numberOrNull
import com.wlzw.toolbox.core.ui.onChanged
import com.wlzw.toolbox.core.ui.setValue
import java.util.Locale

/** 光功率换算（dBm ↔ mW）+ 收光功率判定。 */
class PowerConvertFragment : ToolFragment() {

    private var standard = PonStandard.GPON

    override fun buildContent(ctx: Context, root: LinearLayout) {
        var syncing = false

        val dbmField = Ui.numberField(ctx, "光功率", "dBm", "-18")
        val mwField = Ui.numberField(ctx, "光功率", "mW", mwText(FiberMath.dbmToMw(-18.0)))

        dbmField.onChanged { text ->
            if (syncing) return@onChanged
            syncing = true
            val value = text.toDoubleOrNull()
            mwField.setValue(value?.let { mwText(FiberMath.dbmToMw(it)) } ?: "")
            syncing = false
        }
        mwField.onChanged { text ->
            if (syncing) return@onChanged
            syncing = true
            val value = text.toDoubleOrNull()
            dbmField.setValue(
                if (value == null || value <= 0) "" else String.format(Locale.US, "%.2f", FiberMath.mwToDbm(value))
            )
            syncing = false
        }

        root.add(
            Ui.section(
                ctx, "双向换算", Ui.column(ctx).apply {
                    add(dbmField)
                    add(mwField)
                    add(Ui.caption(ctx, "任意一侧输入即可实时换算，用于光功率计读数与链路预算互校。"))
                }
            ), bottomDp = 12
        )

        val titleRow = Ui.row(ctx)
        val verdictDetail = Ui.body(ctx, "")
        val verdictAdvice = Ui.caption(ctx, "")
        val judgePanel = Ui.card(
            ctx,
            Ui.column(ctx).apply {
                add(titleRow, bottomDp = 8)
                add(verdictDetail, bottomDp = 8)
                add(verdictAdvice)
            }
        )

        val chips = Ui.chipRow(ctx)
        PonStandard.entries.forEachIndexed { index, item ->
            chips.addView(
                Ui.chip(ctx, item.label, checked = index == 0) { checked ->
                    if (!checked) return@chip
                    standard = item
                }
            )
        }

        val rxField = Ui.numberField(ctx, "实测收光功率", "dBm", "-18")

        fun judge() {
            val value = rxField.numberOrNull() ?: return
            val verdict = FiberMath.judgeRx(value, standard)
            val levelColor = levelColor(verdict.level)

            titleRow.removeAllViews()
            titleRow.addView(
                TextView(ctx).apply {
                    text = verdict.title
                    textSize = 16f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(ctx.color(levelColor))
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            titleRow.addView(
                Ui.badge(ctx, standard.label, levelColor),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginStart = ctx.dp(8) }
            )
            verdictDetail.text = verdict.detail
            verdictAdvice.text = verdict.advice
        }

        rxField.onChanged { judge() }
        chips.setOnCheckedStateChangeListener { _, _ -> judge() }

        root.add(
            Ui.section(
                ctx, "收光功率判定", Ui.column(ctx).apply {
                    add(chips, bottomDp = 10)
                    add(rxField, bottomDp = 4)
                    add(judgePanel)
                }
            ), bottomDp = 12
        )

        val table = Ui.column(ctx)
        listOf(
            "-30.00 dBm" to "0.0010 mW（接近灵敏度，多为断纤）",
            "-27.00 dBm" to "0.0020 mW（GPON 临界）",
            "-24.00 dBm" to "0.0040 mW（良好下限）",
            "-18.00 dBm" to "0.0158 mW（常见优良值）",
            "-10.00 dBm" to "0.1000 mW",
            "0.00 dBm" to "1.0000 mW（参考基准）",
            "3.00 dBm" to "2.0000 mW（OLT 侧常见发光）"
        ).forEach { (dbm, mw) -> table.add(Ui.kv(ctx, dbm, mw)) }

        root.add(Ui.section(ctx, "常用对照", table), bottomDp = 12)

        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "判定门限为工程经验值：GPON/EPON 常规机型接收灵敏度约 -27 ~ -30 dBm，" +
                        "10G PON 更宽。不同厂家光猫以设备铭牌标注为准。"
                )
            )
        )

        judge()
    }

    private fun levelColor(level: Level): Int = when (level) {
        Level.STRONG -> R.color.warn
        Level.GOOD -> R.color.ok
        Level.MARGINAL -> R.color.warn
        Level.WEAK -> R.color.warn
        Level.DEAD -> R.color.bad
    }

    private fun mwText(value: Double): String = when {
        value >= 100 -> String.format(Locale.US, "%.0f", value)
        value >= 1 -> String.format(Locale.US, "%.3f", value)
        else -> String.format(Locale.US, "%.4f", value)
    }
}
