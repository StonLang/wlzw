package com.wlzw.toolbox.uvc;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.os.SystemClock;

import com.wlzw.toolbox.uvc.FrameBufferPool;
import com.wlzw.toolbox.uvc.UvcFormat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * 监看渲染器：纹理上传 + 峰值对焦 / 斑马纹 / 伪彩 / 镜像 / 数字变焦，全部在片元着色器里完成。
 */
public final class MonitorRenderer implements GLSurfaceView.Renderer {

    public interface Callback {
        void onStats(float fps, float decodeMs, int width, int height);

        void onHistogram(int[] red, int[] green, int[] blue, int max);

        void onScreenshot(Bitmap bitmap);

        void onGlError(String message);
    }

    private static final String VERTEX_SHADER =
            "attribute vec2 aPos;\n"
                    + "attribute vec2 aUv;\n"
                    + "uniform vec2 uScale;\n"
                    + "varying vec2 vUv;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPos * uScale, 0.0, 1.0);\n"
                    + "  vUv = aUv;\n"
                    + "}\n";

    private static final String FRAGMENT_SHADER =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
                    + "precision highp float;\n"
                    + "#else\n"
                    + "precision mediump float;\n"
                    + "#endif\n"
                    + "varying vec2 vUv;\n"
                    + "uniform sampler2D uTex;\n"
                    + "uniform vec2 uTexel;\n"
                    + "uniform vec2 uScale;\n"
                    + "uniform vec2 uPan;\n"
                    + "uniform float uZoom;\n"
                    + "uniform float uMirrorH;\n"
                    + "uniform float uMirrorV;\n"
                    + "uniform float uPeaking;\n"
                    + "uniform float uZebraOn;\n"
                    + "uniform float uZebra;\n"
                    + "uniform float uFalseColor;\n"
                    + "float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }\n"
                    + "vec3 falseColor(float y) {\n"
                    + "  if (y < 0.05) return vec3(0.42, 0.05, 0.55);\n"
                    + "  if (y < 0.12) return vec3(0.05, 0.10, 0.90);\n"
                    + "  if (y < 0.25) return vec3(0.00, 0.65, 0.75);\n"
                    + "  if (y < 0.45) return vec3(0.00, 0.62, 0.16);\n"
                    + "  if (y < 0.60) return vec3(0.85, 0.85, 0.00);\n"
                    + "  if (y < 0.75) return vec3(0.95, 0.55, 0.00);\n"
                    + "  if (y < 0.90) return vec3(1.00, 0.55, 0.66);\n"
                    + "  return vec3(1.00, 0.05, 0.05);\n"
                    + "}\n"
                    + "void main() {\n"
                    + "  vec2 uv = vUv;\n"
                    + "  if (uMirrorH > 0.5) uv.x = 1.0 - uv.x;\n"
                    + "  if (uMirrorV > 0.5) uv.y = 1.0 - uv.y;\n"
                    + "  uv = (uv - 0.5) / uZoom + 0.5 + uPan;\n"
                    + "  if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {\n"
                    + "    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);\n"
                    + "    return;\n"
                    + "  }\n"
                    + "  vec3 c = texture2D(uTex, uv).rgb;\n"
                    + "  float l = luma(c);\n"
                    + "  if (uFalseColor > 0.5) {\n"
                    + "    c = falseColor(l);\n"
                    + "  } else if (uPeaking > 0.001) {\n"
                    + "    float ll = luma(texture2D(uTex, uv - vec2(uTexel.x, 0.0)).rgb);\n"
                    + "    float rr = luma(texture2D(uTex, uv + vec2(uTexel.x, 0.0)).rgb);\n"
                    + "    float uu = luma(texture2D(uTex, uv - vec2(0.0, uTexel.y)).rgb);\n"
                    + "    float dd = luma(texture2D(uTex, uv + vec2(0.0, uTexel.y)).rgb);\n"
                    + "    float gx = ll - rr;\n"
                    + "    float gy = uu - dd;\n"
                    + "    float edge = sqrt(gx * gx + gy * gy) * 5.0;\n"
                    + "    edge = smoothstep(0.05, 0.30, edge) * uPeaking;\n"
                    + "    c = mix(c, vec3(1.0, 0.82, 0.20), edge);\n"
                    + "  }\n"
                    + "  if (uZebraOn > 0.5 && l > uZebra) {\n"
                    + "    float s = mod(floor(gl_FragCoord.x * 0.5) + floor(gl_FragCoord.y * 0.5), 4.0);\n"
                    + "    if (s < 2.0) c = vec3(0.95, 0.85, 0.10);\n"
                    + "  }\n"
                    + "  gl_FragColor = vec4(c, 1.0);\n"
                    + "}\n";

    private static final float[] QUAD = {
            -1f, -1f, 0f, 1f,
            1f, -1f, 1f, 1f,
            -1f, 1f, 0f, 0f,
            1f, 1f, 1f, 0f
    };

    private final FrameDecoder decoder = new FrameDecoder();
    private final FrameBufferPool pool = FrameBufferPool.get();
    private final FloatBuffer quadBuffer;
    private final Object frameLock = new Object();

    private volatile Callback callback;

    private byte[] pendingData;
    private int pendingLength;
    private int pendingKind;
    private int pendingWidth;
    private int pendingHeight;

    private int program;
    private int aPos;
    private int aUv;
    private int uTex;
    private int uTexel;
    private int uScale;
    private int uPan;
    private int uZoom;
    private int uMirrorH;
    private int uMirrorV;
    private int uPeaking;
    private int uZebraOn;
    private int uZebra;
    private int uFalseColor;

    private int textureId;
    private int textureWidth;
    private int textureHeight;
    private int surfaceWidth;
    private int surfaceHeight;
    private int surfaceCreatedCount;
    private int textureReallocCount;
    private int avgR;
    private int avgG;
    private int avgB;
    private int configFixCount;
    private String lastFrameDesc = "";
    /** 协商得到的帧尺寸：宽高比固定用它，避免个别帧尺寸差异导致画面左右跳 */
    private int streamWidth;
    private int streamHeight;
    private float fitScaleX = 1f;
    private float fitScaleY = 1f;

    private volatile float peaking;
    private volatile float zebraThreshold = 0.85f;
    private volatile boolean zebraEnabled;
    private volatile boolean falseColorEnabled;
    private volatile boolean mirrorH;
    private volatile boolean mirrorV;
    private volatile float zoom = 1f;
    private volatile float panX;
    private volatile float panY;

    private boolean screenshotRequested;

    private volatile int decodeOkCount;
    private volatile int decodeFailCount;

    private long statsStart = SystemClock.elapsedRealtime();
    private int statsFrames;
    private long decodeTimeSum;
    private int histogramTick;
    private int[] histRed;
    private int[] histGreen;
    private int[] histBlue;

    public MonitorRenderer() {
        quadBuffer = ByteBuffer.allocateDirect(QUAD.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        quadBuffer.put(QUAD).position(0);
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    public void offerFrame(byte[] data, int length, int kind, int width, int height) {
        synchronized (frameLock) {
            if (pendingData != null) {
                pool.release(pendingData);
            }
            pendingData = data;
            pendingLength = length;
            pendingKind = kind;
            pendingWidth = width;
            pendingHeight = height;
        }
    }

    public void setPeaking(float strength) {
        peaking = Math.max(0f, Math.min(1f, strength));
    }

    public void setZebra(boolean enabled, float threshold) {
        zebraEnabled = enabled;
        zebraThreshold = Math.max(0.3f, Math.min(0.99f, threshold));
    }

    public void setFalseColor(boolean enabled) {
        falseColorEnabled = enabled;
    }

    public void setMirror(boolean horizontal, boolean vertical) {
        mirrorH = horizontal;
        mirrorV = vertical;
    }

    public void setZoom(float value, float panXValue, float panYValue) {
        zoom = Math.max(1f, Math.min(8f, value));
        panX = panXValue;
        panY = panYValue;
    }

    public float getFitScaleX() {
        return fitScaleX;
    }

    public float getFitScaleY() {
        return fitScaleY;
    }

    public int surfaceCreatedCount() {
        return surfaceCreatedCount;
    }

    public int textureReallocCount() {
        return textureReallocCount;
    }

    /** 最近一帧平均色，用于判断画面是否出现整体色偏。 */
    public String colorInfo() {
        return "R=" + avgR + " G=" + avgG + " B=" + avgB;
    }

    public String frameDesc() {
        return lastFrameDesc + " 转ARGB=" + configFixCount;
    }

    public void requestScreenshot() {
        screenshotRequested = true;
    }

    public int decodeOkCount() {
        return decodeOkCount;
    }

    public int decodeFailCount() {
        return decodeFailCount;
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        surfaceCreatedCount++;
        GLES20.glClearColor(0f, 0f, 0f, 1f);

        int vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
        if (vs == 0 || fs == 0) {
            return;
        }
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vs);
        GLES20.glAttachShader(program, fs);
        GLES20.glLinkProgram(program);
        int[] status = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0);
        if (status[0] != GLES20.GL_TRUE) {
            reportGlError("着色器链接失败：" + GLES20.glGetProgramInfoLog(program));
            program = 0;
            return;
        }

        aPos = GLES20.glGetAttribLocation(program, "aPos");
        aUv = GLES20.glGetAttribLocation(program, "aUv");
        uTex = GLES20.glGetUniformLocation(program, "uTex");
        uTexel = GLES20.glGetUniformLocation(program, "uTexel");
        uScale = GLES20.glGetUniformLocation(program, "uScale");
        uPan = GLES20.glGetUniformLocation(program, "uPan");
        uZoom = GLES20.glGetUniformLocation(program, "uZoom");
        uMirrorH = GLES20.glGetUniformLocation(program, "uMirrorH");
        uMirrorV = GLES20.glGetUniformLocation(program, "uMirrorV");
        uPeaking = GLES20.glGetUniformLocation(program, "uPeaking");
        uZebraOn = GLES20.glGetUniformLocation(program, "uZebraOn");
        uZebra = GLES20.glGetUniformLocation(program, "uZebra");
        uFalseColor = GLES20.glGetUniformLocation(program, "uFalseColor");

        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        textureId = tex[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        textureWidth = 0;
        textureHeight = 0;
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        surfaceWidth = width;
        surfaceHeight = height;
        GLES20.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        long decodeStart = SystemClock.elapsedRealtime();

        byte[] data;
        int length;
        int kind;
        int width;
        int height;
        synchronized (frameLock) {
            data = pendingData;
            length = pendingLength;
            kind = pendingKind;
            width = pendingWidth;
            height = pendingHeight;
            pendingData = null;
        }

        boolean fresh = false;
        if (data != null) {
            if (width > 0 && height > 0) {
                streamWidth = width;
                streamHeight = height;
            }
            Bitmap bitmap = null;
            try {
                bitmap = decoder.decode(data, length, kind, width, height);
            } catch (Throwable t) {
                reportGlError("解码异常：" + t.getMessage());
            } finally {
                pool.release(data);
            }
            if (bitmap != null && !bitmap.isRecycled()) {
                uploadTexture(bitmap);
                fresh = true;
                decodeOkCount++;
                if (++histogramTick % 4 == 0) {
                    computeHistogram(bitmap);
                }
            } else {
                decodeFailCount++;
            }
        }

        drawScene();

        if (screenshotRequested) {
            screenshotRequested = false;
            captureFramebuffer();
        }

        if (fresh) {
            decodeTimeSum += SystemClock.elapsedRealtime() - decodeStart;
            statsFrames++;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - statsStart >= 700) {
            float seconds = (now - statsStart) / 1000f;
            float fps = statsFrames / seconds;
            float decodeMs = statsFrames > 0 ? (decodeTimeSum / (float) statsFrames) : 0f;
            Callback cb = callback;
            if (cb != null) {
                cb.onStats(fps, decodeMs, textureWidth, textureHeight);
                if (histRed != null) {
                    cb.onHistogram(histRed, histGreen, histBlue, 0);
                }
            }
            statsStart = now;
            statsFrames = 0;
            decodeTimeSum = 0;
        }
    }

    private void uploadTexture(Bitmap bitmap) {
        if (textureId == 0) {
            return;
        }
        Bitmap source = bitmap;
        if (bitmap.getConfig() != Bitmap.Config.ARGB_8888) {
            // 格式必须与纹理内部格式一致，否则颜色通道错位（偏蓝）
            Bitmap converted = bitmap.copy(Bitmap.Config.ARGB_8888, false);
            if (converted != null) {
                source = converted;
                configFixCount++;
            }
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
        if (source.getWidth() != textureWidth || source.getHeight() != textureHeight) {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, source, 0);
            textureWidth = source.getWidth();
            textureHeight = source.getHeight();
            textureReallocCount++;
        } else {
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, source);
        }
        lastFrameDesc = source.getWidth() + "x" + source.getHeight() + " "
                + source.getConfig();
    }

    private void drawScene() {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (program == 0 || textureId == 0 || textureWidth == 0 || surfaceWidth == 0) {
            return;
        }

        float viewAspect = surfaceWidth / (float) surfaceHeight;
        int aspectW = streamWidth > 0 ? streamWidth : textureWidth;
        int aspectH = streamHeight > 0 ? streamHeight : textureHeight;
        float imageAspect = aspectW / (float) Math.max(1, aspectH);
        float sx = 1f;
        float sy = 1f;
        if (imageAspect > viewAspect) {
            sy = viewAspect / imageAspect;
        } else {
            sx = imageAspect / viewAspect;
        }
        fitScaleX = sx;
        fitScaleY = sy;

        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
        GLES20.glUniform1i(uTex, 0);
        GLES20.glUniform2f(uTexel, 1f / textureWidth, 1f / textureHeight);
        GLES20.glUniform2f(uScale, sx, sy);
        GLES20.glUniform2f(uPan, panX, panY);
        GLES20.glUniform1f(uZoom, zoom);
        GLES20.glUniform1f(uMirrorH, mirrorH ? 1f : 0f);
        GLES20.glUniform1f(uMirrorV, mirrorV ? 1f : 0f);
        GLES20.glUniform1f(uPeaking, peaking);
        GLES20.glUniform1f(uZebraOn, zebraEnabled ? 1f : 0f);
        GLES20.glUniform1f(uZebra, zebraThreshold);
        GLES20.glUniform1f(uFalseColor, falseColorEnabled ? 1f : 0f);

        quadBuffer.position(0);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quadBuffer);
        GLES20.glEnableVertexAttribArray(aPos);
        quadBuffer.position(2);
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, quadBuffer);
        GLES20.glEnableVertexAttribArray(aUv);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aUv);
    }

    private void computeHistogram(Bitmap bitmap) {
        int stepX = Math.max(1, bitmap.getWidth() / 192);
        int stepY = Math.max(1, bitmap.getHeight() / 108);
        int[] red = new int[64];
        int[] green = new int[64];
        int[] blue = new int[64];
        int rowWidth = bitmap.getWidth();
        int[] row = new int[rowWidth];
        long sumR = 0;
        long sumG = 0;
        long sumB = 0;
        int samples = 0;
        for (int y = 0; y < bitmap.getHeight(); y += stepY) {
            try {
                bitmap.getPixels(row, 0, rowWidth, 0, y, rowWidth, 1);
            } catch (Exception e) {
                return;
            }
            for (int x = 0; x < rowWidth; x += stepX) {
                int pixel = row[x];
                red[((pixel >> 16) & 0xff) >> 2]++;
                green[((pixel >> 8) & 0xff) >> 2]++;
                blue[(pixel & 0xff) >> 2]++;
                sumR += (pixel >> 16) & 0xff;
                sumG += (pixel >> 8) & 0xff;
                sumB += pixel & 0xff;
                samples++;
            }
        }
        if (samples > 0) {
            avgR = (int) (sumR / samples);
            avgG = (int) (sumG / samples);
            avgB = (int) (sumB / samples);
        }
        histRed = red;
        histGreen = green;
        histBlue = blue;
    }

    private void captureFramebuffer() {
        Callback cb = callback;
        if (cb == null || surfaceWidth <= 0 || surfaceHeight <= 0) {
            return;
        }
        int w = surfaceWidth;
        int h = surfaceHeight;
        ByteBuffer buffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
        GLES20.glFinish();
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer);

        IntBuffer ints = buffer.asIntBuffer();
        int[] flipped = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int abgr = ints.get((h - 1 - y) * w + x);
                int r = abgr & 0xff;
                int g = (abgr >> 8) & 0xff;
                int b = (abgr >> 16) & 0xff;
                flipped[y * w + x] = 0xff000000 | (r << 16) | (g << 8) | b;
            }
        }

        Bitmap full = Bitmap.createBitmap(flipped, w, h, Bitmap.Config.ARGB_8888);
        int imageW = Math.round(w * fitScaleX);
        int imageH = Math.round(h * fitScaleY);
        if (imageW > 1 && imageH > 1 && (imageW < w || imageH < h)) {
            int left = (w - imageW) / 2;
            int top = (h - imageH) / 2;
            Bitmap cropped = Bitmap.createBitmap(full, left, top, imageW, imageH);
            full.recycle();
            cb.onScreenshot(cropped);
        } else {
            cb.onScreenshot(full);
        }
    }

    private int compile(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] != GLES20.GL_TRUE) {
            reportGlError("着色器编译失败：" + GLES20.glGetShaderInfoLog(shader));
            GLES20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }

    private void reportGlError(String message) {
        Callback cb = callback;
        if (cb != null) {
            cb.onGlError(message);
        }
    }
}
