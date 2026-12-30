package com.wlzw.toolbox.data.cable

/** 线缆与接线参考数据（纯 Kotlin，颜色以十六进制字符串存放，UI 层负责解析）。 */
object CableRefs {

    data class Wire(
        val pin: Int,
        val name: String,
        val baseHex: String,
        val stripeHex: String?,
        val usage: String
    )

    val t568b: List<Wire> = listOf(
        Wire(1, "白橙", "#FFFFFF", "#F59E0B", "发送 TX+"),
        Wire(2, "橙", "#F97316", null, "发送 TX-"),
        Wire(3, "白绿", "#FFFFFF", "#22C55E", "接收 RX+"),
        Wire(4, "蓝", "#2563EB", null, "百兆空闲 / 千兆双向 / 电话"),
        Wire(5, "白蓝", "#FFFFFF", "#2563EB", "百兆空闲 / 千兆双向 / 电话"),
        Wire(6, "绿", "#16A34A", null, "接收 RX-"),
        Wire(7, "白棕", "#FFFFFF", "#92400E", "千兆双向 / PoE 负极"),
        Wire(8, "棕", "#92400E", null, "千兆双向 / PoE 负极")
    )

    val t568a: List<Wire> = listOf(
        Wire(1, "白绿", "#FFFFFF", "#22C55E", "发送 TX+"),
        Wire(2, "绿", "#16A34A", null, "发送 TX-"),
        Wire(3, "白橙", "#FFFFFF", "#F59E0B", "接收 RX+"),
        Wire(4, "蓝", "#2563EB", null, "百兆空闲 / 千兆双向 / 电话"),
        Wire(5, "白蓝", "#FFFFFF", "#2563EB", "百兆空闲 / 千兆双向 / 电话"),
        Wire(6, "橙", "#F97316", null, "接收 RX-"),
        Wire(7, "白棕", "#FFFFFF", "#92400E", "千兆双向 / PoE 负极"),
        Wire(8, "棕", "#92400E", null, "千兆双向 / PoE 负极")
    )

    data class SpecGroup(val title: String, val rows: List<Pair<String, String>>)

    val specs: List<SpecGroup> = listOf(
        SpecGroup(
            "双绞线（网线）",
            listOf(
                "Cat5e" to "100 MHz｜1 Gbps ≤100 m｜百兆/千兆入户常用",
                "Cat6" to "250 MHz｜1 Gbps ≤100 m（55 m 内可 10G）｜带十字骨架",
                "Cat6a" to "500 MHz｜10 Gbps ≤100 m｜屏蔽，机房/长距",
                "Cat7" to "600 MHz｜10 Gbps ≤100 m｜双层屏蔽，S/FTP",
                "Cat8" to "2000 MHz｜40 Gbps ≤30 m｜数据中心短距"
            )
        ),
        SpecGroup(
            "光纤",
            listOf(
                "G.652D 单模" to "1310/1490/1550 nm｜衰减约 0.35/0.28/0.22 dB/km",
                "G.657A2 单模" to "弯曲不敏感｜入户皮线光缆主力型号",
                "OM3 多模" to "850 nm｜10G ≤300 m｜水蓝色外被",
                "OM4 多模" to "850 nm｜10G ≤550 m｜紫/水蓝色外被"
            )
        ),
        SpecGroup(
            "常见光纤接头",
            listOf(
                "SC" to "方形推拉卡扣｜光猫、分光器、皮线最常用",
                "LC" to "小型卡扣｜SFP 光模块、高密度 ODF",
                "FC" to "圆形螺纹｜ODF 架、光功率计测试口",
                "ST" to "圆形卡口｜老机房、部分多模链路"
            )
        ),
        SpecGroup(
            "PoE 供电标准",
            listOf(
                "802.3af (PoE)" to "端口 15.4 W｜受电设备 12.95 W",
                "802.3at (PoE+)" to "端口 30 W｜受电设备 25.5 W｜AP/摄像头常用",
                "802.3bt Type3" to "端口 60 W｜受电设备 51 W",
                "802.3bt Type4" to "端口 90 W｜受电设备 71 W",
                "供电芯序" to "1/2(+) 3/6(-) 或 4/5(+) 7/8(-)"
            )
        ),
        SpecGroup(
            "现场施工要点",
            listOf(
                "线序一致" to "两端同为 T568B（或同为 A）为直通线；一端 A 一端 B 为交叉线",
                "剥线长度" to "外被剥 15~20 mm，单芯留 12 mm 左右，避免裸露过多",
                "弯曲半径" to "网线 ≥4 倍线径；皮线光缆 ≥15 mm，禁死折",
                "最大长度" to "双绞线信道 ≤100 m；超五类以上建议 ≤90 m 更稳"
            )
        )
    )
}
