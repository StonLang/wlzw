package com.wlzw.toolbox.uvc;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;

import java.util.ArrayList;
import java.util.List;

/**
 * 从一个 USB 设备里挑出可用的 UVC 视频流通路。
 *
 * 优先 bulk（Java 层可直接收流）；若只有等时端点（如 MS2109 采集卡），
 * 则标记为 isIso，由 native 层走 usbfs 的 URB_ISOCHRONOUS 收流。
 */
public final class UvcDeviceSetup {

    public final UsbDevice device;
    public final UsbInterface controlInterface;
    /** 视频流接口的 alt 0（无端点），协商控制请求时要先切回它。 */
    public final UsbInterface streamIdleAlt;
    /** 带视频流入端点的 alt setting。 */
    public final UsbInterface streamAlt;
    /** 视频流 IN 端点（bulk 或 isochronous）。 */
    public final UsbEndpoint streamEndpoint;
    public final boolean isIso;
    public final int isoPacketSize;
    /** 打开设备后由 loadFormats() 填充。 */
    public final List<UvcFormat> formats = new ArrayList<>();
    /** 视频流接口的各个 alt 选项（包大小降序），等时模式下用于自动轮换试探。 */
    public final List<AltOption> altOptions = new ArrayList<>();
    private final int streamingInterfaceId;

    public static final class AltOption {
        public final UsbInterface iface;
        public final UsbEndpoint endpoint;
        /** 每个微帧（125us）真正能承载的字节数，已解码 wMaxPacketSize 的高带宽倍数。 */
        public final int packetSize;
        public final int rawMaxPacketSize;

        AltOption(UsbInterface iface, UsbEndpoint endpoint, int rawMaxPacketSize) {
            this.iface = iface;
            this.endpoint = endpoint;
            this.rawMaxPacketSize = rawMaxPacketSize;
            this.packetSize = perMicroframeBytes(rawMaxPacketSize);
        }
    }

    /**
     * 解码 wMaxPacketSize。
     * 高速等时端点：bits[10:0] 是单个包大小，bits[12:11] 是每微帧额外事务数，
     * 真实容量 = 包大小 × (倍数 + 1)。例如 0x1400 = 1024 × 3 = 3072。
     */
    static int perMicroframeBytes(int raw) {
        if (raw <= 1024) {
            return raw;
        }
        int payload = raw & 0x7FF;
        int multiplier = (raw >> 11) & 0x3;
        if (payload == 0) {
            return raw;
        }
        return payload * (multiplier + 1);
    }

    private UvcDeviceSetup(UsbDevice device, UsbInterface controlInterface, UsbInterface idleAlt,
                           UsbInterface streamAlt, UsbEndpoint streamEndpoint, boolean isIso,
                           int isoPacketSize, int streamingInterfaceId) {
        this.device = device;
        this.controlInterface = controlInterface;
        this.streamIdleAlt = idleAlt;
        this.streamAlt = streamAlt;
        this.streamEndpoint = streamEndpoint;
        this.isIso = isIso;
        this.isoPacketSize = isoPacketSize;
        this.streamingInterfaceId = streamingInterfaceId;
    }

    /**
     * 读取原始描述符，解析出可用的 video streaming 格式。
     * 必须在 UsbDeviceConnection 打开之后调用（Android 只在该对象上暴露原始描述符）。
     */
    public int loadFormats(UsbDeviceConnection connection) {
        formats.clear();
        if (connection == null) {
            return 0;
        }
        byte[] raw;
        try {
            raw = connection.getRawDescriptors();
        } catch (Exception e) {
            return 0;
        }
        formats.addAll(UvcDescriptorParser.parse(raw, streamingInterfaceId));
        return formats.size();
    }

    public static UvcDeviceSetup resolve(UsbDevice device) {
        if (device == null || device.getInterfaceCount() == 0) {
            return null;
        }

        UsbInterface control = null;
        int bulkId = -1;
        int bulkPacket = -1;
        int isoId = -1;
        int isoPacket = -1;

        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface itf = device.getInterface(i);
            if (itf.getInterfaceClass() != UsbConstants.USB_CLASS_VIDEO) {
                continue;
            }
            if (itf.getInterfaceSubclass() == 1) {
                if (control == null && itf.getAlternateSetting() == 0) {
                    control = itf;
                }
            } else if (itf.getInterfaceSubclass() == 2) {
                for (int e = 0; e < itf.getEndpointCount(); e++) {
                    UsbEndpoint ep = itf.getEndpoint(e);
                    if (ep.getDirection() != UsbConstants.USB_DIR_IN) {
                        continue;
                    }
                    if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK
                            && ep.getMaxPacketSize() > bulkPacket) {
                        bulkPacket = ep.getMaxPacketSize();
                        bulkId = itf.getId();
                    } else if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_ISOC
                            && ep.getMaxPacketSize() > isoPacket) {
                        isoPacket = ep.getMaxPacketSize();
                        isoId = itf.getId();
                    }
                }
            }
        }

        boolean isIso;
        int chosenId;
        int chosenPacket;
        if (bulkId >= 0) {
            isIso = false;
            chosenId = bulkId;
            chosenPacket = bulkPacket;
        } else if (isoId >= 0) {
            isIso = true;
            chosenId = isoId;
            chosenPacket = isoPacket;
        } else {
            return null;
        }

        UsbInterface idleAlt = null;
        UsbInterface streamAlt = null;
        UsbEndpoint streamEndpoint = null;

        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface itf = device.getInterface(i);
            if (itf.getId() != chosenId) {
                continue;
            }
            if (itf.getAlternateSetting() == 0) {
                idleAlt = itf;
            }
            for (int e = 0; e < itf.getEndpointCount(); e++) {
                UsbEndpoint ep = itf.getEndpoint(e);
                if (ep.getDirection() != UsbConstants.USB_DIR_IN) {
                    continue;
                }
                boolean wanted = isIso
                        ? ep.getType() == UsbConstants.USB_ENDPOINT_XFER_ISOC
                        : ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK;
                if (wanted && (streamEndpoint == null
                        || ep.getMaxPacketSize() > streamEndpoint.getMaxPacketSize())) {
                    streamEndpoint = ep;
                    streamAlt = itf;
                }
            }
        }

        if (streamAlt == null || streamEndpoint == null) {
            return null;
        }

        UvcDeviceSetup setup = new UvcDeviceSetup(device, control, idleAlt, streamAlt,
                streamEndpoint, isIso, isIso ? perMicroframeBytes(chosenPacket) : 0, chosenId);

        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface itf = device.getInterface(i);
            if (itf.getId() != chosenId) {
                continue;
            }
            UsbEndpoint best = null;
            for (int e = 0; e < itf.getEndpointCount(); e++) {
                UsbEndpoint ep = itf.getEndpoint(e);
                if (ep.getDirection() != UsbConstants.USB_DIR_IN) {
                    continue;
                }
                boolean wanted = isIso
                        ? ep.getType() == UsbConstants.USB_ENDPOINT_XFER_ISOC
                        : ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK;
                if (wanted && (best == null || ep.getMaxPacketSize() > best.getMaxPacketSize())) {
                    best = ep;
                }
            }
            if (best != null) {
                setup.altOptions.add(new AltOption(itf, best, best.getMaxPacketSize()));
            }
        }
        setup.altOptions.sort((a, b) -> Integer.compare(b.packetSize, a.packetSize));
        return setup;
    }
}
