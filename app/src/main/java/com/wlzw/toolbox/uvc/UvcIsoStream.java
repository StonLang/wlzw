package com.wlzw.toolbox.uvc;

/**
 * 原生等时（isochronous）收流：Android 的 Java USB API 不支持等时传输，
 * 只能通过 usbfs 的 URB_ISOCHRONOUS 自己收包，并在 native 侧完成 payload 头解析与帧重组。
 */
public final class UvcIsoStream {

    public interface FrameSink {
        void onFrame(byte[] data, int length);
    }

    static {
        System.loadLibrary("uvc_iso");
    }

    private final FrameSink sink;
    private long handle;

    public UvcIsoStream(FrameSink sink) {
        this.sink = sink;
    }

    /** 供 native 线程回调，勿直接调用。 */
    @SuppressWarnings("unused")
    private void onFrame(byte[] data, int length) {
        if (data != null && length > 0) {
            sink.onFrame(data, length);
        }
    }

    public boolean start(int fd, int endpoint, int packetSize, int packetsPerUrb, int urbCount,
                         int kind, int width, int height) {
        if (handle != 0) {
            stop();
        }
        handle = nativeStart(fd, endpoint, packetSize, packetsPerUrb, urbCount,
                kind, width, height, this);
        return handle != 0;
    }

    public void stop() {
        if (handle != 0) {
            nativeStop(handle);
            handle = 0;
        }
    }

    /** {payloads, bytes, frames, urbErrors, badFrames} */
    public long[] counters() {
        long[] out = new long[5];
        if (handle != 0) {
            nativeCounters(handle, out);
        }
        return out;
    }

    public String lastError() {
        if (handle == 0) {
            return "";
        }
        String error = nativeLastError(handle);
        return error == null ? "" : error;
    }

    /** 首包前 16 字节，用于判断 payload 是否带头。 */
    public String firstHex() {
        if (handle == 0) {
            return "";
        }
        String hex = nativeFirstHex(handle);
        return hex == null ? "" : hex.trim();
    }

    private native long nativeStart(int fd, int endpoint, int packetSize, int packetsPerUrb,
                                    int urbCount, int kind, int width, int height, Object sink);

    private native void nativeStop(long handle);

    private native void nativeCounters(long handle, long[] out);

    private native String nativeFirstHex(long handle);

    private native String nativeLastError(long handle);
}
