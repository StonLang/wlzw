package com.wlzw.toolbox.feature.about

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.wlzw.toolbox.R
import com.wlzw.toolbox.WlzwApp
import com.wlzw.toolbox.core.ui.ResultPanel
import com.wlzw.toolbox.core.ui.Ui
import com.wlzw.toolbox.core.ui.add
import com.wlzw.toolbox.core.ui.dp

/** 关于与版权：版本信息、版权归属、免责声明。 */
class AboutActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.surface))
            isFillViewport = true
        }
        val root = Ui.column(this).apply {
            setPadding(dp(16), dp(20), dp(16), dp(24))
        }
        scroll.addView(root)
        setContentView(scroll)

        // 状态栏留白，避免内容顶到系统栏
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            view.setPadding(0, top, 0, 0)
            insets
        }

        val (versionName, versionCode) = versionInfo()
        val toolCount = runCatching {
            WlzwApp.container(this).registry.all().size
        }.getOrDefault(0)

        // ① 标题
        root.add(Ui.title(this, getString(R.string.home_title)), bottomDp = 2)
        root.add(
            Ui.caption(this, "网络装维现场工具集 · v$versionName"),
            bottomDp = 14
        )

        // ② 版本与归属
        val panel = ResultPanel(this)
        panel.put("应用名称", getString(R.string.home_title))
        panel.put("版本号", versionName)
        panel.put("构建号", versionCode.toString())
        panel.put("包名", packageName)
        if (toolCount > 0) panel.put("工具数量", "$toolCount 个")
        panel.put("版权归属", getString(R.string.app_owner), R.color.ok)
        panel.put("版权声明", "© 2026 ${getString(R.string.app_owner)} · 保留所有权利")
        root.add(panel, bottomDp = 14)

        // ③ 说明
        root.add(
            Ui.section(
                this, "关于本应用", Ui.column(this).apply {
                    add(
                        Ui.body(
                            this@AboutActivity,
                            "${getString(R.string.home_title)} 面向宽带装维现场，提供光纤光功率、线缆接线、" +
                                "网络测速与体检、WiFi 现场信息、工单记录、故障向导、设备速查与 USB 监视器等工具，" +
                                "全部为手机本地运行，工单数据保存在本机。"
                        )
                    )
                }
            ), bottomDp = 12
        )

        // ④ 免责声明
        root.add(
            Ui.card(
                this,
                Ui.caption(
                    this,
                    "免责声明：本应用提供的光功率阈值、线缆规格、设备默认地址、故障处置建议等均为现场参考， " +
                        "实际以现网设备与厂商文档为准；测速结果受终端、WiFi 环境、测速节点与线路拥塞影响，仅供参考。\n\n" +
                        "本应用及其界面、代码的著作权归 ${getString(R.string.app_owner)} 所有，未经许可不得用于商业分发。"
                )
            ), bottomDp = 14
        )

        root.add(Ui.secondaryButton(this, "返回") { finish() })
    }

    private fun versionInfo(): Pair<String, Long> = runCatching {
        val info = packageManager.getPackageInfo(packageName, 0)
        (info.versionName ?: "-") to PackageInfoCompat.getLongVersionCode(info)
    }.getOrDefault("-" to 0L)
}
