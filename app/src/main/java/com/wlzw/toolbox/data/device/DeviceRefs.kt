package com.wlzw.toolbox.data.device

/** 光猫/设备速查参考（内容为经验值，界面需提示"仅供参考，以现网为准"）。 */
object DeviceRefs {

    data class Group(val title: String, val rows: List<Pair<String, String>>)

    val groups: List<Group> = listOf(
        Group(
            "常见光猫管理地址",
            listOf(
                "华为 HG8145V5" to "192.168.100.1｜telecomadmin / nE7jA%5m（电信定制）",
                "华为 HG8546M" to "192.168.100.1｜telecomadmin / admintelecom",
                "中兴 F660 / F760" to "192.168.1.1｜admin / admin（普通账号）",
                "烽火 HG260GS" to "192.168.1.1｜admin / admin",
                "贝尔 悦me 系列" to "192.168.1.1｜useradmin / 见机身标签",
                "天邑 TEWA-700G" to "192.168.1.1｜useradmin / 见机身标签",
                "通用原则" to "以机身背面标签为准；超管账号各省定制不同"
            )
        ),
        Group(
            "光猫指示灯含义",
            listOf(
                "电源 POWER" to "常亮=供电正常；不亮=电源适配器或光猫故障",
                "PON" to "常亮=已注册成功；闪烁=正在注册/未授权；熄灭=光路无信号",
                "LOS" to "红灯闪烁=收不到光（断纤/光衰过大/分光器错口）",
                "LAN1~4" to "常亮=已连接；闪烁=有数据；不亮=网线未插好或设备关机",
                "WLAN / WiFi" to "常亮或闪烁=无线已开启并有数据",
                "电话 PHONE" to "常亮=语音注册成功；闪烁=正在注册"
            )
        ),
        Group(
            "PON 状态与处置",
            listOf(
                "PON 常亮 + 网正常" to "链路正常，直接测速验收",
                "PON 闪烁" to "未注册：核对 SN 授权、光功率是否达标、分光器端口是否正确",
                "PON 熄灭 + LOS 红灯" to "无光：红光笔找断点，检查皮线、法兰、分光器",
                "PON 常亮但拨号失败" to "多为账号/密码、VLAN、欠费问题，查 WAN 连接状态"
            )
        ),
        Group(
            "常用端口",
            listOf(
                "53" to "DNS",
                "67 / 68" to "DHCP",
                "80 / 443" to "HTTP / HTTPS 管理页面",
                "161 / 162" to "SNMP（网管）",
                "1812 / 1813" to "RADIUS 认证/计费",
                "5060" to "SIP 语音",
                "8291" to "MikroTik 管理",
                "8080 / 3128" to "HTTP 代理"
            )
        ),
        Group(
            "VLAN 参考（各地不同，仅作排查线索）",
            listOf(
                "电信上网" to "常见 VLAN 41",
                "电信 IPTV" to "常见 VLAN 43 / 45",
                "电信语音" to "常见 VLAN 46",
                "联通 / 移动" to "各省差异大，以工单或网管配置为准"
            )
        )
    )
}
