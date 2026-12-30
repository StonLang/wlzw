package com.wlzw.toolbox.feature.toolhost

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.wlzw.toolbox.R
import com.wlzw.toolbox.WlzwApp
import com.wlzw.toolbox.core.ToolEnv
import com.wlzw.toolbox.core.ToolEnvProvider
import com.wlzw.toolbox.core.ToolSpec

/**
 * 工具宿主：唯一的路由目标。
 * 只通过 ToolSpec.factory 创建 Fragment，因此新增工具无需改动本类。
 */
class ToolHostActivity : AppCompatActivity(), ToolEnvProvider {

    private lateinit var toolbar: MaterialToolbar

    override val toolEnv: ToolEnv by lazy {
        WlzwApp.container(this).newEnv { toolId -> openTool(toolId) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tool_host)

        toolbar = findViewById(R.id.toolbar)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        supportFragmentManager.addOnBackStackChangedListener { updateTitle() }

        if (savedInstanceState == null) {
            val spec = WlzwApp.container(this).registry.find(intent.getStringExtra(EXTRA_TOOL_ID))
            if (spec == null) {
                finish()
                return
            }
            show(spec, addToBackStack = false)
        } else {
            // 重建（旋转/后台回收）后恢复标题，Fragment 已由系统恢复
            updateTitle()
        }
    }

    /** 工具内跳转到另一个工具（如故障向导 → 一键体检）。 */
    fun openTool(toolId: String) {
        val spec = WlzwApp.container(this).registry.find(toolId) ?: return
        show(spec, addToBackStack = true)
    }

    private fun show(spec: ToolSpec, addToBackStack: Boolean) {
        toolbar.title = spec.title
        val transaction = supportFragmentManager.beginTransaction()
            .replace(R.id.tool_container, spec.factory(toolEnv), spec.id)
        if (addToBackStack) transaction.addToBackStack(spec.id)
        transaction.commit()
    }

    private fun updateTitle() {
        val tag = supportFragmentManager.fragments.lastOrNull()?.tag
        toolbar.title = WlzwApp.container(this).registry.find(tag)?.title
            ?: getString(R.string.app_name)
    }

    companion object {
        private const val EXTRA_TOOL_ID = "extra_tool_id"

        fun start(context: Context, toolId: String) {
            context.startActivity(
                Intent(context, ToolHostActivity::class.java).putExtra(EXTRA_TOOL_ID, toolId)
            )
        }
    }
}
