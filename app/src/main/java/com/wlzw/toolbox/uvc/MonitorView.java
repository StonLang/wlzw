package com.wlzw.toolbox.uvc;

import android.content.Context;
import android.opengl.GLSurfaceView;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

/**
 * 预览视图：承载 OpenGL 渲染，并处理双指缩放 / 单指平移 / 单击呼出控制面板。
 */
public class MonitorView extends GLSurfaceView {

    public interface TapListener {
        void onTap();
    }

    private final MonitorRenderer renderer;
    private final ScaleGestureDetector scaleDetector;
    private TapListener tapListener;

    private float zoom = 1f;
    private float panX;
    private float panY;
    private float lastX;
    private float lastY;
    private boolean moved;
    private final float touchSlop;

    public MonitorView(Context context) {
        this(context, null);
    }

    public MonitorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setEGLContextClientVersion(2);
        setPreserveEGLContextOnPause(true);
        renderer = new MonitorRenderer();
        setRenderer(renderer);
        // 只在有新帧/参数变化时渲染：避免空转，也减少重复交换缓冲带来的闪烁
        setRenderMode(RENDERMODE_WHEN_DIRTY);

        touchSlop = 6f * context.getResources().getDisplayMetrics().density;
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        setZoom(zoom * detector.getScaleFactor());
                        return true;
                    }
                });
    }

    public MonitorRenderer renderer() {
        return renderer;
    }

    public void setTapListener(TapListener listener) {
        this.tapListener = listener;
    }

    public void resetView() {
        zoom = 1f;
        panX = 0f;
        panY = 0f;
        pushTransform();
    }

    private void setZoom(float value) {
        zoom = Math.max(1f, Math.min(8f, value));
        if (zoom <= 1.001f) {
            panX = 0f;
            panY = 0f;
        }
        pushTransform();
    }

    private void pushTransform() {
        float limit = (1f - 1f / zoom) * 0.5f;
        panX = Math.max(-limit, Math.min(limit, panX));
        panY = Math.max(-limit, Math.min(limit, panY));
        renderer.setZoom(zoom, panX, panY);
        requestRender();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                moved = false;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                moved = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() == 1 && zoom > 1.001f) {
                    float dx = event.getX() - lastX;
                    float dy = event.getY() - lastY;
                    if (Math.abs(dx) + Math.abs(dy) > touchSlop) {
                        moved = true;
                    }
                    float quadWidth = Math.max(1f, getWidth() * renderer.getFitScaleX());
                    float quadHeight = Math.max(1f, getHeight() * renderer.getFitScaleY());
                    panX -= dx / (quadWidth * zoom);
                    panY -= dy / (quadHeight * zoom);
                    lastX = event.getX();
                    lastY = event.getY();
                    pushTransform();
                }
                break;
            case MotionEvent.ACTION_UP:
                if (!moved && tapListener != null) {
                    tapListener.onTap();
                }
                break;
            default:
                break;
        }
        return true;
    }
}
