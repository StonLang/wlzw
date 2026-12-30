package com.wlzw.toolbox.feature.tools.fiber

import android.content.Context
import android.widget.LinearLayout
import com.wlzw.toolbox.R
import com.wlzw.toolbox.core.ui.Fmt
import com.wlzw.toolbox.core.ui.ResultPanel
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.core.ui.numberOrNull
import com.wlzw.toolbox.data.fiber.FiberRefs

/** 光链路预算：按 OLT 发光、光纤长度、熔接/连接器/分光比推算到达光猫的收光功率。 */
class FiberBudgetFragment : ToolFragment() {

    private var attenuationPerKm = 0.28 // 默认 1490nm（GPON 下行）
    private var splitterLoss = FiberRefs.splitters.first { it.first == "1:8" }.second

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val txField = Ui.numberField(ctx, "OLT 发光功率", "dBm", "3")
        val distanceField = Ui.numberField(ctx, "光纤长度", "km", "0.5")
        val spliceField = Ui.numberField(ctx, "熔接点数量", "个", "2", decimal = false)
        val connectorField = Ui.numberField(ctx, "活动连接器数量", "个", "2", decimal = false)
        val marginField = Ui.numberField(ctx, "设计富余量", "dB", "3")

        val waveChips = Ui.chipRow(ctx)
        FiberRefs.wavelengths.forEachIndexed { index, (label, attenuation) ->
            waveChips.addView(
                Ui.chip(ctx, label, checked = label == "1490nm") { checked ->
                    if (checked) attenuationPerKm = attenuation
                }
            )
        }

        val splitterChips = Ui.chipRow(ctx, singleLine = false)
        FiberRefs.splitters.forEach { (label, loss) ->
            splitterChips.addView(
                Ui.chip(ctx, label, checked = label == "1:8") { checked ->
                    if (checked) splitterLoss = loss
                }
            )
        }

        val panel = ResultPanel(ctx)

        val inputCard = Ui.section(
            ctx, "链路参数", Ui.column(ctx).apply {
                add(txField)
                add(distanceField)
                add(Ui.label(ctx, "波长（决定衰减系数）"), bottomDp = 6)
                add(waveChips, bottomDp = 10)
                add(Ui.label(ctx, "分光比"), bottomDp = 6)
                add(splitterChips, bottomDp = 10)
                add(spliceField)
                add(connectorField)
                add(marginField)
            }
        )
        root.add(inputCard, bottomDp = 12)

        val breakdown = Ui.column(ctx)
        root.add(Ui.section(ctx, "逐项损耗", breakdown), bottomDp = 12)
        root.add(panel, bottomDp = 12)

        val calcButton = Ui.primaryButton(ctx, "计算预算") {
            val tx = txField.numberOrNull() ?: 3.0
            val distance = distanceField.numberOrNull() ?: 0.0
            val splices = spliceField.numberOrNull()?.toInt() ?: 0
            val connectors = connectorField.numberOrNull()?.toInt() ?: 0
            val margin = marginField.numberOrNull() ?: FiberRefs.DESIGN_MARGIN

            val result = FiberMath.budget(
                BudgetInput(
                    txPower = tx,
                    distanceKm = distance,
                    attenuationPerKm = attenuationPerKm,
                    splices = splices,
                    connectors = connectors,
                    splitterLoss = splitterLoss,
                    margin = margin
                )
            )

            breakdown.removeAllViews()
            result.lines.forEach { line ->
                breakdown.add(Ui.kv(ctx, line.label, Fmt.num(line.loss, 2) + " dB"))
            }
            breakdown.add(Ui.divider(ctx))
            breakdown.add(Ui.kv(ctx, "总损耗", Fmt.num(result.totalLoss, 2) + " dB"))

            val verdict = FiberMath.judgeRx(result.rxPower, PonStandard.GPON)
            panel.clear()
            panel.put("预计收光", Fmt.dbm(result.rxPower), levelColor(verdict.level))
            panel.put("光猫侧等级", verdict.title, levelColor(verdict.level))
            panel.put("总损耗", Fmt.num(result.totalLoss, 2) + " dB")
            panel.put("建议", verdict.advice)
        }
        root.add(calcButton, bottomDp = 12)

        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "计算按 G.652D 常规衰减、熔接 0.1 dB/点、活动连接器 0.5 dB/个估算；" +
                        "实际以光功率计实测为准，建议留存实测值做基线。"
                )
            )
        )
    }

    private fun levelColor(level: Level): Int = when (level) {
        Level.STRONG -> R.color.warn
        Level.GOOD -> R.color.ok
        Level.MARGINAL, Level.WEAK -> R.color.warn
        Level.DEAD -> R.color.bad
    }
}
