package com.wlzw.toolbox.feature.tools.field

import android.content.Context
import android.widget.LinearLayout
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.data.fault.FaultTree

/** 故障排查向导：决策树逐级问答，叶子节点给出处置步骤并可跳转相关工具。 */
class FaultGuideFragment : ToolFragment() {

    private var cardBox: LinearLayout? = null
    private val history = mutableListOf<String>()

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val box = Ui.column(ctx)
        cardBox = box

        val chips = Ui.chipRow(ctx, singleLine = false)
        FaultTree.roots.forEach { (label, id) ->
            chips.addView(
                Ui.chip(ctx, label) { checked ->
                    if (checked) {
                        history.clear()
                        show(id)
                    }
                }
            )
        }

        root.add(Ui.section(ctx, "客户描述", chips), bottomDp = 12)
        root.add(box, bottomDp = 12)

        root.add(
            Ui.secondaryButton(ctx, "返回上一步") {
                if (history.isEmpty()) {
                    toast("已经是第一步")
                } else {
                    show(history.removeAt(history.size - 1), record = false)
                }
            }, bottomDp = 12
        )

        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "向导只做排查思路引导，不修改任何设备配置。叶子节点会给出处置顺序，" +
                        "并可直接打开对应工具（测速、光功率判定、WiFi 现场信息等）。"
                )
            )
        )

        show("no-net")
    }

    private fun show(id: String, record: Boolean = true) {
        val ctx = context ?: return
        val box = cardBox ?: return
        val node = FaultTree.find(id) ?: return
        if (record) history.add(id)

        val content = Ui.column(ctx)
        content.add(Ui.title(ctx, node.question), bottomDp = 10)

        if (node.options.isEmpty()) {
            node.advice.forEach { line ->
                content.add(Ui.body(ctx, "·  $line"), bottomDp = 8)
            }
            node.toolId?.let { toolId ->
                content.add(
                    Ui.primaryButton(ctx, node.toolLabel ?: "打开相关工具") { env.openTool(toolId) },
                    topDp = 6
                )
            }
        } else {
            node.options.forEach { option ->
                content.add(
                    Ui.primaryButton(ctx, option.label) { show(option.next) },
                    bottomDp = 8
                )
            }
        }

        box.removeAllViews()
        box.add(Ui.card(ctx, content))
    }
}
