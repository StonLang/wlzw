package com.wlzw.toolbox.uvc;

import com.wlzw.toolbox.R;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.provider.MediaStore;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

import com.wlzw.toolbox.uvc.UvcCamera;
import com.wlzw.toolbox.uvc.UvcDeviceSetup;
import com.wlzw.toolbox.uvc.UvcFormat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 单页监视器：USB(UVC) 输入 → OpenGL 监看输出。
 */
public class UvcMonitorActivity extends Activity {

    private static final String ACTION_USB_PERMISSION = "com.wlzw.toolbox.uvc.action.USB_PERMISSION";
    private static final int REQUEST_STORAGE = 1001;
    private static final int REQUEST_AUDIO = 1002;

    private UsbManager usbManager;
    private UvcCamera camera;
    private UvcDeviceSetup setup;
    private String activeDeviceName;

    private MonitorView preview;
    private MonitorRenderer renderer;
    private HistogramView histogram;
    private TextView hud;
    private TextView status;
    private TextView diag;
    private LinearLayout panel;
    private Button btnPeaking;
    private Button btnZebra;
    private Button btnFalseColor;
    private Button btnHistogram;
    private Button btnMirror;
    private Button btnDiag;
    private SeekBar seekPeaking;
    private SeekBar seekZebra;

    private boolean peakingEnabled;
    private boolean zebraEnabled;
    private boolean falseColorEnabled;
    private int mirrorMode;

    private UvcFormat currentFormat;
    private UvcFormat.Frame currentFrame;
    private int currentInterval = 333333;

    private boolean receiverRegistered;
    private boolean diagVisible;
    private boolean opening;
    private boolean openAttempted;
    private UsbDevice lastDevice;
    private String lastStage = "";
    private String lastError = "";
    private String requestedDeviceName;
    private long lastPermissionRequestAt;
    private int permissionRequestCount;
    private String lastPermissionBroadcast = "无";
    private int altProbe;
    private int dumpCount;
    private volatile byte[] lastRawFrame;
    private volatile int lastRawLength;
    private int dumpBurst;
    private int framesSeen;
    private long bootStart;
    private boolean firstFrameLogged;
    private volatile boolean appPaused;

    private void bootLog(String what) {
        if (bootStart == 0) {
            bootStart = SystemClock.elapsedRealtime();
        }
        Log.i("Boot", what + " +" + (SystemClock.elapsedRealtime() - bootStart) + "ms");
    }
    private boolean noSignalShown;

    private final Handler handler = new Handler(Looper.getMainLooper());

    /** 权限回调偶尔会丢，靠轮询自愈：授权后最迟 1.5s 内一定会尝试打开设备。 */
    private final Runnable usbPoller = new Runnable() {
        @Override
        public void run() {
            if (!openAttempted) {
                tryOpenDevice();
            }
            if (!openAttempted && !isFinishing()) {
                handler.postDelayed(this, 1500);
            }
        }
    };

    private final Runnable diagTicker = new Runnable() {
        @Override
        public void run() {
            if (diagVisible) {
                diag.setText(buildDiagText());
                handler.postDelayed(this, 1000);
            }
        }
    };

    private final Runnable noFrameWatchdog = new Runnable() {
        @Override
        public void run() {
            if (camera != null && camera.frameCount() == 0) {
                setDiagVisible(true);
            }
        }
    };

    /** 等时设备收不到数据时，依次换 alt（包大小）重试，排除 alt 与带宽不匹配。 */
    private final Runnable isoAltProbe = new Runnable() {
        @Override
        public void run() {
            if (camera == null || camera.byteCount() > 0) {
                return;
            }
            if (camera.switchIsoAlt()) {
                altProbe++;
                setDiagVisible(true);
                if (altProbe < 3) {
                    handler.postDelayed(this, 2500);
                }
            }
        }
    };

    private final Runnable permissionHint = new Runnable() {
        @Override
        public void run() {
            if (usbManager != null && lastDevice != null && !usbManager.hasPermission(lastDevice)) {
                lastStage = "授权";
                lastError = "仍未授权，请点「重连」重新申请";
                showStatus(getString(R.string.status_permission_denied));
                setDiagVisible(true);
            }
        }
    };

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (ACTION_USB_PERMISSION.equals(action)) {
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                boolean hasExtra = intent.hasExtra(UsbManager.EXTRA_PERMISSION_GRANTED);
                UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                lastPermissionBroadcast = "granted=" + granted + (hasExtra ? "" : "(无extra)")
                        + (device != null ? " " + device.getDeviceName() : " dev=null");
                if (granted && device != null) {
                    openCamera(device);
                } else {
                    // 广播结果不作为终态：以 hasPermission() 为准继续轮询
                    openAttempted = false;
                    lastStage = "授权";
                    lastError = "系统回传未授权，继续检测权限状态";
                    handler.removeCallbacks(usbPoller);
                    handler.postDelayed(usbPoller, 500);
                    handler.removeCallbacks(permissionHint);
                    handler.postDelayed(permissionHint, 5000);
                }
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                openAttempted = false;
                handler.removeCallbacks(usbPoller);
                handler.post(usbPoller);
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                boolean ours = device == null
                        || device.getDeviceName().equals(activeDeviceName)
                        || device.getDeviceName().equals(requestedDeviceName);
                if (ours) {
                    closeCamera();
                    requestedDeviceName = null;
                    permissionRequestCount = 0;
                    lastStage = "";
                    lastError = "";
                    openAttempted = false;
                    showStatus(getString(R.string.status_no_device));
                    handler.removeCallbacks(usbPoller);
                    handler.post(usbPoller);
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 初始化失败不要静默退出：把异常原因直接显示在屏幕上，避免用户"一头雾水"
        try {
            setupUi(savedInstanceState);
        } catch (Throwable error) {
            showFatal(error);
        }
    }

    private void setupUi(Bundle savedInstanceState) {
        setContentView(R.layout.activity_main);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyImmersiveMode();

        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);

        preview = findViewById(R.id.preview);
        histogram = findViewById(R.id.histogram);
        hud = findViewById(R.id.hud);
        status = findViewById(R.id.status);
        diag = findViewById(R.id.diag);
        panel = findViewById(R.id.panel);
        btnPeaking = findViewById(R.id.btnPeaking);
        btnZebra = findViewById(R.id.btnZebra);
        btnFalseColor = findViewById(R.id.btnFalseColor);
        btnHistogram = findViewById(R.id.btnHistogram);
        btnMirror = findViewById(R.id.btnMirror);
        Button btnFormat = findViewById(R.id.btnFormat);
        Button btnScreenshot = findViewById(R.id.btnScreenshot);
        Button btnReset = findViewById(R.id.btnReset);
        btnDiag = findViewById(R.id.btnDiag);
        seekPeaking = findViewById(R.id.seekPeaking);
        seekZebra = findViewById(R.id.seekZebra);

        renderer = preview.renderer();
        renderer.setCallback(new MonitorRenderer.Callback() {
            @Override
            public void onStats(float fps, float decodeMs, int width, int height) {
                runOnUiThread(() -> {
                    updateHud(fps, decodeMs);
                    if (!diagVisible && renderer.decodeOkCount() == 0 && renderer.decodeFailCount() > 0) {
                        setDiagVisible(true);
                    }
                });
            }

            @Override
            public void onHistogram(int[] red, int[] green, int[] blue, int max) {
                final int[] r = red;
                final int[] g = green;
                final int[] b = blue;
                runOnUiThread(() -> {
                    histogram.setHistogram(r, g, b);
                    checkSignal(r, g, b);
                });
            }

            @Override
            public void onScreenshot(Bitmap bitmap) {
                runOnUiThread(() -> handleScreenshot(bitmap));
            }

            @Override
            public void onGlError(String message) {
                runOnUiThread(() -> showStatus(message));
            }
        });

        preview.setTapListener(this::togglePanel);

        btnPeaking.setOnClickListener(v -> {
            peakingEnabled = !peakingEnabled;
            if (peakingEnabled && falseColorEnabled) {
                falseColorEnabled = false;
                btnFalseColor.setSelected(false);
                renderer.setFalseColor(false);
            }
            btnPeaking.setSelected(peakingEnabled);
            renderer.setPeaking(peakingEnabled ? seekPeaking.getProgress() / 100f : 0f);
        });

        btnZebra.setOnClickListener(v -> {
            zebraEnabled = !zebraEnabled;
            if (zebraEnabled && falseColorEnabled) {
                falseColorEnabled = false;
                btnFalseColor.setSelected(false);
                renderer.setFalseColor(false);
            }
            btnZebra.setSelected(zebraEnabled);
            renderer.setZebra(zebraEnabled, seekZebra.getProgress() / 100f);
        });

        btnFalseColor.setOnClickListener(v -> {
            falseColorEnabled = !falseColorEnabled;
            btnFalseColor.setSelected(falseColorEnabled);
            renderer.setFalseColor(falseColorEnabled);
            if (falseColorEnabled) {
                peakingEnabled = false;
                zebraEnabled = false;
                btnPeaking.setSelected(false);
                btnZebra.setSelected(false);
                renderer.setPeaking(0f);
                renderer.setZebra(false, seekZebra.getProgress() / 100f);
            }
        });

        btnHistogram.setOnClickListener(v -> {
            boolean show = histogram.getVisibility() != View.VISIBLE;
            btnHistogram.setSelected(show);
            histogram.setVisibility(show ? View.VISIBLE : View.GONE);
        });

        btnMirror.setOnClickListener(v -> {
            mirrorMode = (mirrorMode + 1) % 4;
            renderer.setMirror(mirrorMode == 1 || mirrorMode == 3, mirrorMode == 2 || mirrorMode == 3);
            btnMirror.setSelected(mirrorMode != 0);
            int label = mirrorMode == 1 ? R.string.mirror_h
                    : mirrorMode == 2 ? R.string.mirror_v
                    : mirrorMode == 3 ? R.string.mirror_hv : R.string.mirror_off;
            btnMirror.setText(label);
        });

        btnFormat.setOnClickListener(v -> showFormatDialog());
        btnScreenshot.setOnClickListener(v -> {
            dumpLastRawFrame();
            renderer.requestScreenshot();
            preview.requestRender();
        });
        btnReset.setOnClickListener(v -> preview.resetView());
        btnDiag.setOnClickListener(v -> setDiagVisible(!diagVisible));
        Button btnRetry = findViewById(R.id.btnRetry);
        btnRetry.setOnClickListener(v -> retryOpen());

        seekPeaking.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (peakingEnabled) {
                    renderer.setPeaking(Math.max(0.05f, progress / 100f));
                }
            }
        });

        seekZebra.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                renderer.setZebra(zebraEnabled, Math.max(0.3f, progress / 100f));
            }
        });

        renderer.setPeaking(0f);
        renderer.setZebra(false, seekZebra.getProgress() / 100f);

        registerUsbReceiver();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_AUDIO);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersiveMode();
        registerUsbReceiver();
        preview.onResume();
        appPaused = false;
        if (camera != null) {
            // 取流仍在运行：回到前台直接恢复显示，无需重新开流等待采集卡锁定
            bootStart = 0;
            firstFrameLogged = false;
            bootLog("onResume-keepstream");
            preview.requestRender();
            return;
        }
        openAttempted = false;
        handler.removeCallbacks(usbPoller);
        handler.post(usbPoller);
    }

    @Override
    protected void onPause() {
        super.onPause();
        appPaused = true;
        handler.removeCallbacks(noFrameWatchdog);
        handler.removeCallbacks(diagTicker);
        handler.removeCallbacks(usbPoller);
        handler.removeCallbacks(permissionHint);
        handler.removeCallbacks(isoAltProbe);
        preview.onPause();
        // 不关闭取流：保持采集卡处于锁定状态，回到前台即可立刻显示
    }

    @Override
    protected void onDestroy() {
        closeCamera();
        if (receiverRegistered) {
            try {
                unregisterReceiver(usbReceiver);
            } catch (Exception ignored) {
                // ignore
            }
            receiverRegistered = false;
        }
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyImmersiveMode();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            Toast.makeText(this, granted ? getString(R.string.btn_screenshot)
                    : getString(R.string.toast_need_storage), Toast.LENGTH_SHORT).show();
        } else if (requestCode == REQUEST_AUDIO) {
            // 录音权限就绪后再走 USB 授权，避免 UAC 复合设备权限被系统拒绝
            openAttempted = false;
            permissionRequestCount = 0;
            requestedDeviceName = null;
            handler.removeCallbacks(usbPoller);
            handler.post(usbPoller);
        }
    }

    /** UI 初始化失败时的兜底页：显示具体原因，便于现场截图反馈。 */
    private void showFatal(Throwable error) {
        Log.e("UvcMonitor", "monitor init failed", error);
        String detail = error.getClass().getSimpleName() + ": " + error.getMessage();
        TextView view = new TextView(this);
        view.setText("监视器初始化失败\n\n" + detail + "\n\n请截图此页反馈；返回后可重新检测设备");
        view.setTextColor(0xFFFF6B6B);
        view.setTextSize(14f);
        view.setPadding(48, 120, 48, 48);
        view.setBackgroundColor(0xFF101418);
        try {
            setContentView(view);
        } catch (Throwable ignored) {
            // 兜底页也失败时无需再处理
        }
    }

    private void applyImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void registerUsbReceiver() {
        if (receiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        // 主工程 targetSdk 34：动态注册接收器必须显式声明导出标记，否则 33+ 直接抛 SecurityException。
        // 这里用 EXPORTED 保证各厂商 ROM 下 USB 授权结果都能送达；ACTION_USB_PERMISSION 只携带系统授权结果，无敏感数据。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(usbReceiver, filter);
        }
        receiverRegistered = true;
    }

    private void tryOpenDevice() {
        if (usbManager == null) {
            return;
        }
        if (camera != null || openAttempted) {
            return;
        }

        UsbDevice candidate = null;
        for (UsbDevice device : usbManager.getDeviceList().values()) {
            if (UvcDeviceSetup.resolve(device) != null) {
                candidate = device;
                break;
            }
        }
        if (candidate == null) {
            for (UsbDevice device : usbManager.getDeviceList().values()) {
                lastDevice = device;
                break;
            }
            lastStage = "枚举";
            lastError = "未找到带 bulk IN 端点的 UVC 视频设备";
            showStatus(getString(R.string.status_no_device));
            return;
        }

        lastDevice = candidate;
        if (usbManager.hasPermission(candidate)) {
            openCamera(candidate);
            return;
        }

        // 部分 ROM 要求弹授权框时窗口已获得焦点，否则直接回 false
        if (!hasWindowFocus()) {
            lastStage = "等待窗口";
            lastError = "窗口未获得焦点，稍后自动重试授权";
            return;
        }

        long now = System.currentTimeMillis();
        boolean samePending = candidate.getDeviceName().equals(requestedDeviceName);
        if (!samePending && permissionRequestCount < 2) {
            requestedDeviceName = candidate.getDeviceName();
            lastPermissionRequestAt = now;
            lastStage = "等待授权";
            lastError = "已发起 USB 权限申请（同一设备最多自动申请 2 次）";
            showStatus(getString(R.string.status_connecting));
            requestUsbPermission(candidate);
            permissionRequestCount++;
        } else if (!samePending) {
            lastStage = "授权";
            lastError = "自动申请已达上限，请点「重连」手动重新授权";
            setDiagVisible(true);
        }
    }

    private void requestUsbPermission(UsbDevice device) {
        Intent intent = new Intent(ACTION_USB_PERMISSION);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        usbManager.requestPermission(device, pendingIntent);
    }

    private void openCamera(UsbDevice device) {
        if (camera != null || opening) {
            return;
        }
        opening = true;
        openAttempted = true;
        closeCamera();
        bootStart = 0;
        firstFrameLogged = false;
        bootLog("openCamera");

        UvcDeviceSetup resolved = UvcDeviceSetup.resolve(device);
        bootLog("resolve");
        if (resolved == null) {
            failOpen("解析接口", "没有可用的 bulk 传输视频接口（该设备可能只支持等时传输）",
                    R.string.status_not_uvc);
            opening = false;
            return;
        }
        UsbDeviceConnection connection = usbManager.openDevice(device);
        bootLog("openDevice");
        if (connection == null) {
            failOpen("打开设备", "openDevice 返回空（权限未真正授予或供电不足）",
                    R.string.status_open_failed);
            opening = false;
            return;
        }
        UvcCamera session = new UvcCamera(resolved);
        if (!session.open(connection)) {
            try {
                connection.close();
            } catch (Exception ignored) {
                // ignore
            }
            failOpen("申请接口", "claimInterface 失败（接口可能被系统占用）",
                    R.string.status_open_failed);
            opening = false;
            return;
        }
        int formatCount = resolved.loadFormats(connection);
        bootLog("loadFormats=" + formatCount);
        if (formatCount == 0) {
            session.close();
            failOpen("描述符解析", "读取到设备描述符，但没有解析出任何 VS 格式", R.string.status_not_uvc);
            opening = false;
            return;
        }
        camera = session;
        setup = resolved;
        activeDeviceName = device.getDeviceName();
        lastStage = "已启动";
        lastError = "";
        selectDefaultFormat(resolved.formats);
        startStream();
        bootLog("startStream");
        opening = false;
    }

    private void failOpen(String stage, String reason, int statusRes) {
        lastStage = stage;
        lastError = reason;
        showStatus(getString(statusRes) + "\n\n[" + stage + "] " + reason);
        setDiagVisible(true);
    }

    private void closeCamera() {
        handler.removeCallbacks(noFrameWatchdog);
        handler.removeCallbacks(isoAltProbe);
        noSignalShown = false;
        if (camera != null) {
            camera.close();
            camera = null;
        }
        setup = null;
        activeDeviceName = null;
        hud.setVisibility(View.GONE);
    }

    private void selectDefaultFormat(List<UvcFormat> formats) {
        UvcFormat bestFormat = null;
        UvcFormat.Frame bestFrame = null;
        long bestScore = -1;

        for (UvcFormat format : formats) {
            if (format.kind == UvcFormat.KIND_H264) {
                continue;
            }
            long kindBonus = format.kind == UvcFormat.KIND_MJPEG ? 1000000L : 0L;
            for (UvcFormat.Frame frame : format.frames) {
                if (frame.width > 1920 || frame.height > 1080) {
                    continue;
                }
                long score = kindBonus + (long) frame.width * frame.height / 1000L;
                if (score > bestScore) {
                    bestScore = score;
                    bestFormat = format;
                    bestFrame = frame;
                }
            }
        }

        if (bestFormat == null) {
            for (UvcFormat format : formats) {
                if (format.kind == UvcFormat.KIND_H264 || format.frames.isEmpty()) {
                    continue;
                }
                bestFormat = format;
                bestFrame = format.frames.get(format.frames.size() - 1);
                break;
            }
        }

        currentFormat = bestFormat;
        currentFrame = bestFrame;
        currentInterval = bestFrame != null ? chooseInterval(bestFrame) : 333333;
    }

    private int chooseInterval(UvcFormat.Frame frame) {
        int chosen = frame.intervals[frame.intervals.length - 1];
        for (int interval : frame.intervals) {
            if (10000000f / interval <= 30.5f) {
                chosen = interval;
                break;
            }
        }
        return chosen;
    }

    private void startStream() {
        if (camera == null || currentFormat == null || currentFrame == null) {
            showStatus(getString(R.string.status_config_failed));
            return;
        }
        camera.stop();
        if (!camera.configure(currentFormat, currentFrame, currentInterval)) {
            showStatus(getString(R.string.status_config_failed));
            return;
        }
        if (!camera.start(this::onFrame, message -> runOnUiThread(() -> showStatus(message)))) {
            showStatus(getString(R.string.status_stream_failed));
            return;
        }
        status.setVisibility(View.GONE);
        hud.setVisibility(View.VISIBLE);
        handler.removeCallbacks(noFrameWatchdog);
        handler.postDelayed(noFrameWatchdog, 4000);
        handler.removeCallbacks(isoAltProbe);
        altProbe = 0;
        dumpCount = 0;
        dumpBurst = 0;
        framesSeen = 0;
        handler.postDelayed(isoAltProbe, 2500);
    }

    private void onFrame(byte[] data, int length, int kind, int width, int height) {
        if (appPaused) {
            // 后台时只保持取流，不做解码/上传，避免无谓开销
            return;
        }
        if (!firstFrameLogged) {
            firstFrameLogged = true;
            bootLog("firstFrame");
        }
        lastRawFrame = data;
        lastRawLength = length;
        dumpBurstFrame(data, length);
        renderer.offerFrame(data, length, kind, width, height);
        preview.requestRender();
    }

    /** 自动把稳定后的 20 帧原始 JPEG 写到应用目录，便于 adb 拉取分析。 */
    private void dumpBurstFrame(byte[] data, int length) {
        if (dumpBurst <= 0 || length <= 0) {
            framesSeen++;
            return;
        }
        framesSeen++;
        if (framesSeen < 1) {
            return;
        }
        try {
            File dir = new File(getExternalFilesDir(null), "raw");
            if (!dir.exists() && !dir.mkdirs()) {
                return;
            }
            int index = 20 - dumpBurst;
            File file = new File(dir, String.format(Locale.US, "f%02d.jpg", index));
            FileOutputStream out = new FileOutputStream(file);
            out.write(data, 0, length);
            out.close();
            dumpBurst--;
        } catch (Exception ignored) {
            // 不影响预览
        }
    }

    /** 保存当前这一帧的原始字节（未解码），用于判断花屏发生在接收阶段还是显示阶段。 */
    private void dumpLastRawFrame() {
        byte[] data = lastRawFrame;
        int length = lastRawLength;
        if (data == null || length <= 0) {
            Toast.makeText(this, "暂无帧可保存", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME,
                    "raw_" + System.currentTimeMillis() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FieldMonitor");
            }
            Uri uri = getContentResolver()
                    .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                Toast.makeText(this, "保存失败", Toast.LENGTH_SHORT).show();
                return;
            }
            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out != null) {
                out.write(data, 0, length);
                out.close();
            }
            Toast.makeText(this, "原始帧已存到相册 FieldMonitor（" + (length / 1024) + " KB）",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "保存失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void showFormatDialog() {
        if (setup == null) {
            return;
        }
        final List<UvcFormat> formats = new ArrayList<>();
        final List<UvcFormat.Frame> frames = new ArrayList<>();
        final List<Integer> intervals = new ArrayList<>();
        final List<String> labels = new ArrayList<>();

        for (UvcFormat format : setup.formats) {
            if (format.kind == UvcFormat.KIND_H264) {
                continue;
            }
            for (UvcFormat.Frame frame : format.frames) {
                for (int interval : frame.intervals) {
                    if (labels.size() >= 160) {
                        break;
                    }
                    labels.add(format.name + "  " + frame.width + "x" + frame.height
                            + "  " + Math.round(10000000f / interval) + "fps");
                    formats.add(format);
                    frames.add(frame);
                    intervals.add(interval);
                }
            }
        }

        if (labels.isEmpty()) {
            Toast.makeText(this, R.string.status_not_uvc, Toast.LENGTH_SHORT).show();
            return;
        }

        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(R.string.dialog_format_title)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    currentFormat = formats.get(which);
                    currentFrame = frames.get(which);
                    currentInterval = intervals.get(which);
                    startStream();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void updateHud(float fps, float decodeMs) {
        if (currentFormat == null || currentFrame == null) {
            return;
        }
        String nominal = Math.round(10000000f / Math.max(1, currentInterval)) + "fps";
        hud.setText(String.format(Locale.US, "%s  %dx%d  @%s\n实际 %.1ffps   解码 %.1fms",
                currentFormat.name, currentFrame.width, currentFrame.height, nominal, fps, decodeMs));
    }

    private void handleScreenshot(Bitmap bitmap) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            bitmap.recycle();
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            Toast.makeText(this, R.string.toast_need_storage, Toast.LENGTH_SHORT).show();
            return;
        }
        String path = BitmapSaver.save(this, bitmap);
        bitmap.recycle();
        Toast.makeText(this,
                path != null ? getString(R.string.toast_saved, path) : getString(R.string.toast_save_failed),
                Toast.LENGTH_SHORT).show();
    }

    private void togglePanel() {
        boolean show = panel.getVisibility() != View.VISIBLE;
        panel.setVisibility(show ? View.VISIBLE : View.GONE);
        hud.setVisibility(show && camera != null ? View.VISIBLE : hud.getVisibility());
    }

    private void showStatus(String text) {
        status.setText(text);
        status.setVisibility(View.VISIBLE);
    }

    /**
     * 采集卡无输入时也会按协商格式输出纯色帧，只看“有帧”会误判为正常。
     * 用直方图的非零区间数量判断：几乎全空 → 无信号。
     */
    private void checkSignal(int[] red, int[] green, int[] blue) {
        if (camera == null || red == null) {
            return;
        }
        int max = 0;
        for (int i = 0; i < red.length; i++) {
            max = Math.max(max, Math.max(red[i], Math.max(green[i], blue[i])));
        }
        if (max <= 0) {
            return;
        }
        int threshold = Math.max(1, max / 50);
        int distinct = 0;
        for (int i = 0; i < red.length; i++) {
            if (red[i] > threshold) {
                distinct++;
            }
            if (green[i] > threshold) {
                distinct++;
            }
            if (blue[i] > threshold) {
                distinct++;
            }
        }
        boolean noSignal = distinct <= 4;
        if (noSignal && !noSignalShown) {
            noSignalShown = true;
            showStatus(getString(R.string.status_no_signal));
        } else if (!noSignal && noSignalShown) {
            noSignalShown = false;
            status.setVisibility(View.GONE);
        }
    }

    private void setDiagVisible(boolean show) {
        diagVisible = show;
        diag.setVisibility(show ? View.VISIBLE : View.GONE);
        btnDiag.setSelected(show);
        handler.removeCallbacks(diagTicker);
        if (show) {
            diag.setText(buildDiagText());
            handler.postDelayed(diagTicker, 1000);
        }
    }

    /**
     * 屏幕内诊断：无 adb 时靠它定位「黑屏」到底卡在权限、协商、取流还是解码。
     */
    private String buildDiagText() {
        StringBuilder sb = new StringBuilder();
        if (setup == null || camera == null) {
            sb.append("设备: 未连接");
            if (lastDevice != null) {
                String n = lastDevice.getProductName();
                sb.append("  ").append(n == null ? "?" : n)
                        .append("  ").append(hex4(lastDevice.getVendorId()))
                        .append(':').append(hex4(lastDevice.getProductId()));
                sb.append(dumpInterfaces(lastDevice));
                sb.append("\n权限: ")
                        .append(usbManager != null && usbManager.hasPermission(lastDevice)
                                ? "已授权" : "未授权")
                        .append("  广播: ").append(lastPermissionBroadcast)
                        .append("  请求次数: ").append(permissionRequestCount);
                sb.append("\n录音: ")
                        .append(checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED ? "已授权" : "未授权");
                sb.append("\n路径: ").append(lastDevice.getDeviceName());
                sb.append("\n系统: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                        .append(" Android ").append(Build.VERSION.RELEASE)
                        .append(" sdk").append(Build.VERSION.SDK_INT);
            } else {
                sb.append("\n未枚举到任何 USB 设备");
            }
            sb.append("\n阶段: ").append(lastStage.isEmpty() ? "-" : lastStage);
            if (!lastError.isEmpty()) {
                sb.append("\n原因: ").append(lastError);
            }
            return sb.toString();
        }
        UsbDevice device = setup.device;
        String name = device.getProductName();
        sb.append("设备: ").append(name == null ? "?" : name)
                .append("  ").append(hex4(device.getVendorId()))
                .append(':').append(hex4(device.getProductId()));
        sb.append("\n接口: id=").append(setup.streamAlt.getId()).append(' ');
        sb.append(camera.modeInfo());
        sb.append("\n协商: ").append(camera.configureInfo());
        sb.append("\n计: payload=").append(camera.payloadCount())
                .append(" bytes=").append(camera.byteCount())
                .append(" frames=").append(camera.frameCount());
        long frameBytes = camera.frameCount() > 0
                ? camera.byteCount() / camera.frameCount() : 0;
        sb.append("\n平均帧: ").append(frameBytes / 1024).append(" KB")
                .append(frameBytes < 60 * 1024 ? "（偏小，采集卡大概率无有效信号）" : "");
        sb.append("\nbulk: last=").append(camera.bulkResult())
                .append(" fail=").append(camera.bulkFailCount())
                .append(" 丢帧=").append(camera.badFrameCount())
                .append(" buf=").append(camera.maxPayload());
        if (!camera.firstPayloadHex().isEmpty()) {
            sb.append("\n首包: ").append(camera.firstPayloadHex());
        }
        sb.append("\n解码: ok=").append(renderer.decodeOkCount())
                .append(" fail=").append(renderer.decodeFailCount());
        sb.append("\n面: 创建=").append(renderer.surfaceCreatedCount())
                .append(" 重建纹理=").append(renderer.textureReallocCount());
        sb.append("\n平均色: ").append(renderer.colorInfo())
                .append("\n当前帧: ").append(renderer.frameDesc());
        if (!camera.streamError().isEmpty()) {
            sb.append("\n错误: ").append(camera.streamError());
        }
        sb.append("\n判定: ").append(diagnose(camera));
        return sb.toString();
    }

    private String diagnose(UvcCamera session) {
        if (session.frameCount() > 0) {
            if (renderer.decodeOkCount() > 0) {
                return "已有画面";
            }
            return "成帧但解码失败，数据可能不是 MJPEG";
        }
        if (session.byteCount() > 0) {
            return "有数据未成帧，payload 头解析异常";
        }
        return "未收到任何数据：多为无 HDMI 信号或需换格式/alt";
    }

    private static String hex4(int value) {
        String s = Integer.toHexString(value & 0xffff);
        while (s.length() < 4) {
            s = "0" + s;
        }
        return s;
    }

    /**
     * 打印设备的接口/alt/端点表：B=bulk I=isochronous T=interrupt，一眼看出是否只有等时传输。
     */
    private static String dumpInterfaces(UsbDevice device) {
        StringBuilder sb = new StringBuilder("\n接口表: 共 ").append(device.getInterfaceCount());
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface itf = device.getInterface(i);
            sb.append("\n i").append(itf.getId())
                    .append(" alt").append(itf.getAlternateSetting())
                    .append(" c").append(itf.getInterfaceClass())
                    .append('/').append(itf.getInterfaceSubclass())
                    .append('/').append(itf.getInterfaceProtocol())
                    .append(" ep:");
            if (itf.getEndpointCount() == 0) {
                sb.append(" 无");
            }
            for (int e = 0; e < itf.getEndpointCount(); e++) {
                UsbEndpoint ep = itf.getEndpoint(e);
                char type = ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK ? 'B'
                        : ep.getType() == UsbConstants.USB_ENDPOINT_XFER_ISOC ? 'I'
                        : ep.getType() == UsbConstants.USB_ENDPOINT_XFER_INT ? 'T' : 'C';
                sb.append(' ').append(Integer.toHexString(ep.getAddress()))
                        .append(type).append('/').append(ep.getMaxPacketSize());
            }
        }
        return sb.toString();
    }

    private void retryOpen() {
        openAttempted = false;
        opening = false;
        requestedDeviceName = null;
        permissionRequestCount = 0;
        lastStage = "";
        lastError = "";
        closeCamera();
        status.setVisibility(View.VISIBLE);
        handler.removeCallbacks(usbPoller);
        handler.post(usbPoller);
    }

    private abstract static class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
        }
    }
}
