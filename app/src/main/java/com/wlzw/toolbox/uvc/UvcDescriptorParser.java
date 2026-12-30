package com.wlzw.toolbox.uvc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 解析 USB 原始描述符，恢复 UVC 视频流接口（VS）支持的格式与帧描述符。
 *
 * Android 的 usb_host API 不暴露 class-specific 描述符，只能自己扫原始描述符块。
 */
public final class UvcDescriptorParser {

    private static final int DT_INTERFACE = 0x04;
    private static final int CS_INTERFACE = 0x24;
    private static final int VS_FORMAT_UNCOMPRESSED = 0x04;
    private static final int VS_FRAME_UNCOMPRESSED = 0x05;
    private static final int VS_FORMAT_MJPEG = 0x06;
    private static final int VS_FRAME_MJPEG = 0x07;
    private static final int VS_FORMAT_FRAME_BASED = 0x0A;
    private static final int VS_FRAME_FRAME_BASED = 0x0B;
    private static final int VS_FRAME_H264 = 0x0E;

    private UvcDescriptorParser() {
    }

    public static List<UvcFormat> parse(byte[] raw, int streamingInterfaceNumber) {
        List<UvcFormat> found = new ArrayList<>();
        if (raw == null || raw.length < 18) {
            return found;
        }

        int off = raw[0] & 0xff;
        int ifaceNum = -1;
        int ifaceClass = -1;
        int ifaceSub = -1;
        UvcFormat current = null;

        while (off + 2 <= raw.length) {
            int len = raw[off] & 0xff;
            if (len < 2 || off + len > raw.length) {
                break;
            }
            int type = raw[off + 1] & 0xff;

            if (type == DT_INTERFACE && len >= 9) {
                ifaceNum = raw[off + 2] & 0xff;
                ifaceClass = raw[off + 5] & 0xff;
                ifaceSub = raw[off + 6] & 0xff;
                current = null;
            } else if (type == CS_INTERFACE && ifaceClass == 14 && ifaceSub == 2
                    && ifaceNum == streamingInterfaceNumber && len >= 4) {
                int sub = raw[off + 2] & 0xff;
                switch (sub) {
                    case VS_FORMAT_MJPEG:
                        current = new UvcFormat(raw[off + 3] & 0xff, UvcFormat.KIND_MJPEG, "MJPEG");
                        found.add(current);
                        break;
                    case VS_FORMAT_UNCOMPRESSED:
                        current = new UvcFormat(raw[off + 3] & 0xff, UvcFormat.KIND_YUYV, "YUY2");
                        found.add(current);
                        break;
                    case VS_FORMAT_FRAME_BASED: {
                        String guid = guidPrefix(raw, off + 5, len - 5);
                        int kind = "H264".equals(guid) ? UvcFormat.KIND_H264 : UvcFormat.KIND_MJPEG;
                        current = new UvcFormat(raw[off + 3] & 0xff, kind,
                                guid.isEmpty() ? "FRAME" : guid);
                        found.add(current);
                        break;
                    }
                    case VS_FRAME_UNCOMPRESSED:
                    case VS_FRAME_MJPEG:
                    case VS_FRAME_FRAME_BASED:
                    case VS_FRAME_H264: {
                        if (current != null && len >= 26) {
                            FrameInfo info = parseFrame(raw, off, len);
                            if (info != null) {
                                current.frames.add(info.frame);
                            }
                        }
                        break;
                    }
                    default:
                        break;
                }
            }
            off += len;
        }

        List<UvcFormat> result = new ArrayList<>();
        for (UvcFormat f : found) {
            if (f.frames.isEmpty()) {
                continue;
            }
            f.frames.sort((a, b) -> Integer.compare(b.width * b.height, a.width * a.height));
            result.add(f);
        }
        return result;
    }

    private static final class FrameInfo {
        final UvcFormat.Frame frame;

        FrameInfo(UvcFormat.Frame frame) {
            this.frame = frame;
        }
    }

    private static FrameInfo parseFrame(byte[] raw, int off, int len) {
        int frameIndex = raw[off + 3] & 0xff;
        int width = u16(raw, off + 5);
        int height = u16(raw, off + 7);
        if (width <= 0 || height <= 0 || width > 8192 || height > 8192) {
            return null;
        }

        int intervalCount = raw[off + 25] & 0xff;
        List<Integer> values = new ArrayList<>();

        if (intervalCount == 0 && len >= 38) {
            long min = u32(raw, off + 26);
            long max = u32(raw, off + 30);
            long step = u32(raw, off + 34);
            if (step <= 0) {
                step = 333333;
            }
            if (max < min) {
                max = min;
            }
            for (long v = min; v <= max && values.size() < 32; v += step) {
                values.add((int) v);
            }
        } else {
            int n = Math.min(intervalCount, Math.max(0, (len - 26) / 4));
            for (int i = 0; i < n; i++) {
                values.add((int) u32(raw, off + 26 + i * 4));
            }
        }

        if (values.isEmpty()) {
            return null;
        }

        int[] intervals = new int[values.size()];
        for (int i = 0; i < intervals.length; i++) {
            intervals[i] = values.get(i);
        }
        Arrays.sort(intervals);
        return new FrameInfo(new UvcFormat.Frame(frameIndex, width, height, intervals));
    }

    private static String guidPrefix(byte[] raw, int off, int available) {
        if (available < 4) {
            return "";
        }
        StringBuilder sb = new StringBuilder(4);
        for (int i = 0; i < 4; i++) {
            char c = (char) (raw[off + i] & 0xff);
            if (c < 0x20 || c > 0x7e) {
                return "";
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static int u16(byte[] b, int off) {
        if (off + 2 > b.length) {
            return 0;
        }
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8);
    }

    private static long u32(byte[] b, int off) {
        if (off + 4 > b.length) {
            return 0;
        }
        return (b[off] & 0xffL)
                | ((b[off + 1] & 0xffL) << 8)
                | ((b[off + 2] & 0xffL) << 16)
                | ((b[off + 3] & 0xffL) << 24);
    }
}
