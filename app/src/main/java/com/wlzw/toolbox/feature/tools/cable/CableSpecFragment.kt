package com.wlzw.toolbox.feature.tools.cable

import android.content.Context
import android.widget.LinearLayout
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.core.ui.onChanged
import com.wlzw.toolbox.data.cable.CableRefs

/** 线缆规格速查：网线等级、光纤型号、接头、PoE、施工要点，支持关键词过滤。 */
class CableSpecFragment : ToolFragment() {

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val search = Ui.field(ctx, "过滤关键词", hint = "如 Cat6 / LC / PoE")

        val container = Ui.column(ctx)
        root.add(search)
        root.add(container)

        fun render(query: String) {
            container.removeAllViews()
            val q = query.trim()
            var shown = 0
            CableRefs.specs.forEach { group ->
                val rows = group.rows.filter { (key, value) ->
                    q.isEmpty() || key.contains(q, true) || value.contains(q, true)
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
                container.add(
                    Ui.card(ctx, Ui.body(ctx, "没有匹配项，换个关键词试试"))
                )
            }
        }

        search.onChanged { render(it) }
        render("")
    }
}
