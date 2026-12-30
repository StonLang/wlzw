package com.wlzw.toolbox.uvc

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager

/**
 * USB 监视器启动前检查：把"进不去"的各种原因一次列清楚，
 * 避免点按钮后界面一闪而过、用户不知道哪一步不满足。
 */
object UvcPreflight {

    data class Check(
        val name: String,
        val ok: Boolean,
        val detail: String,
        /** 是否阻断进入监视器（未授权不阻断，进入后系统会弹授权框）。 */
        val blocking: Boolean = true
    )

    fun run(context: Context): List<Check> {
        val checks = mutableListOf<Check>()

        val hasHost = context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
        checks += Check(
            name = "USB Host 支持",
            ok = hasHost,
            detail = if (hasHost) "系统支持 OTG/USB Host" else "该机型不支持 USB Host，无法接采集卡"
        )

        val usb = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        checks += Check(
            name = "USB 服务",
            ok = usb != null,
            detail = if (usb != null) "可用" else "无法获取 UsbManager（系统异常）"
        )

        val devices: List<UsbDevice> = runCatching { usb?.deviceList?.values?.toList().orEmpty() }
            .getOrDefault(emptyList())

        checks += Check(
            name = "已连接 USB 设备",
            ok = devices.isNotEmpty(),
            detail = if (devices.isEmpty()) {
                "未检测到设备：确认 OTG 线插紧、采集卡已通电，部分手机需在设置里打开 OTG"
            } else {
                devices.joinToString("；") { device ->
                    "${device.productName ?: "未知设备"}（${device.vendorId.toString(16)}:" +
                        "${device.productId.toString(16)}）"
                }
            }
        )

        val uvcDevice = devices.firstOrNull { device ->
            runCatching { UvcDeviceSetup.resolve(device) != null }.getOrDefault(false)
        }
        checks += Check(
            name = "UVC 视频设备",
            ok = uvcDevice != null,
            detail = when {
                uvcDevice != null -> "识别到 UVC 视频设备，可进入监视器"
                devices.isEmpty() -> "未插设备，无法判断"
                else -> "插着的设备不是 UVC 视频类（可能只提供音频/存储功能，或采集卡未输出 HDMI）"
            }
        )

        if (uvcDevice != null) {
            val granted = runCatching { usb?.hasPermission(uvcDevice) == true }.getOrDefault(false)
            checks += Check(
                name = "USB 授权",
                ok = granted,
                detail = if (granted) "已授权" else "尚未授权：进入后请在系统弹窗点「允许」",
                blocking = false
            )
        }

        return checks
    }

    fun blockingFailure(checks: List<Check>): Check? =
        checks.firstOrNull { it.blocking && !it.ok }
}
