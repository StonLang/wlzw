package com.wlzw.toolbox.core

import android.content.Context
import androidx.annotation.DrawableRes
import com.wlzw.toolbox.R
import com.wlzw.toolbox.core.net.NetworkProbe
import com.wlzw.toolbox.core.net.WifiProvider
import com.wlzw.toolbox.core.storage.Prefs
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.data.workorder.WorkOrderRepository

/** 工具分类：首页筛选与卡片配色都以此为准。 */
enum class ToolCategory(val id: String, val title: String, @DrawableRes val iconRes: Int) {
    FIBER("fiber", "光纤光功率", R.drawable.ic_cat_fiber),
    CABLE("cable", "线缆接线", R.drawable.ic_cat_cable),
    NETWORK("network", "网络测试", R.drawable.ic_cat_network),
    FIELD("field", "现场办公", R.drawable.ic_cat_field);

    companion object {
        fun of(id: String?): ToolCategory? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 工具描述符：注册表里唯一承载"工具是什么"的对象。
 * 业务工具只暴露 id/标题/分类/工厂，首页、搜索、路由都只依赖它。
 */
class ToolSpec(
    val id: String,
    val title: String,
    val summary: String,
    val category: ToolCategory,
    val keywords: List<String> = emptyList(),
    val factory: (ToolEnv) -> ToolFragment
) {
    fun matches(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        if (title.contains(q, ignoreCase = true)) return true
        if (summary.contains(q, ignoreCase = true)) return true
        return keywords.any { it.contains(q, ignoreCase = true) }
    }
}

/** 工具与宿主之间的唯一桥：由 ToolHostActivity 提供，Fragment 通过它取能力。 */
interface ToolEnvProvider {
    val toolEnv: ToolEnv
}

/**
 * 工具运行环境。工具只能通过它访问外部能力，不直接接触 Activity / Application / 具体实现类。
 * openTool 用于工具间跳转（如故障向导 → 测速），调用方无需知道宿主是谁。
 */
class ToolEnv(
    val context: Context,
    val prefs: Prefs,
    val workOrders: WorkOrderRepository,
    val net: NetworkProbe,
    val wifi: WifiProvider,
    val openTool: (toolId: String) -> Unit
)
