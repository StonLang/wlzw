package com.wlzw.toolbox.feature.tools.cable

import android.content.Context
import android.widget.LinearLayout
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.data.cable.CableRefs

/** 网线线序：T568A / T568B 一键切换，附各芯用途与直通/交叉说明。 */
class PinoutFragment : ToolFragment() {

    private lateinit var pinout: PinoutView
    private lateinit var wireTable: LinearLayout
    private lateinit var mixNote: android.widget.TextView

    override fun buildContent(ctx: Context, root: LinearLayout) {
        pinout = PinoutView(ctx)
        wireTable = Ui.column(ctx)
        mixNote = Ui.body(ctx, "")

        val chips = Ui.chipRow(ctx)
        chips.addView(
            Ui.chip(ctx, "T568B（工程默认）", checked = true) { checked ->
                if (checked) render(CableRefs.t568b, ctx, isA = false)
            }
        )
        chips.addView(
            Ui.chip(ctx, "T568A") { checked ->
                if (checked) render(CableRefs.t568a, ctx, isA = true)
            }
        )

        root.add(
            Ui.section(
                ctx, "水晶头线序（正视触点面，1 在左 8 在右）", Ui.column(ctx).apply {
                    add(chips, bottomDp = 10)
                    add(pinout)
                }
            ), bottomDp = 12
        )

        root.add(Ui.section(ctx, "各芯用途", wireTable), bottomDp = 12)

        root.add(
            Ui.section(
                ctx, "直通线 / 交叉线", Ui.column(ctx).apply {
                    add(mixNote, bottomDp = 8)
                    add(
                        Ui.caption(
                            ctx,
                            "现场习惯：两端都按 T568B 压水晶头，成品线两端一致即为直通线，可直接使用；" +
                                "千兆链路必须 8 芯全接，百兆只用到 1/2/3/6 芯。"
                        )
                    )
                }
            ), bottomDp = 12
        )

        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "白色芯线在实际线缆上是「白底 + 彩色条纹」，压接时以条纹颜色区分；" +
                        "排列前先把芯线捋直、剪齐端面，插入水晶头后确认 8 芯顶到最前。"
                )
            )
        )

        render(CableRefs.t568b, ctx, isA = false)
    }

    private fun render(wires: List<CableRefs.Wire>, ctx: Context, isA: Boolean) {
        pinout.wires = wires
        wireTable.removeAllViews()
        wires.forEach { wire ->
            wireTable.add(Ui.kv(ctx, "${wire.pin}  ${wire.name}", wire.usage))
        }
        mixNote.text = if (isA) {
            "当前为 T568A（绿橙互换）：1↔3、2↔6 与 B 线序互换。国内工程一般统一用 B，A 多见于老设备与部分政企布线。"
        } else {
            "当前为 T568B（橙绿在前）：国内宽带装维默认线序，光猫、路由器、面板统一按此压接最省事。"
        }
    }
}
