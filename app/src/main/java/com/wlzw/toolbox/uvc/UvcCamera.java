package com.wlzw.toolbox.uvc;

import android.hardware.usb.UsbDeviceConnection;
import android.util.Log;

import java.util.Arrays;

/**
 * UVC 视频流会话：格式协商（Probe / Commit）+ bulk 取流 + 帧重组。
 *
 * 只使用 bulk 传输，因此不需要 root，也不依赖 native 库。
 */
public final class UvcCamera {

    private static final String TAG = "UvcCamera";

    private static final int CTRL_TIMEOUT_MS = 1000;
    private static final int BULK_TIMEOUT_MS = 200;
    private static final int VS_PROBE_CONTROL = 0x01;
    private static final int VS_COMMIT_CONTROL = 0x02;
    private static final int MAX_FRAME_BYTES = 32 * 1024 * 1024;

    public interface FrameListener {
        /**
         * 一帧完整数据。data 由 FrameBufferPool 提供，消费方解码后必须归还。
         */
        void onFrame(byte[] data, int length, int kind, int width, int height);
    }

    public interface ErrorListener {
        void onStreamError(String message);
    }

    private final UvcDeviceSetup setup;
    private final FrameBufferPool pool = FrameBufferPool.get();
    private UsbDeviceConnection connection;

    private Thread readerThread;
    private volatile boolean streaming;
    private UvcIsoStream isoStream;
    private int isoAltIndex;
    private FrameListener activeListener;
    private Thread decodeThread;
    private final Object frameLock = new Object();
    private byte[] pendingFrame;
    private int pendingLength;
    private volatile boolean decodeRunning;

    private int width;
    private int height;
    private int kind;
    private int maxFrameSize;
    private int maxPayload = 16384;
    private int actualInterval;

    // ---- 诊断信息（屏幕内可见，便于无 adb 时定位问题） ----
    private volatile String configureInfo = "尚未协商";
    private volatile int payloadCount;
    private volatile int byteCount;
    private volatile int frameCount;
    private volatile int bulkFailCount;
    private volatile int bulkResult;
    private volatile String firstPayloadHex = "";
    private volatile String streamError = "";

    public String configureInfo() {
        return configureInfo;
    }

    public int payloadCount() {
        UvcIsoStream iso = isoStream;
        return iso != null ? (int) iso.counters()[0] : payloadCount;
    }

    public int byteCount() {
        UvcIsoStream iso = isoStream;
        return iso != null ? (int) iso.counters()[1] : byteCount;
    }

    public int frameCount() {
        UvcIsoStream iso = isoStream;
        return iso != null ? (int) iso.counters()[2] : frameCount;
    }

    public int bulkFailCount() {
        UvcIsoStream iso = isoStream;
        return iso != null ? (int) iso.counters()[3] : bulkFailCount;
    }

    /** 因 ERR 位或数据不完整被丢弃的帧数。 */
    public int badFrameCount() {
        UvcIsoStream iso = isoStream;
        return iso != null ? (int) iso.counters()[4] : 0;
    }

    public int bulkResult() {
        return bulkResult;
    }

    public String firstPayloadHex() {
        UvcIsoStream iso = isoStream;
        if (iso != null) {
            String hex = iso.firstHex();
            if (!hex.isEmpty()) {
                return hex;
            }
        }
        return firstPayloadHex;
    }

    public String streamError() {
        return streamError;
    }

    public int maxPayload() {
        return maxPayload;
    }

    public UvcCamera(UvcDeviceSetup setup) {
        this.setup = setup;
    }

    public boolean open(UsbDeviceConnection conn) {
        this.connection = conn;
        boolean streamClaimed;
        try {
            streamClaimed = conn.claimInterface(
                    setup.streamIdleAlt != null ? setup.streamIdleAlt : setup.streamAlt, true);
        } catch (Exception e) {
            Log.w(TAG, "claim streaming interface failed", e);
            streamClaimed = false;
        }
        if (!streamClaimed) {
            try {
                streamClaimed = conn.claimInterface(setup.streamAlt, true);
            } catch (Exception e) {
                Log.w(TAG, "force claim failed", e);
            }
        }
        if (setup.controlInterface != null) {
            try {
                conn.claimInterface(setup.controlInterface, true);
            } catch (Exception e) {
                Log.w(TAG, "claim control interface failed (ignored)", e);
            }
        }
        return streamClaimed;
    }

    /**
     * Probe + Commit 指定格式，成功后流参数写入 width / height 等字段。
     */
    public boolean configure(UvcFormat format, UvcFormat.Frame frame, int interval) {
        if (connection == null || format == null || frame == null) {
            return false;
        }
        this.width = frame.width;
        this.height = frame.height;
        this.kind = format.kind;

        if (setup.streamIdleAlt != null && setup.streamIdleAlt != setup.streamAlt) {
            try {
                connection.setInterface(setup.streamIdleAlt);
            } catch (Exception e) {
                Log.w(TAG, "reset alt setting failed", e);
            }
        }

        int wIndex = setup.streamAlt.getId();
        byte[] probe = new byte[26];
        int probeRead = getCur(VS_PROBE_CONTROL, probe, probe.length, wIndex);
        if (probeRead < 26) {
            probeRead = getCur(VS_PROBE_CONTROL, probe, probe.length, 1);
        }
        if (probeRead < 26) {
            Arrays.fill(probe, (byte) 0);
        }

        probe[2] = (byte) format.formatIndex;
        probe[3] = (byte) frame.frameIndex;
        put32(probe, 4, interval);

        if (getU32(probe, 18) <= 0) {
            put32(probe, 18, Math.max(frame.width * frame.height * 3, 1 << 20));
        }
        if (getU32(probe, 22) <= 0) {
            put32(probe, 22, 16384);
        }

        // 先带 bmHint=dwFrameInterval 提交；失败再退回 bmHint=0（部分采集卡只接受后者）
        put16(probe, 0, 1);
        int setResult = setCur(VS_PROBE_CONTROL, probe, probe.length, wIndex);
        if (setResult < 0) {
            put16(probe, 0, 0);
            setResult = setCur(VS_PROBE_CONTROL, probe, probe.length, wIndex);
        }
        if (setResult < 0) {
            configureInfo = format.name + " " + width + "x" + height
                    + "\nPROBE 写失败 set=" + setResult + " wIndex=" + wIndex
                    + "\nprobe 读=" + probeRead + "B";
            Log.w(TAG, "SET_CUR probe failed");
            return false;
        }

        byte[] committed = new byte[26];
        int read = getCur(VS_PROBE_CONTROL, committed, committed.length, wIndex);
        byte[] toCommit;
        if (read >= 26) {
            toCommit = committed;
            actualInterval = (int) getU32(committed, 4);
            maxFrameSize = (int) getU32(committed, 18);
            maxPayload = (int) getU32(committed, 22);
        } else {
            toCommit = probe;
            actualInterval = interval;
            maxFrameSize = (int) getU32(probe, 18);
            maxPayload = (int) getU32(probe, 22);
        }

        int commitResult = setCur(VS_COMMIT_CONTROL, toCommit, toCommit.length, wIndex);
        if (commitResult < 0) {
            configureInfo = format.name + " " + width + "x" + height
                    + "\nCOMMIT 失败=" + commitResult + " wIndex=" + wIndex
                    + "\nprobe 读=" + probeRead + "B set=" + setResult;
            Log.w(TAG, "SET_CUR commit failed");
            return false;
        }

        if (maxFrameSize <= 0 || maxFrameSize > MAX_FRAME_BYTES) {
            maxFrameSize = Math.max(frame.width * frame.height * 3, 1 << 20);
        }
        if (maxPayload <= 0 || maxPayload > (1 << 20)) {
            maxPayload = 16384;
        }
        configureInfo = format.name + " id=" + format.formatIndex + "/" + frame.frameIndex
                + " " + width + "x" + height
                + "\nprobe读=" + probeRead + "B set=" + setResult + " commit=" + commitResult
                + "\niv=" + actualInterval + " maxFrame=" + maxFrameSize
                + " maxPayload=" + maxPayload + " wIndex=" + wIndex;
        Log.i(TAG, "configured " + format.name + " " + width + "x" + height
                + " interval=" + actualInterval + " maxFrame=" + maxFrameSize
                + " maxPayload=" + maxPayload);
        return true;
    }

    public boolean start(FrameListener listener) {
        return start(listener, null);
    }

    public boolean start(FrameListener listener, ErrorListener errorListener) {
        if (connection == null) {
            return false;
        }
        activeListener = listener;
        isoAltIndex = 0;
        if (!selectAlternate()) {
            Log.w(TAG, "setInterface failed");
            configureInfo = configureInfo + "\nsetInterface(alt) 失败";
            return false;
        }
        if (setup.isIso) {
            return startIso(listener);
        }
        resetCounters();
        streaming = true;
        readerThread = new Thread(() -> readLoop(listener, errorListener), "uvc-reader");
        readerThread.start();
        return true;
    }

    /** 等时设备：控制传输仍走 Java，数据流交给 native usbfs。 */
    private boolean startIso(FrameListener listener) {
        resetCounters();
        int fd = connection.getFileDescriptor();
        if (fd < 0) {
            streamError = "getFileDescriptor 返回无效值";
            return false;
        }
        UvcDeviceSetup.AltOption option = currentAltOption();
        int endpoint = option != null ? option.endpoint.getAddress()
                : setup.streamEndpoint.getAddress();
        int packetSize = option != null ? option.packetSize
                : (setup.isoPacketSize > 0 ? setup.isoPacketSize : 3072);

        isoStream = new UvcIsoStream((data, length) -> {
            // 取流线程绝不能阻塞：只替换“最新帧”，由解码线程异步消费
            synchronized (frameLock) {
                pendingFrame = data;
                pendingLength = length;
                frameLock.notifyAll();
            }
        });
        startDecodeThread();
        boolean ok = isoStream.start(fd, endpoint, packetSize, 16, 16, kind, width, height);
        if (!ok) {
            stopDecodeThread();
            String error = isoStream.lastError();
            streamError = error.isEmpty() ? "native 等时收流启动失败" : error;
            isoStream = null;
            return false;
        }
        streaming = true;
        return true;
    }

    private void startDecodeThread() {
        if (decodeRunning) {
            return;
        }
        decodeRunning = true;
        decodeThread = new Thread(() -> {
            while (decodeRunning) {
                byte[] data;
                int length;
                synchronized (frameLock) {
                    while (decodeRunning && pendingFrame == null) {
                        try {
                            frameLock.wait(200);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                    if (!decodeRunning) {
                        return;
                    }
                    data = pendingFrame;
                    length = pendingLength;
                    pendingFrame = null;
                }
                FrameListener listener = activeListener;
                if (listener != null && data != null) {
                    frameCount++;
                    listener.onFrame(data, length, kind, width, height);
                }
            }
        }, "uvc-decode");
        decodeThread.start();
    }

    private void stopDecodeThread() {
        decodeRunning = false;
        synchronized (frameLock) {
            pendingFrame = null;
            frameLock.notifyAll();
        }
        Thread thread = decodeThread;
        decodeThread = null;
        if (thread != null) {
            try {
                thread.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** 依次切换等时 alt（包大小 5120→3072→800），用于排除 alt 与实际带宽不匹配。 */
    public boolean switchIsoAlt() {
        if (!setup.isIso || setup.altOptions.size() <= 1 || connection == null) {
            return false;
        }
        // 只能选每微帧容量 >= 协商 maxPayload 的 alt，否则设备发不出数据必然丢包
        int next = isoAltIndex;
        for (int i = 0; i < setup.altOptions.size(); i++) {
            next = (next + 1) % setup.altOptions.size();
            if (setup.altOptions.get(next).packetSize >= maxPayload) {
                break;
            }
            if (next == isoAltIndex) {
                return false;
            }
        }
        if (next == isoAltIndex) {
            return false;
        }
        isoAltIndex = next;
        UvcIsoStream old = isoStream;
        if (old != null) {
            old.stop();
            isoStream = null;
        }
        UvcDeviceSetup.AltOption option = currentAltOption();
        if (option == null) {
            return false;
        }
        try {
            if (!connection.setInterface(option.iface)) {
                streamError = "setInterface(alt=" + option.iface.getAlternateSetting() + ") 失败";
                return false;
            }
        } catch (Exception e) {
            streamError = "setInterface(alt) 异常：" + e.getMessage();
            return false;
        }
        return startIso(activeListener);
    }

    private UvcDeviceSetup.AltOption currentAltOption() {
        if (setup.altOptions.isEmpty()) {
            return null;
        }
        return setup.altOptions.get(Math.min(isoAltIndex, setup.altOptions.size() - 1));
    }

    public String modeInfo() {
        if (!setup.isIso) {
            return "bulk  ep=0x" + Integer.toHexString(setup.streamEndpoint.getAddress())
                    + " pkt=" + setup.streamEndpoint.getMaxPacketSize();
        }
        UvcDeviceSetup.AltOption option = currentAltOption();
        return "等时 alt=" + (option != null ? option.iface.getAlternateSetting() : 0)
                + " ep=0x" + Integer.toHexString(option != null
                        ? option.endpoint.getAddress() : setup.streamEndpoint.getAddress())
                + " pkt=" + (option != null ? option.packetSize : setup.isoPacketSize)
                + " 尝试 " + (isoAltIndex + 1) + "/" + Math.max(1, setup.altOptions.size());
    }

    private void resetCounters() {
        payloadCount = 0;
        byteCount = 0;
        frameCount = 0;
        bulkFailCount = 0;
        bulkResult = 0;
        firstPayloadHex = "";
        streamError = "";
    }

    public void stop() {
        streaming = false;
        UvcIsoStream iso = isoStream;
        if (iso != null) {
            String error = iso.lastError();
            if (error != null && !error.isEmpty()) {
                streamError = error;
            }
            iso.stop();
            isoStream = null;
        }
        streaming = false;
        stopDecodeThread();
        Thread t = readerThread;
        readerThread = null;
        if (t != null) {
            try {
                t.join(1000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (connection != null && setup.streamIdleAlt != null
                && setup.streamIdleAlt != setup.streamAlt) {
            try {
                connection.setInterface(setup.streamIdleAlt);
            } catch (Exception ignored) {
                // 设备可能已经拔出，忽略
            }
        }
    }

    public void close() {
        stop();
        if (connection != null) {
            try {
                connection.releaseInterface(setup.streamAlt);
            } catch (Exception ignored) {
                // ignore
            }
            try {
                connection.close();
            } catch (Exception ignored) {
                // ignore
            }
            connection = null;
        }
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int kind() {
        return kind;
    }

    public int interval() {
        return actualInterval;
    }

    private boolean selectAlternate() {
        try {
            if (connection.setInterface(setup.streamAlt)) {
                return true;
            }
        } catch (Exception e) {
            Log.w(TAG, "setInterface alt failed", e);
        }
        try {
            connection.claimInterface(setup.streamAlt, true);
            return connection.setInterface(setup.streamAlt);
        } catch (Exception e) {
            Log.w(TAG, "setInterface alt retry failed", e);
            return false;
        }
    }

    private void readLoop(FrameListener listener, ErrorListener errorListener) {
        // 缓冲区必须 >= 设备声明的最大 payload，否则一次传输会被拆开，payload 头解析会错位
        int bulkSize = Math.max(16 * 1024, Math.min(256 * 1024, maxPayload));
        byte[] buf = new byte[bulkSize];
        byte[] acc = new byte[Math.max(maxFrameSize, 256 * 1024)];
        int accLen = 0;
        int lastFid = -1;
        int failures = 0;

        while (streaming) {
            int n;
            try {
                n = connection.bulkTransfer(setup.streamEndpoint, buf, buf.length, BULK_TIMEOUT_MS);
            } catch (Exception e) {
                n = -1;
            }
            if (!streaming) {
                break;
            }
            if (n <= 0) {
                bulkFailCount++;
                if (++failures > 150) {
                    String msg = "视频流中断（连续 " + failures + " 次无数据）";
                    streamError = msg;
                    Log.w(TAG, msg);
                    if (errorListener != null) {
                        errorListener.onStreamError(msg);
                    }
                    break;
                }
                continue;
            }
            failures = 0;
            bulkResult = n;
            payloadCount++;
            byteCount += n;
            if (firstPayloadHex.isEmpty()) {
                firstPayloadHex = hex(buf, Math.min(n, 16));
            }

            int headerLen = 0;
            int headerInfo = 0;
            if (n >= 2) {
                headerLen = buf[0] & 0xff;
                headerInfo = buf[1] & 0xff;
            }
            if (headerLen < 2 || headerLen >= n) {
                headerLen = 0;
            }
            int dataOffset = headerLen;
            int dataLen = n - headerLen;
            if (dataLen <= 0) {
                continue;
            }
            boolean eof = (headerInfo & 0x02) != 0;
            int fid = headerInfo & 0x01;

            if (kind == UvcFormat.KIND_YUYV) {
                if (accLen + dataLen > acc.length) {
                    acc = Arrays.copyOf(acc, accLen + dataLen + 4096);
                }
                System.arraycopy(buf, dataOffset, acc, accLen, dataLen);
                accLen += dataLen;
                int need = width * height * 2;
                if (accLen >= need) {
                    dispatch(acc, need, listener);
                    int leftover = accLen - need;
                    if (leftover > 0) {
                        System.arraycopy(acc, need, acc, 0, leftover);
                    }
                    accLen = leftover;
                }
            } else {
                if (accLen > 0 && fid != lastFid) {
                    accLen = 0;
                }
                lastFid = fid;
                if (accLen + dataLen > acc.length) {
                    if (accLen + dataLen > MAX_FRAME_BYTES) {
                        accLen = 0;
                        continue;
                    }
                    acc = Arrays.copyOf(acc, accLen + dataLen);
                }
                System.arraycopy(buf, dataOffset, acc, accLen, dataLen);
                accLen += dataLen;
                if (eof || endsWithJpegEoi(acc, accLen)) {
                    dispatch(acc, accLen, listener);
                    accLen = 0;
                }
            }
        }
    }

    private void dispatch(byte[] source, int length, FrameListener listener) {
        byte[] out = pool.acquire(length);
        System.arraycopy(source, 0, out, 0, length);
        frameCount++;
        if (listener != null) {
            listener.onFrame(out, length, kind, width, height);
        } else {
            pool.release(out);
        }
    }

    private static String hex(byte[] data, int length) {
        StringBuilder sb = new StringBuilder(length * 3);
        for (int i = 0; i < length; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            int v = data[i] & 0xff;
            if (v < 16) {
                sb.append('0');
            }
            sb.append(Integer.toHexString(v));
        }
        return sb.toString();
    }

    private static boolean endsWithJpegEoi(byte[] data, int length) {
        return length >= 2
                && (data[length - 2] & 0xff) == 0xFF
                && (data[length - 1] & 0xff) == 0xD9;
    }

    private int getCur(int selector, byte[] data, int length, int wIndex) {
        return controlIn(0x81, selector, data, length, wIndex);
    }

    private int setCur(int selector, byte[] data, int length, int wIndex) {
        return controlOut(0x01, selector, data, length, wIndex);
    }

    private int controlIn(int request, int selector, byte[] data, int length, int wIndex) {
        int r = -1;
        try {
            r = connection.controlTransfer(0xA1, request, selector << 8, wIndex, data, length,
                    CTRL_TIMEOUT_MS);
        } catch (Exception e) {
            Log.w(TAG, "controlTransfer in failed", e);
        }
        if (r < 0 && wIndex != 1) {
            try {
                r = connection.controlTransfer(0xA1, request, selector << 8, 1, data, length,
                        CTRL_TIMEOUT_MS);
            } catch (Exception e) {
                Log.w(TAG, "controlTransfer in retry failed", e);
            }
        }
        return r;
    }

    private int controlOut(int request, int selector, byte[] data, int length, int wIndex) {
        int r = -1;
        try {
            r = connection.controlTransfer(0x21, request, selector << 8, wIndex, data, length,
                    CTRL_TIMEOUT_MS);
        } catch (Exception e) {
            Log.w(TAG, "controlTransfer out failed", e);
        }
        if (r < 0 && wIndex != 1) {
            try {
                r = connection.controlTransfer(0x21, request, selector << 8, 1, data, length,
                        CTRL_TIMEOUT_MS);
            } catch (Exception e) {
                Log.w(TAG, "controlTransfer out retry failed", e);
            }
        }
        return r;
    }

    private static void put16(byte[] b, int off, int value) {
        b[off] = (byte) (value & 0xff);
        b[off + 1] = (byte) ((value >> 8) & 0xff);
    }

    private static void put32(byte[] b, int off, int value) {
        b[off] = (byte) (value & 0xff);
        b[off + 1] = (byte) ((value >> 8) & 0xff);
        b[off + 2] = (byte) ((value >> 16) & 0xff);
        b[off + 3] = (byte) ((value >> 24) & 0xff);
    }

    private static long getU32(byte[] b, int off) {
        if (off + 4 > b.length) {
            return 0;
        }
        return (b[off] & 0xffL)
                | ((b[off + 1] & 0xffL) << 8)
                | ((b[off + 2] & 0xffL) << 16)
                | ((b[off + 3] & 0xffL) << 24);
    }
}
