package com.wlzw.toolbox.feature.tools.field

import android.content.Context
import android.widget.LinearLayout
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.core.ui.onChanged
import com.wlzw.toolbox.data.device.DeviceRefs

/** 光猫设备速查：管理地址、指示灯、PON 状态、常用端口、VLAN 参考。 */
class DeviceRefFragment : ToolFragment() {

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val search = Ui.field(ctx, "过滤关键词", hint = "如 华为 / PON / 5060")
        val container = Ui.column(ctx)

        root.add(search)
        root.add(container, bottomDp = 12)
        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "以上默认地址与账号为常见出厂值，各地定制版本差异较大，实际以设备机身标签与工单信息为准。"
                )
            )
        )

        fun render(query: String) {
            container.removeAllViews()
            val q = query.trim()
            var shown = 0
            DeviceRefs.groups.forEach { group ->
                val rows = group.rows.filter { (key, value) ->
                    q.isEmpty() || key.contains(q, true) || value.contains(q, true) || group.title.contains(q, true)
                }
                if (rows.isEmpty()) return@forEach
                shown += rows.size
                val inner = Ui.column(ctx)
                rows.forEach { (key, value) ->
                    inner.add(Ui.kv(ctx, key, value))
                    inner.add(Ui.divider(ctx))
                }
                container.add(Ui.section(ctx, group.title, inner), bottomDp = 12)
            }
            if (shown == 0) {
                container.add(Ui.card(ctx, Ui.body(ctx, "没有匹配项，换个关键词试试")))
            }
        }

        search.onChanged { render(it) }
        render("")
    }
}
