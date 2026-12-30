package com.wlzw.toolbox.uvc;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个 UVC 视频流格式（MJPEG / YUY2 / H.264）及其下的帧描述符。
 */
public final class UvcFormat {

    public static final int KIND_MJPEG = 1;
    public static final int KIND_YUYV = 2;
    public static final int KIND_H264 = 3;

    public final int formatIndex;
    public final int kind;
    public final String name;
    public final List<Frame> frames = new ArrayList<>();

    public UvcFormat(int formatIndex, int kind, String name) {
        this.formatIndex = formatIndex;
        this.kind = kind;
        this.name = name;
    }

    public static final class Frame {

        public final int frameIndex;
        public final int width;
        public final int height;
        /** 帧间隔，单位 100ns，升序（索引 0 帧率最高）。 */
        public final int[] intervals;

        public Frame(int frameIndex, int width, int height, int[] intervals) {
            this.frameIndex = frameIndex;
            this.width = width;
            this.height = height;
            this.intervals = (intervals != null && intervals.length > 0)
                    ? intervals : new int[]{333333};
        }

        public int fastestInterval() {
            return intervals[0];
        }

        public String label() {
            return width + "x" + height + " @" + Math.round(10000000f / fastestInterval()) + "fps";
        }
    }
}
