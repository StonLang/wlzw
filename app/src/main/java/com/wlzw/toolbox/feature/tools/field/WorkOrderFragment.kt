package com.wlzw.toolbox.feature.tools.field

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.core.ui.dp
import com.wlzw.toolbox.core.ui.numberOrNull
import com.wlzw.toolbox.core.ui.onChanged
import com.wlzw.toolbox.core.ui.value
import com.wlzw.toolbox.data.workorder.WorkOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** 工单记录：本地增删改查 + 搜索 + 复制/分享导出。 */
class WorkOrderFragment : ToolFragment() {

    private var listBox: LinearLayout? = null

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val box = Ui.column(ctx)
        listBox = box

        val search = Ui.field(ctx, "搜索：客户 / 账号 / SN / 故障")
        root.add(Ui.primaryButton(ctx, "新建工单") { edit(null) }, bottomDp = 12)
        root.add(search, bottomDp = 6)
        root.add(box, bottomDp = 12)
        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "工单仅保存在本机（卸载应用会清除），可复制或分享文本到工单系统/微信。" +
                        "建议现场随手记录收光功率，便于后续劣化回溯。"
                )
            )
        )

        search.onChanged { reload(it) }
        reload("")
    }

    private fun reload(query: String) {
        val ctx = context ?: return
        val box = listBox ?: return
        box.removeAllViews()

        val orders = env.workOrders.search(query)
        if (orders.isEmpty()) {
            box.add(Ui.card(ctx, Ui.body(ctx, "暂无工单，点击「新建工单」开始记录")))
            return
        }
        orders.forEach { order ->
            box.add(orderCard(ctx, order), bottomDp = 12)
        }
    }

    private fun orderCard(ctx: Context, order: WorkOrder): View {
        val col = Ui.column(ctx)

        val head = Ui.row(ctx)
        head.addView(
            Ui.title(ctx, order.customer.ifBlank { "未填写客户" }),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        head.addView(Ui.caption(ctx, dateText(order.createdAt)))
        col.add(head, bottomDp = 8)

        fun row(label: String, value: String) {
            if (value.isNotBlank()) col.add(Ui.kv(ctx, label, value))
        }
        row("电话", order.phone)
        row("地址", order.address)
        row("宽带账号", order.account)
        row("ONU SN", order.onuSn)
        row("收光功率", order.rxPower)
        row("故障类型", order.faultType)
        row("备注", order.note)

        val actions = Ui.row(ctx)
        listOf(
            "复制" to { copy(order) },
            "编辑" to { edit(order) },
            "分享" to { share(order) },
            "删除" to { confirmDelete(order) }
        ).forEachIndexed { index, (label, action) ->
            val button = actionButton(ctx, label, action)
            actions.addView(
                button,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = ctx.dp(6)
                }
            )
        }
        col.add(actions, topDp = 8)

        return Ui.card(ctx, col)
    }

    private fun actionButton(ctx: Context, text: String, onClick: () -> Unit): MaterialButton {
        val button = Ui.secondaryButton(ctx, text, onClick)
        button.textSize = 12f
        button.insetTop = 0
        button.insetBottom = 0
        button.minWidth = 0
        button.minimumHeight = ctx.dp(32)
        button.setPadding(ctx.dp(4), 0, ctx.dp(4), 0)
        return button
    }

    private fun edit(order: WorkOrder?) {
        val ctx = context ?: return

        val customer = Ui.field(ctx, "客户姓名", initial = order?.customer.orEmpty())
        val phone = Ui.field(
            ctx, "联系电话",
            inputType = InputType.TYPE_CLASS_PHONE,
            initial = order?.phone.orEmpty()
        )
        val address = Ui.field(ctx, "装机地址", initial = order?.address.orEmpty())
        val account = Ui.field(ctx, "宽带账号", initial = order?.account.orEmpty())
        val sn = Ui.field(ctx, "ONU SN", initial = order?.onuSn.orEmpty())
        val rx = Ui.numberField(ctx, "实测收光功率", "dBm", order?.rxPower.orEmpty())
        val fault = Ui.field(ctx, "故障 / 工单类型", hint = "新装 / 移机 / 掉线 / 网速慢", initial = order?.faultType.orEmpty())
        val note = Ui.textArea(ctx, "备注", initial = order?.note.orEmpty())

        val form = Ui.column(ctx).apply {
            add(customer)
            add(phone)
            add(address)
            add(account)
            add(sn)
            add(rx)
            add(fault)
            add(note)
        }
        val scroll = ScrollView(ctx).apply {
            setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), 0)
            addView(
                form,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(if (order == null) "新建工单" else "编辑工单")
            .setView(scroll)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
                if (customer.value.isBlank()) {
                    toast("请填写客户姓名")
                    return@setOnClickListener
                }
                env.workOrders.save(
                    WorkOrder(
                        id = order?.id ?: UUID.randomUUID().toString(),
                        customer = customer.value,
                        phone = phone.value,
                        address = address.value,
                        account = account.value,
                        onuSn = sn.value,
                        rxPower = rx.numberOrNull()?.let { "$it dBm" } ?: rx.value,
                        faultType = fault.value,
                        note = note.value,
                        createdAt = order?.createdAt ?: System.currentTimeMillis()
                    )
                )
                toast("已保存")
                dialog.dismiss()
                reload("")
            }
        }
        dialog.show()
    }

    private fun copy(order: WorkOrder) {
        val ctx = context ?: return
        val clipboard = ctx.getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("装维工单", order.toShareText()))
        toast("工单文本已复制")
    }

    private fun share(order: WorkOrder) {
        val ctx = context ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "装维工单")
            putExtra(Intent.EXTRA_TEXT, order.toShareText())
        }
        ctx.startActivity(Intent.createChooser(intent, "分享工单"))
    }

    private fun confirmDelete(order: WorkOrder) {
        val ctx = context ?: return
        MaterialAlertDialogBuilder(ctx)
            .setTitle("删除工单")
            .setMessage("删除后不可恢复，确认删除「${order.customer.ifBlank { "该工单" }}」？")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ ->
                env.workOrders.delete(order.id)
                reload("")
                toast("已删除")
            }
            .show()
    }

    private fun dateText(timestamp: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(timestamp))
}
