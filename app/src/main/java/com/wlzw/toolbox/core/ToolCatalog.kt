package com.wlzw.toolbox.core

import com.wlzw.toolbox.feature.tools.cable.CableSpecFragment
import com.wlzw.toolbox.feature.tools.cable.PinoutFragment
import com.wlzw.toolbox.feature.tools.field.DeviceRefFragment
import com.wlzw.toolbox.feature.tools.field.FaultGuideFragment
import com.wlzw.toolbox.feature.tools.field.UvcMonitorFragment
import com.wlzw.toolbox.feature.tools.field.WorkOrderFragment
import com.wlzw.toolbox.feature.tools.fiber.FiberBudgetFragment
import com.wlzw.toolbox.feature.tools.fiber.PowerConvertFragment
import com.wlzw.toolbox.feature.tools.network.DiagnoseFragment
import com.wlzw.toolbox.feature.tools.network.LatencyFragment
import com.wlzw.toolbox.feature.tools.network.SpeedTestFragment
import com.wlzw.toolbox.feature.tools.network.WifiInfoFragment

/**
 * 全部工具的唯一注册点。
 * 新增工具：在 feature/tools/<分类>/ 下实现 Fragment（继承 ToolFragment），然后在这里加一行 register。
 * 首页、搜索、路由会自动生效，无需改其它文件。
 */
object ToolCatalog {

    fun registerAll(registry: ToolRegistry) {
        // ---------------- 光纤 / 光功率 ----------------
        registry.register(
            ToolSpec(
                id = "power-convert",
                title = "光功率换算",
                summary = "dBm ↔ mW 换算与收光判定",
                category = ToolCategory.FIBER,
                keywords = listOf("dbm", "mw", "光功率", "光衰", "收光", "换算", "毫瓦"),
                factory = { PowerConvertFragment() }
            )
        )
        registry.register(
            ToolSpec(
                id = "fiber-budget",
                title = "光链路预算",
                summary = "按距离分光比推算收光",
                category = ToolCategory.FIBER,
                keywords = listOf("预算", "损耗", "分光器", "链路", "衰减", "估算"),
                factory = { FiberBudgetFragment() }
            )
        )

        // ---------------- 线缆 / 接线 ----------------
        registry.register(
            ToolSpec(
                id = "pinout",
                title = "网线线序",
                summary = "T568A/B 水晶头接线图",
                category = ToolCategory.CABLE,
                keywords = listOf("线序", "t568a", "t568b", "水晶头", "rj45", "压线", "网线"),
                factory = { PinoutFragment() }
            )
        )
        registry.register(
            ToolSpec(
                id = "cable-spec",
                title = "线缆速查",
                summary = "网线光纤接头与 PoE 规格",
                category = ToolCategory.CABLE,
                keywords = listOf("cat6", "cat5e", "光纤", "sc", "lc", "poe", "规格", "速率"),
                factory = { CableSpecFragment() }
            )
        )

        // ---------------- 网络测试 ----------------
        registry.register(
            ToolSpec(
                id = "latency",
                title = "延迟丢包",
                summary = "TCP 探测时延抖动与丢包",
                category = ToolCategory.NETWORK,
                keywords = listOf("ping", "延迟", "时延", "抖动", "丢包", "rtt"),
                factory = { LatencyFragment() }
            )
        )
        registry.register(
            ToolSpec(
                id = "speedtest",
                title = "宽带测速",
                summary = "吞吐实测 + WiFi 泡流量",
                category = ToolCategory.NETWORK,
                keywords = listOf("测速", "带宽", "速度", "下载", "上传", "mbps", "泡流量", "刷流量", "消耗流量"),
                factory = { SpeedTestFragment() }
            )
        )
        registry.register(
            ToolSpec(
                id = "diagnose",
                title = "一键体检",
                summary = "网关DNS外网六项排查",
                category = ToolCategory.NETWORK,
                keywords = listOf("体检", "诊断", "排查", "dns", "网关", "连通"),
                factory = { DiagnoseFragment() }
            )
        )
        registry.register(
            ToolSpec(
                id = "wifi-info",
                title = "WiFi 现场",
                summary = "信号信道速率与网关",
                category = ToolCategory.NETWORK,
                keywords = listOf("wifi", "无线", "信号", "信道", "ssid", "rssi", "覆盖"),
                factory = { WifiInfoFragment() }
            )
        )

        // ---------------- 现场办公 ----------------
        registry.register(
            ToolSpec(
                id = "workorder",
                title = "工单记录",
                summary = "客户信息与收光登记",
                category = ToolCategory.FIELD,
                keywords = listOf("工单", "记录", "客户", "sn", "账号", "现场"),
                factory = { WorkOrderFragment() }
            )
        )
        registry.register(
            ToolSpec(
                id = "fault-guide",
                title = "故障向导",
                summary = "按现象逐步定位故障",
                category = ToolCategory.FIELD,
                keywords = listOf("故障", "向导", "排查", "掉线", "红灯", "慢"),
                factory = { FaultGuideFragment() }
            )
        )
        registry.register(
            ToolSpec(
                id = "device-ref",
                title = "设备速查",
                summary = "光猫地址指示灯与端口",
                category = ToolCategory.FIELD,
                keywords = listOf("光猫", "默认地址", "密码", "指示灯", "pon", "vlan", "端口"),
                factory = { DeviceRefFragment() }
            )
        )
        registry.register(
            ToolSpec(
                id = "uvc-monitor",
                title = "USB 监视器",
                summary = "手机当 HDMI 采集屏",
                category = ToolCategory.FIELD,
                keywords = listOf("监视器", "屏幕", "采集卡", "hdmi", "uvc", "otg", "相机", "监看"),
                factory = { UvcMonitorFragment() }
            )
        )
    }
}
