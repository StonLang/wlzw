package com.wlzw.toolbox.uvc;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * 帧缓冲池：采集线程取缓冲，渲染线程解码后归还，避免每帧 new byte[] 造成的 GC 抖动。
 */
public final class FrameBufferPool {

    private static final FrameBufferPool INSTANCE = new FrameBufferPool();

    public static FrameBufferPool get() {
        return INSTANCE;
    }

    private final ArrayDeque<byte[]> free = new ArrayDeque<>();
    private static final int MAX_KEEP = 4;

    private FrameBufferPool() {
    }

    public synchronized byte[] acquire(int minLength) {
        for (Iterator<byte[]> it = free.iterator(); it.hasNext(); ) {
            byte[] buf = it.next();
            if (buf.length >= minLength) {
                it.remove();
                return buf;
            }
        }
        return new byte[Math.max(minLength, 1)];
    }

    public synchronized void release(byte[] buf) {
        if (buf == null) {
            return;
        }
        if (free.size() < MAX_KEEP) {
            free.addLast(buf);
        }
    }
}
