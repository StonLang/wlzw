package com.wlzw.toolbox.data.fault

/** 故障排查决策树（纯数据）。options 为空表示叶子节点，展示 advice。 */
data class FaultNode(
    val id: String,
    val question: String,
    val options: List<FaultOption> = emptyList(),
    val advice: List<String> = emptyList(),
    val toolId: String? = null,
    val toolLabel: String? = null
)

data class FaultOption(val label: String, val next: String)

object FaultTree {

    /** 首页快捷入口（客户报障的常见描述）。 */
    val roots: List<Pair<String, String>> = listOf(
        "完全上不了网" to "no-net",
        "网速慢" to "slow",
        "频繁掉线" to "drop",
        "WiFi 信号差" to "wifi-weak",
        "光猫亮红灯" to "los"
    )

    private val nodes: List<FaultNode> = listOf(
        FaultNode(
            id = "no-net",
            question = "光猫 PON 灯当前是什么状态？",
            options = listOf(
                FaultOption("常亮", "no-net-pon-ok"),
                FaultOption("闪烁", "no-net-pon-blink"),
                FaultOption("熄灭 / LOS 红灯", "los")
            )
        ),
        FaultNode(
            id = "no-net-pon-ok",
            question = "光猫下面的电脑/手机能否正常获取 IP 或拨号成功？",
            options = listOf(
                FaultOption("能拿到 IP，但网页打不开", "dns"),
                FaultOption("拿不到 IP / 拨号失败", "dhcp")
            )
        ),
        FaultNode(
            id = "dns",
            question = "判定：DNS 解析异常",
            advice = listOf(
                "在光猫/路由器核对 DNS 配置，临时改为 114.114.114.114 或 223.5.5.5 复测",
                "用「一键体检」确认解析耗时与外网连通性",
                "检查终端是否设置了代理、Hosts 或第三方 DNS 软件"
            ),
            toolId = "diagnose",
            toolLabel = "打开一键体检"
        ),
        FaultNode(
            id = "dhcp",
            question = "判定：无法获取地址 / 拨号失败",
            advice = listOf(
                "确认路由器 WAN 口接光猫 LAN1（千兆口），LAN 口不要误插",
                "核对 PPPoE 账号密码（含 @ 后缀）与 VLAN 设置",
                "重启光猫，观察是否仍拿不到地址；必要时恢复出厂后重新下发"
            ),
            toolId = "diagnose",
            toolLabel = "打开一键体检"
        ),
        FaultNode(
            id = "no-net-pon-blink",
            question = "判定：PON 闪烁（光猫未注册）",
            advice = listOf(
                "先测收光功率：低于 -27 dBm 多为光衰过大",
                "核对 ONU SN 是否已在 OLT 授权（工单/网管）",
                "检查分光器端口与尾纤是否插错、法兰是否松脱"
            ),
            toolId = "power-convert",
            toolLabel = "打开光功率判定"
        ),
        FaultNode(
            id = "slow",
            question = "是全部设备慢，还是只有一台设备慢？",
            options = listOf(
                FaultOption("全部设备都慢", "slow-all"),
                FaultOption("只有一台设备慢", "slow-one")
            )
        ),
        FaultNode(
            id = "slow-all",
            question = "「宽带测速」下行速率是否达到签约带宽的 70% 以上？",
            options = listOf(
                FaultOption("达标", "slow-wifi"),
                FaultOption("不达标", "slow-line")
            )
        ),
        FaultNode(
            id = "slow-wifi",
            question = "判定：带宽达标，问题多在 WiFi 侧",
            advice = listOf(
                "引导使用 5 GHz 频段，近场优先；2.4G 仅用于远场/穿墙",
                "检查路由器是否为百兆口、网线是否只接了 4 芯（百兆）",
                "调整路由器摆放到开阔高处，远离金属箱与承重墙"
            ),
            toolId = "wifi-info",
            toolLabel = "查看 WiFi 现场信息"
        ),
        FaultNode(
            id = "slow-line",
            question = "判定：线路/光路侧不达标",
            advice = listOf(
                "用网线直连光猫 LAN1 复测，排除路由器与 WiFi 瓶颈",
                "检查光猫温度、LAN 口协商速率是否为 1000M",
                "核对签约带宽与实际套餐，必要时测收光功率判断光衰"
            ),
            toolId = "speedtest",
            toolLabel = "打开宽带测速"
        ),
        FaultNode(
            id = "slow-one",
            question = "判定：单终端侧问题",
            advice = listOf(
                "确认该终端 WiFi 频段与协议（老设备仅 2.4G/802.11n）",
                "关闭后台下载、系统更新与云备份",
                "用「延迟丢包」对比该终端与其他终端的时延差异"
            ),
            toolId = "latency",
            toolLabel = "打开延迟丢包"
        ),
        FaultNode(
            id = "drop",
            question = "掉线时光猫 PON 灯是否同步异常？",
            options = listOf(
                FaultOption("PON 会闪或熄灭", "drop-pon"),
                FaultOption("PON 一直常亮", "drop-lan")
            )
        ),
        FaultNode(
            id = "drop-pon",
            question = "判定：光路侧掉线",
            advice = listOf(
                "测收光功率，临界值（-24 ~ -27 dBm）易随温度波动掉线",
                "清洁法兰与尾纤端面，检查皮线是否被门压、弯折半径过小",
                "更换尾纤后复测，仍不稳则排查分光器与主干光缆"
            ),
            toolId = "power-convert",
            toolLabel = "打开光功率判定"
        ),
        FaultNode(
            id = "drop-lan",
            question = "判定：内网/路由器侧掉线",
            advice = listOf(
                "检查路由器负载、散热与固件，观察掉线时是否伴随重启",
                "排查内网 IP 冲突（同网段存在两台 DHCP 服务器）",
                "2.4G 干扰严重时切换信道或改用 5G 复测"
            ),
            toolId = "latency",
            toolLabel = "打开延迟丢包"
        ),
        FaultNode(
            id = "wifi-weak",
            question = "判定：WiFi 覆盖不足",
            advice = listOf(
                "AP/路由器放置在高处中央，避开金属弱电箱与承重墙",
                "2.4G 优先使用 1/6/11 信道，避免与邻居重叠",
                "大面积户型加 AP 或 Mesh，优先有线回程，避免无线中继"
            ),
            toolId = "wifi-info",
            toolLabel = "查看 WiFi 现场信息"
        ),
        FaultNode(
            id = "los",
            question = "判定：LOS 红灯（收不到光）",
            advice = listOf(
                "用红光笔在皮线端打光，沿路查看断点/压折/水晶头（冷接子）异常",
                "检查法兰是否松脱、分光器端口是否插错",
                "确认分光器该端口有光；主干断缆需上报线路维护"
            ),
            toolId = "power-convert",
            toolLabel = "打开光功率判定"
        )
    )

    fun find(id: String): FaultNode? = nodes.firstOrNull { it.id == id }
}
