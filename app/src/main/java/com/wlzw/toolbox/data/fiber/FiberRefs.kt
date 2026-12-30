package com.wlzw.toolbox.data.fiber

/** 光纤/光功率参考数据（只读，纯 Kotlin，不含任何 Android 依赖）。 */
object FiberRefs {

    /** 分光器典型插入损耗（dB，含连接器，工程估值）。 */
    val splitters: List<Pair<String, Double>> = listOf(
        "不分光" to 0.0,
        "1:2" to 3.6,
        "1:4" to 7.3,
        "1:8" to 10.5,
        "1:16" to 13.7,
        "1:32" to 16.9,
        "1:64" to 20.5
    )

    /** 波长与光纤衰减系数（dB/km，G.652D 常规值）。 */
    val wavelengths: List<Pair<String, Double>> = listOf(
        "1310nm" to 0.35,
        "1490nm" to 0.28,
        "1550nm" to 0.22,
        "1625nm" to 0.25
    )

    /** 单个熔接点损耗估计（dB）。 */
    const val SPLICE_LOSS = 0.1

    /** 单个活动连接器损耗估计（dB）。 */
    const val CONNECTOR_LOSS = 0.5

    /** 设计富余量（老化、弯曲、温度变化），工程常规取 3 dB。 */
    const val DESIGN_MARGIN = 3.0
}
