package com.wlzw.toolbox.data.workorder

import org.json.JSONArray
import org.json.JSONObject
import com.wlzw.toolbox.core.storage.Prefs

/** 工单：现场一次装维作业的核心信息。 */
data class WorkOrder(
    val id: String,
    val customer: String = "",
    val phone: String = "",
    val address: String = "",
    val account: String = "",
    val onuSn: String = "",
    val rxPower: String = "",
    val faultType: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("customer", customer)
        put("phone", phone)
        put("address", address)
        put("account", account)
        put("onuSn", onuSn)
        put("rxPower", rxPower)
        put("faultType", faultType)
        put("note", note)
        put("createdAt", createdAt)
    }

    /** 便于复制/分享的纯文本。 */
    fun toShareText(): String = buildString {
        appendLine("【装维工单】")
        if (customer.isNotBlank()) appendLine("客户：$customer ${phone}")
        if (address.isNotBlank()) appendLine("地址：$address")
        if (account.isNotBlank()) appendLine("宽带账号：$account")
        if (onuSn.isNotBlank()) appendLine("ONU SN：$onuSn")
        if (rxPower.isNotBlank()) appendLine("收光功率：$rxPower")
        if (faultType.isNotBlank()) appendLine("故障类型：$faultType")
        if (note.isNotBlank()) appendLine("备注：$note")
    }

    companion object {
        fun fromJson(o: JSONObject): WorkOrder = WorkOrder(
            id = o.optString("id"),
            customer = o.optString("customer"),
            phone = o.optString("phone"),
            address = o.optString("address"),
            account = o.optString("account"),
            onuSn = o.optString("onuSn"),
            rxPower = o.optString("rxPower"),
            faultType = o.optString("faultType"),
            note = o.optString("note"),
            createdAt = o.optLong("createdAt", System.currentTimeMillis())
        )
    }
}

interface WorkOrderRepository {
    fun all(): List<WorkOrder>
    fun find(id: String): WorkOrder?
    fun save(order: WorkOrder)
    fun delete(id: String)
    fun search(query: String): List<WorkOrder>
}

/** 本地 JSON 实现：数据量小、无并发，够用且零依赖。 */
class JsonWorkOrderRepository(private val prefs: Prefs) : WorkOrderRepository {

    private val key = "workorders"

    override fun all(): List<WorkOrder> = load().sortedByDescending { it.createdAt }

    override fun find(id: String): WorkOrder? = load().firstOrNull { it.id == id }

    override fun save(order: WorkOrder) {
        val list = load().filterNot { it.id == order.id }.toMutableList()
        list.add(order)
        persist(list)
    }

    override fun delete(id: String) {
        persist(load().filterNot { it.id == id })
    }

    override fun search(query: String): List<WorkOrder> {
        val q = query.trim()
        if (q.isEmpty()) return all()
        return all().filter {
            listOf(it.customer, it.phone, it.address, it.account, it.onuSn, it.faultType, it.note)
                .any { field -> field.contains(q, ignoreCase = true) }
        }
    }

    private fun load(): List<WorkOrder> {
        val array = prefs.getJsonArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let { runCatching { WorkOrder.fromJson(it) }.getOrNull() }
        }
    }

    private fun persist(list: List<WorkOrder>) {
        val array = JSONArray()
        list.forEach { array.put(it.toJson()) }
        prefs.putJsonArray(key, array)
    }
}
