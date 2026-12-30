package com.wlzw.toolbox.uvc;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import com.wlzw.toolbox.uvc.UvcFormat;

/**
 * 把采集到的原始帧解码成 Bitmap（复用缓冲，避免每帧分配）。
 */
public final class FrameDecoder {

    private static final String TAG = "FrameDecoder";

    private final BitmapFactory.Options options = new BitmapFactory.Options();
    private Bitmap yuyvBitmap;
    private int[] yuyvPixels;

    public Bitmap decode(byte[] data, int length, int kind, int width, int height) {
        if (kind == UvcFormat.KIND_YUYV) {
            return decodeYuyv(data, length, width, height);
        }
        return decodeJpeg(data, length);
    }

    private Bitmap decodeJpeg(byte[] data, int length) {
        int start = 0;
        int end = length;
        // 部分采集卡会在帧首带少量垃圾字节，定位真正的 SOI
        while (start + 1 < end && !((data[start] & 0xff) == 0xFF && (data[start + 1] & 0xff) == 0xD8)) {
            start++;
        }
        if (start + 3 >= end) {
            return null;
        }

        options.inJustDecodeBounds = true;
        options.inBitmap = null;
        BitmapFactory.decodeByteArray(data, start, end - start, options);
        int w = options.outWidth;
        int h = options.outHeight;
        if (w <= 0 || h <= 0) {
            return null;
        }

        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inMutable = false;
        options.inSampleSize = 1;
        // 不复用 inBitmap：不同子采样/量化表的帧写进同一缓冲会出现整体色偏（偏蓝），
        // 表现为正常帧与变色帧交替。
        options.inBitmap = null;

        Bitmap bmp = null;
        try {
            bmp = BitmapFactory.decodeByteArray(data, start, end - start, options);
        } catch (Exception e) {
            Log.w(TAG, "jpeg decode failed", e);
            return null;
        }
        return bmp;
    }

    private Bitmap decodeYuyv(byte[] data, int length, int width, int height) {
        int pixelCount = width * height;
        if (width <= 0 || height <= 0 || length < pixelCount * 2) {
            return null;
        }
        if (yuyvPixels == null || yuyvPixels.length != pixelCount) {
            yuyvPixels = new int[pixelCount];
        }
        int[] out = yuyvPixels;
        int src = 0;
        int dst = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x += 2) {
                if (src + 3 >= length) {
                    break;
                }
                int y0 = data[src] & 0xff;
                int u = (data[src + 1] & 0xff) - 128;
                int y1 = data[src + 2] & 0xff;
                int v = (data[src + 3] & 0xff) - 128;
                src += 4;

                int c0 = (y0 - 16) * 298 + 128;
                int c1 = (y1 - 16) * 298 + 128;
                int rv = 409 * v;
                int gu = -100 * u;
                int gv = -208 * v;
                int bu = 516 * u;

                out[dst++] = 0xff000000
                        | (clamp((c0 + rv) >> 8) << 16)
                        | (clamp((c0 + gu + gv) >> 8) << 8)
                        | clamp((c0 + bu) >> 8);
                if (x + 1 < width) {
                    out[dst++] = 0xff000000
                            | (clamp((c1 + rv) >> 8) << 16)
                            | (clamp((c1 + gu + gv) >> 8) << 8)
                            | clamp((c1 + bu) >> 8);
                }
            }
        }

        if (yuyvBitmap == null || yuyvBitmap.getWidth() != width || yuyvBitmap.getHeight() != height) {
            yuyvBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        }
        yuyvBitmap.setPixels(out, 0, width, 0, 0, width, height);
        return yuyvBitmap;
    }

    private static int clamp(int v) {
        if (v < 0) {
            return 0;
        }
        if (v > 255) {
            return 255;
        }
        return v;
    }
}
