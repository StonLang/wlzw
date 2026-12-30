package com.wlzw.toolbox.feature.home

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.wlzw.toolbox.R
import com.wlzw.toolbox.core.ToolCategory
import com.wlzw.toolbox.core.ToolSpec
import com.wlzw.toolbox.core.ui.color

/** 首页列表行：分类小标题 + 工具卡片，同一适配器渲染，避免多 RecyclerView 同步。 */
sealed interface HomeRow {
    data class Header(val category: ToolCategory, val count: Int) : HomeRow
    data class ToolItem(val spec: ToolSpec) : HomeRow
}

/** 分类配色，仅影响视觉，不影响任何业务逻辑。 */
object CategoryStyle {

    fun tint(context: Context, category: ToolCategory): Int = when (category) {
        ToolCategory.FIBER -> context.color(R.color.primary)
        ToolCategory.CABLE -> context.color(R.color.secondary)
        ToolCategory.NETWORK -> Color.parseColor("#5E35B1")
        ToolCategory.FIELD -> context.color(R.color.warn)
    }

    fun background(tint: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = 30f
        setColor(Color.argb(26, Color.red(tint), Color.green(tint), Color.blue(tint)))
    }
}

class ToolAdapter(private val onClick: (ToolSpec) -> Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val rows = mutableListOf<HomeRow>()

    fun submit(newRows: List<HomeRow>) {
        rows.clear()
        rows.addAll(newRows)
        notifyDataSetChanged()
    }

    fun isHeader(position: Int): Boolean = rows.getOrNull(position) is HomeRow.Header

    override fun getItemViewType(position: Int): Int = if (isHeader(position)) TYPE_HEADER else TYPE_TOOL

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderHolder(inflater.inflate(R.layout.item_header, parent, false))
        } else {
            ToolHolder(inflater.inflate(R.layout.item_tool, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is HomeRow.Header -> (holder as HeaderHolder).bind(row)
            is HomeRow.ToolItem -> (holder as ToolHolder).bind(row.spec)
        }
    }

    override fun getItemCount(): Int = rows.size

    private class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val title: TextView = view.findViewById(R.id.headerTitle)
        private val count: TextView = view.findViewById(R.id.headerCount)

        fun bind(row: HomeRow.Header) {
            title.text = row.category.title
            count.text = "${row.count} 项"
        }
    }

    private inner class ToolHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val iconBox: FrameLayout = view.findViewById(R.id.iconBox)
        private val icon: ImageView = view.findViewById(R.id.icon)
        private val title: TextView = view.findViewById(R.id.title)
        private val summary: TextView = view.findViewById(R.id.summary)

        fun bind(spec: ToolSpec) {
            val context = itemView.context
            title.text = spec.title
            summary.text = spec.summary
            icon.setImageResource(spec.category.iconRes)
            val tint = CategoryStyle.tint(context, spec.category)
            icon.setColorFilter(tint)
            iconBox.background = CategoryStyle.background(tint)
            itemView.setOnClickListener { onClick(spec) }
            itemView.contentDescription = "${spec.title}，${spec.summary}"
        }
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_TOOL = 1
    }
}
