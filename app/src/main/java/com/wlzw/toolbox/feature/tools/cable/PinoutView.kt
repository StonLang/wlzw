package com.wlzw.toolbox.feature.tools.cable

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.wlzw.toolbox.data.cable.CableRefs
import com.wlzw.toolbox.core.ui.dp

/**
 * RJ45 水晶头线序图：8 芯按色列绘制，白色芯用底色 + 彩条表现。
 * 只负责画，不关心业务（切 A/B 由外部设置 wires）。
 */
class PinoutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var wires: List<CableRefs.Wire> = CableRefs.t568b
        set(value) {
            field = value
            invalidate()
        }

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#EEF2F7")
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(1.5f).toFloat()
        color = Color.parseColor("#C7D2DE")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A2430")
        textSize = context.dp(12).toFloat()
        textAlign = Paint.Align.CENTER
    }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B5FA5")
        textSize = context.dp(12).toFloat()
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    // 复用绘制对象，避免 onDraw 内分配
    private val bodyRect = RectF()
    private val tabRect = RectF()
    private val laneRect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = context.dp(150)
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (wires.size != 8) return

        val padX = context.dp(6).toFloat()
        val bodyTop = context.dp(30).toFloat()
        val bodyHeight = context.dp(66).toFloat()
        bodyRect.set(padX, bodyTop, width - padX, bodyTop + bodyHeight)
        val radius = context.dp(8).toFloat()

        canvas.drawRoundRect(bodyRect, radius, radius, bodyPaint)
        canvas.drawRoundRect(bodyRect, radius, radius, strokePaint)

        // 卡扣示意
        val tabWidth = context.dp(26).toFloat()
        tabRect.set(
            width / 2f - tabWidth / 2,
            bodyTop - context.dp(10),
            width / 2f + tabWidth / 2,
            bodyTop
        )
        canvas.drawRoundRect(tabRect, context.dp(3).toFloat(), context.dp(3).toFloat(), bodyPaint)
        canvas.drawRoundRect(tabRect, context.dp(3).toFloat(), context.dp(3).toFloat(), strokePaint)

        val innerLeft = bodyRect.left + context.dp(10)
        val innerRight = bodyRect.right - context.dp(10)
        val laneGap = context.dp(3).toFloat()
        val laneWidth = (innerRight - innerLeft - laneGap * 7) / 8f
        val laneTop = bodyRect.top + context.dp(8)
        val laneBottom = bodyRect.bottom - context.dp(8)

        wires.forEachIndexed { index, wire ->
            val left = innerLeft + index * (laneWidth + laneGap)
            laneRect.set(left, laneTop, left + laneWidth, laneBottom)
            fillPaint.color = Color.parseColor(wire.baseHex)
            canvas.drawRoundRect(laneRect, laneWidth / 2f, laneWidth / 2f, fillPaint)

            wire.stripeHex?.let { stripe ->
                fillPaint.color = Color.parseColor(stripe)
                val stripeHeight = context.dp(3).toFloat()
                var y = laneTop + stripeHeight
                while (y < laneBottom - stripeHeight) {
                    canvas.drawRect(left, y, left + laneWidth, y + stripeHeight, fillPaint)
                    y += stripeHeight * 2.4f
                }
            }

            // 引脚编号在上方
            canvas.drawText(wire.pin.toString(), left + laneWidth / 2, bodyTop - context.dp(14), pinPaint)
            // 颜色名在下方
            canvas.drawText(wire.name, left + laneWidth / 2, bodyRect.bottom + context.dp(18), textPaint)
        }

        // 外壳轮廓再描一次，遮住芯线溢出的边角
        canvas.drawRoundRect(bodyRect, radius, radius, strokePaint)
    }
}
