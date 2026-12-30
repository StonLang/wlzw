package com.wlzw.toolbox.feature.tools.fiber

import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

/** 光功率判定等级，UI 层负责把它映射成颜色。 */
enum class Level { STRONG, GOOD, MARGINAL, WEAK, DEAD }

/** PON 制式与收光门限（dBm，工程经验值）。 */
enum class PonStandard(
    val label: String,
    val overStrong: Double,
    val goodLow: Double,
    val marginalLow: Double,
    val dead: Double
) {
    GPON("GPON", -8.0, -24.0, -27.0, -30.0),
    EPON("EPON", -8.0, -24.0, -26.0, -29.0),
    XGPON("10G PON", -8.0, -28.0, -30.0, -32.0);

    val goodRange: String
        get() = String.format(Locale.US, "%.0f ~ %.0f dBm", overStrong, goodLow)
}

data class FiberVerdict(
    val level: Level,
    val title: String,
    val detail: String,
    val advice: String
)

/** 光链路预算输入。 */
data class BudgetInput(
    val txPower: Double,
    val distanceKm: Double,
    val attenuationPerKm: Double,
    val splices: Int,
    val connectors: Int,
    val splitterLoss: Double,
    val margin: Double
)

data class BudgetLine(val label: String, val loss: Double)

data class BudgetResult(
    val lines: List<BudgetLine>,
    val totalLoss: Double,
    val rxPower: Double
)

/**
 * 光功率与链路预算的纯算法集合：无 Android 依赖，可直接在 JVM 单测中验证。
 */
object FiberMath {

    fun dbmToMw(dbm: Double): Double = 10.0.pow(dbm / 10.0)

    fun mwToDbm(mw: Double): Double = if (mw <= 0.0) Double.NEGATIVE_INFINITY else 10.0 * log10(mw)

    fun judgeRx(dbm: Double, standard: PonStandard): FiberVerdict = when {
        dbm > standard.overStrong -> FiberVerdict(
            level = Level.STRONG,
            title = "光功率过强",
            detail = "实测 %.2f dBm，高于 %.0f dBm".format(Locale.US, dbm, standard.overStrong),
            advice = "加装光衰减器（一般 3~5 dB），并检查是否距离 OLT 过近或分光比过小；长时间过强会损伤光模块。"
        )

        dbm >= standard.goodLow -> FiberVerdict(
            level = Level.GOOD,
            title = "光功率正常",
            detail = "实测 %.2f dBm，处于 ${standard.goodRange} 优良区间".format(Locale.US, dbm),
            advice = "链路正常，无需处理。登记实测值作为基线，便于后续对比劣化。"
        )

        dbm >= standard.marginalLow -> FiberVerdict(
            level = Level.MARGINAL,
            title = "光功率临界",
            detail = "实测 %.2f dBm，低于 %.0f dBm 的良好门限".format(Locale.US, dbm, standard.goodLow),
            advice = "可用但余量不足：清洁法兰与尾纤端面，检查弯曲半径与接头，必要时重做熔接或调整分光比。"
        )

        dbm >= standard.dead -> FiberVerdict(
            level = Level.WEAK,
            title = "光功率偏弱",
            detail = "实测 %.2f dBm，接近接收灵敏度 %.0f dBm".format(Locale.US, dbm, standard.dead),
            advice = "易出现掉线/无法注册：用红光笔排查断点与弯折，测量各段损耗，重做熔接或更换尾纤。"
        )

        else -> FiberVerdict(
            level = Level.DEAD,
            title = "无光 / 链路中断",
            detail = "实测 %.2f dBm，低于接收灵敏度 %.0f dBm".format(Locale.US, dbm, standard.dead),
            advice = "先查光路：红光笔打光定位断点，检查皮线是否被压断、分光器端口是否插错、法兰是否松脱。"
        )
    }

    fun budget(input: BudgetInput): BudgetResult {
        val lines = mutableListOf<BudgetLine>()
        lines.add(BudgetLine("光纤衰减（${"%.2f".format(Locale.US, input.distanceKm)} km）", input.distanceKm * input.attenuationPerKm))
        lines.add(BudgetLine("熔接点 × ${input.splices}", input.splices * 0.1))
        lines.add(BudgetLine("活动连接器 × ${input.connectors}", input.connectors * 0.5))
        lines.add(BudgetLine("分光器插入损耗", input.splitterLoss))
        lines.add(BudgetLine("设计富余量", input.margin))
        val total = lines.sumOf { it.loss }
        return BudgetResult(lines, total, input.txPower - total)
    }
}
