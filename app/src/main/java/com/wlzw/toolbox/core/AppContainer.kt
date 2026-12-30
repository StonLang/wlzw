package com.wlzw.toolbox.core

import android.content.Context
import com.wlzw.toolbox.core.net.AndroidNetworkProbe
import com.wlzw.toolbox.core.net.AndroidWifiProvider
import com.wlzw.toolbox.core.net.NetworkProbe
import com.wlzw.toolbox.core.net.WifiProvider
import com.wlzw.toolbox.core.storage.Prefs
import com.wlzw.toolbox.data.workorder.JsonWorkOrderRepository
import com.wlzw.toolbox.data.workorder.WorkOrderRepository

/**
 * 依赖装配的唯一入口：所有能力在这里创建一次，工具只拿到接口。
 * 替换实现（如换用 Room、OkHttp）只需改这里。
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val prefs: Prefs = Prefs(appContext)
    val workOrders: WorkOrderRepository = JsonWorkOrderRepository(prefs)
    val net: NetworkProbe = AndroidNetworkProbe()
    val wifi: WifiProvider = AndroidWifiProvider(appContext)

    val registry: ToolRegistry = ToolRegistry().also { ToolCatalog.registerAll(it) }

    fun newEnv(openTool: (String) -> Unit): ToolEnv =
        ToolEnv(appContext, prefs, workOrders, net, wifi, openTool)
}
