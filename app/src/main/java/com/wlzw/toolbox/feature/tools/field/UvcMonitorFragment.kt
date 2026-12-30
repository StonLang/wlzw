package com.wlzw.toolbox.feature.tools.field

import android.content.Context
import android.content.Intent
import android.widget.LinearLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wlzw.toolbox.R
import com.wlzw.toolbox.core.ui.ResultPanel
import com.wlzw.toolbox.core.ui.ToolFragment
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.uvc.UvcMonitorActivity
import com.wlzw.toolbox.uvc.UvcPreflight

/**
 * USB 监视器：把手机当作外接屏幕，显示 HDMI 采集卡 / UVC 摄像头画面。
 *
 * 采集与渲染实现在 com.wlzw.toolbox.uvc 包（移植自 camera 工程，保持一致）。
 * 本页负责启动前检查：任何一项不满足都直接说清楚原因，不再"一闪退回"。
 */
class UvcMonitorFragment : ToolFragment() {

    private var checkPanel: ResultPanel? = null

    override fun buildContent(ctx: Context, root: LinearLayout) {
        val panel = ResultPanel(ctx)
        checkPanel = panel

        root.add(
            Ui.section(
                ctx, "启动前检查", Ui.column(ctx).apply {
                    add(panel, bottomDp = 8)
                    add(Ui.secondaryButton(ctx, "重新检测") { refreshChecks() })
                }
            ), bottomDp = 12
        )

        root.add(Ui.primaryButton(ctx, "打开 USB 监视器") { launch() }, bottomDp = 12)

        root.add(
            Ui.section(
                ctx, "接线与使用", Ui.column(ctx).apply {
                    add(
                        Ui.body(
                            ctx,
                            "相机 HDMI → HDMI 采集卡 → OTG 线 → 手机，采集卡需外部供电。"
                        ), bottomDp = 10
                    )
                    add(Ui.kv(ctx, "适用设备", "UVC 免驱采集卡、USB 摄像头（MJPEG）"))
                    add(Ui.kv(ctx, "首次连接", "需在系统弹窗允许 USB 访问；带音频的卡还会申请麦克风权限"))
                    add(Ui.kv(ctx, "无信号", "采集卡没收到 HDMI 时画面为纯色/黑屏，属正常"))
                }
            ), bottomDp = 12
        )

        root.add(
            Ui.card(
                ctx,
                Ui.caption(
                    ctx,
                    "界面功能与原 camera 工程一致：峰值对焦、斑马纹、伪彩、直方图、镜像（H/V/HV）、" +
                        "截图到相册、输入格式切换、诊断与重连；插拔采集卡自动重连。"
                )
            )
        )

        refreshChecks()
    }

    override fun onResume() {
        super.onResume()
        // 从监视器返回或插拔设备后，回到本页自动重新检测
        if (checkPanel != null) refreshChecks()
    }

    private fun refreshChecks() {
        val ctx = context ?: return
        val panel = checkPanel ?: return

        val checks = UvcPreflight.run(ctx)
        panel.clear()
        checks.forEach { check ->
            panel.put(
                check.name,
                (if (check.ok) "✓ " else "✗ ") + check.detail,
                if (check.ok) R.color.ok else R.color.warn
            )
        }
    }

    private fun launch() {
        val ctx = context ?: return

        val checks = UvcPreflight.run(ctx)
        refreshChecks()

        val failure = UvcPreflight.blockingFailure(checks)
        if (failure != null) {
            val report = buildString {
                checks.forEach { check ->
                    append(if (check.ok) "✓ " else "✗ ")
                    append(check.name)
                    append("：")
                    append(check.detail)
                    append("\n")
                }
            }
            MaterialAlertDialogBuilder(ctx)
                .setTitle("暂时无法进入监视器")
                .setMessage(report.trim())
                .setPositiveButton("知道了", null)
                .show()
            return
        }

        try {
            startActivity(Intent(ctx, UvcMonitorActivity::class.java))
        } catch (e: Exception) {
            toast("启动监视器失败：${e.message}")
        }
    }
}
