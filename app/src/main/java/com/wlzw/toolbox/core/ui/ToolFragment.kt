package com.wlzw.toolbox.core.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import com.wlzw.toolbox.core.ToolEnv
import com.wlzw.toolbox.core.ToolEnvProvider

/**
 * 所有工具的基类：
 * - 统一滚动容器与页面边距，工具只需往 root 里加视图；
 * - 统一从宿主取 ToolEnv，避免工具直接依赖 Activity；
 * - 提供 onToolStart / onToolStop，轮询类工具必须在 stop 里终止后台任务。
 */
abstract class ToolFragment : Fragment() {

    private var column: LinearLayout? = null

    protected val env: ToolEnv
        get() = (requireActivity() as ToolEnvProvider).toolEnv

    protected val ctx: Context
        get() = requireContext()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = inflater.context
        val scroll = NestedScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(28))
        }
        scroll.addView(
            root,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        column = root
        return scroll
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val root = column ?: return
        buildContent(requireContext(), root)
        onToolStart()
    }

    /** 构建工具界面：只往 root 中添加视图，不要自行包 ScrollView。 */
    abstract fun buildContent(ctx: Context, root: LinearLayout)

    /** 视图就绪，可启动后台任务。 */
    open fun onToolStart() {}

    /** 视图销毁前调用，必须在此停止一切后台任务。 */
    open fun onToolStop() {}

    override fun onDestroyView() {
        onToolStop()
        column = null
        super.onDestroyView()
    }

    protected fun toast(message: String) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }
}
