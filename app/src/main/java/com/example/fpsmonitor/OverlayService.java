package com.example.fpsmonitor;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.TrafficStats;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class OverlayService extends Service implements Choreographer.FrameCallback {

    static final String ACTION_STOP = "com.example.fpsmonitor.STOP";
    private static final String CHANNEL_ID = "monitor";
    private static final int NOTIF_ID = 1;
    private static final int PANEL_WIDTH_DP = 260;
    private static final int WARN_COLOR = 0xFFFF4D4D;

    static volatile boolean running = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private WindowManager wm;
    private WindowManager.LayoutParams lp;
    private LinearLayout root;
    private LinearLayout panel;
    private GradientDrawable bg;
    private TextView tvMain;
    private TextView tvTrans;
    private SeekBar seekTrans;
    private boolean expanded = false;
    private boolean attached = false;

    // FPS
    private boolean showFps = true;
    private boolean fpsActive = false;
    private int frames = 0;
    private long fpsWindowStart = 0;
    private int fps = 0;

    // Jaringan
    private long lastRx = 0, lastTx = 0, lastTime = 0;
    private double rxRate = 0, txRate = 0;

    // Ping
    private volatile int pingMs = -1;
    private Thread pingThread;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (p, key) -> {
                if (!attached) return;
                if (Prefs.POS_X.equals(key) || Prefs.POS_Y.equals(key)) return;
                applyStyle();
                syncFps();
                updateText();
            };

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = Prefs.sp(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);

        if (!startAsForeground()) {
            stopSelf();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izin tampil di atas aplikasi lain belum aktif", Toast.LENGTH_LONG).show();
            stopSelf();
            return;
        }

        buildView();
        wm.addView(root, lp);
        attached = true;
        running = true;

        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        applyStyle();
        updateText();
        syncFps();
        handler.post(tick);
        startPing();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        // Kalau dimatikan sistem karena memori, Android akan menghidupkannya lagi.
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        handler.removeCallbacksAndMessages(null);
        Choreographer.getInstance().removeFrameCallback(this);
        fpsActive = false;
        if (pingThread != null) pingThread.interrupt();
        if (attached) {
            try {
                wm.removeView(root);
            } catch (Exception ignored) {
            }
            attached = false;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---------- Notifikasi foreground ----------

    private boolean startAsForeground() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(
                        CHANNEL_ID, "Monitor FPS & Jaringan", NotificationManager.IMPORTANCE_LOW));
            }

            PendingIntent open = PendingIntent.getActivity(this, 0,
                    new Intent(this, MainActivity.class),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent stop = PendingIntent.getService(this, 1,
                    new Intent(this, OverlayService.class).setAction(ACTION_STOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL_ID)
                    : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.ic_menu_info_details)
                    .setContentTitle("FPS & Net Monitor aktif")
                    .setContentText("Ketuk untuk membuka, atau matikan lewat tombol")
                    .setContentIntent(open)
                    .setOngoing(true)
                    .addAction(new Notification.Action.Builder(
                            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                            "Matikan", stop).build());
            Notification n = b.build();

            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---------- Tampilan overlay ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void buildView() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        bg = new GradientDrawable();
        bg.setColor(0xD9111418);
        bg.setCornerRadius(dp(14));
        root.setBackground(bg);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));

        tvMain = new TextView(this);
        tvMain.setTextColor(0xFFFFFFFF);
        tvMain.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvMain.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvMain.setShadowLayer(dp(2), 0, 0, 0xCC000000);
        root.addView(tvMain, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);

        tvTrans = new TextView(this);
        tvTrans.setTextColor(0xFFDDDDDD);
        tvTrans.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = dp(12);
        panel.addView(tvTrans, tp);

        seekTrans = new SeekBar(this);
        seekTrans.setMax(100);
        seekTrans.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser) Prefs.setInt(OverlayService.this, Prefs.BG_PERCENT, progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        panel.addView(seekTrans, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button btnMin = bigButton("Kecilkan");
        btnMin.setOnClickListener(v -> setExpanded(false));
        Button btnClose = bigButton("Tutup");
        btnClose.setOnClickListener(v -> stopSelf());
        row.addView(btnMin, new LinearLayout.LayoutParams(0, dp(48), 1f));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        cp.leftMargin = dp(8);
        row.addView(btnClose, cp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(10);
        panel.addView(row, rp);

        root.addView(panel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int sx = prefs.getInt(Prefs.POS_X, -1);
        int sy = prefs.getInt(Prefs.POS_Y, -1);
        lp.x = sx >= 0 ? Math.min(sx, Math.max(0, dm.widthPixels - dp(60))) : dp(12);
        lp.y = sy >= 0 ? Math.min(sy, Math.max(0, dm.heightPixels - dp(60))) : dp(80);

        root.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float touchX, touchY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = lp.x;
                        startY = lp.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - touchX;
                        float dy = e.getRawY() - touchY;
                        if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true;
                        if (moved && !prefs.getBoolean(Prefs.LOCK, false)) {
                            lp.x = startX + (int) dx;
                            lp.y = startY + (int) dy;
                            wm.updateViewLayout(root, lp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            setExpanded(!expanded);
                        } else if (!prefs.getBoolean(Prefs.LOCK, false)) {
                            prefs.edit().putInt(Prefs.POS_X, lp.x).putInt(Prefs.POS_Y, lp.y).apply();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private Button bigButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(8), 0, dp(8), 0);
        return b;
    }

    private void setExpanded(boolean value) {
        expanded = value;
        if (expanded) {
            seekTrans.setProgress(Prefs.bgPercent(this));
            lp.width = dp(PANEL_WIDTH_DP);
            DisplayMetrics dm = getResources().getDisplayMetrics();
            lp.x = Math.max(0, Math.min(lp.x, dm.widthPixels - lp.width));
        } else {
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        }
        panel.setVisibility(expanded ? View.VISIBLE : View.GONE);
        updateText();
        wm.updateViewLayout(root, lp);
    }

    private void applyStyle() {
        tvMain.setTextColor(Prefs.color(this));
        tvMain.setTextSize(TypedValue.COMPLEX_UNIT_SP, Prefs.textSp(this));
        int pct = Prefs.bgPercent(this);
        bg.setColor(Color.argb(Math.round(pct * 255f / 100f), 17, 20, 24));
        tvTrans.setText(String.format(Locale.US, "Latar jendela: %d%%", pct));
    }

    // ---------- Isi teks ----------

    private void addItem(SpannableStringBuilder sb, String text, boolean warn) {
        if (sb.length() > 0) sb.append(expanded ? "\n" : "  ");
        int start = sb.length();
        sb.append(text);
        if (warn) {
            sb.setSpan(new ForegroundColorSpan(WARN_COLOR), start, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private void updateText() {
        if (tvMain == null) return;
        SpannableStringBuilder sb = new SpannableStringBuilder();

        if (Prefs.on(this, Prefs.SHOW_FPS)) {
            addItem(sb, expanded
                    ? String.format(Locale.US, "FPS  %d", fps)
                    : String.format(Locale.US, "%d FPS", fps), false);
        }
        if (Prefs.on(this, Prefs.SHOW_DOWN)) {
            addItem(sb, "\u2193 " + formatSpeed(rxRate), false);
        }
        if (Prefs.on(this, Prefs.SHOW_UP)) {
            addItem(sb, "\u2191 " + formatSpeed(txRate), false);
        }
        if (Prefs.on(this, Prefs.SHOW_PING)) {
            int p = pingMs;
            addItem(sb, p < 0 ? "Ping --" : "Ping " + p + " ms", false);
        }

        boolean needBat = Prefs.on(this, Prefs.SHOW_BAT);
        boolean needTemp = Prefs.on(this, Prefs.SHOW_TEMP);
        if (needBat || needTemp) {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int tempRaw = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1000);
                boolean charging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING;
                if (needBat && level >= 0 && scale > 0) {
                    int pct = Math.round(level * 100f / scale);
                    addItem(sb, "Bat " + pct + "%" + (charging ? " \u26A1" : ""),
                            pct <= 15 && !charging);
                }
                if (needTemp && tempRaw != -1000) {
                    float t = tempRaw / 10f;
                    addItem(sb, String.format(Locale.US, "Suhu %.1f\u00B0C", t), t >= 42f);
                }
            }
        }

        if (Prefs.on(this, Prefs.SHOW_RAM)) {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            if (mi.totalMem > 0) {
                int used = Math.round((mi.totalMem - mi.availMem) * 100f / mi.totalMem);
                addItem(sb, "RAM " + used + "%", false);
            }
        }

        if (Prefs.on(this, Prefs.SHOW_CLOCK)) {
            boolean h24 = android.text.format.DateFormat.is24HourFormat(this);
            SimpleDateFormat f = new SimpleDateFormat(h24 ? "HH:mm:ss" : "hh:mm:ss a",
                    Locale.getDefault());
            addItem(sb, f.format(new Date()), false);
        }

        if (sb.length() == 0) sb.append("(pilih info di aplikasi)");
        tvMain.setText(sb);
    }

    private static String formatSpeed(double bytesPerSec) {
        if (bytesPerSec < 1024) {
            return String.format(Locale.US, "%.0f B/s", bytesPerSec);
        } else if (bytesPerSec < 1024 * 1024) {
            return String.format(Locale.US, "%.1f KB/s", bytesPerSec / 1024);
        } else {
            return String.format(Locale.US, "%.2f MB/s", bytesPerSec / (1024 * 1024));
        }
    }

    // ---------- FPS (Choreographer / vsync) ----------

    private void syncFps() {
        showFps = Prefs.on(this, Prefs.SHOW_FPS);
        if (showFps && !fpsActive) {
            fpsWindowStart = 0;
            frames = 0;
            Choreographer.getInstance().postFrameCallback(this);
            fpsActive = true;
        } else if (!showFps && fpsActive) {
            Choreographer.getInstance().removeFrameCallback(this);
            fpsActive = false;
        }
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        fpsActive = false;
        if (!running || !showFps) return;
        if (fpsWindowStart == 0) {
            fpsWindowStart = frameTimeNanos;
            frames = 0;
        } else {
            frames++;
            long elapsed = frameTimeNanos - fpsWindowStart;
            if (elapsed >= 1_000_000_000L) {
                fps = Math.round(frames * 1_000_000_000f / elapsed);
                frames = 0;
                fpsWindowStart = frameTimeNanos;
                updateText();
            }
        }
        Choreographer.getInstance().postFrameCallback(this);
        fpsActive = true;
    }

    // ---------- Ketukan tiap detik: jaringan, baterai, RAM, jam ----------

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            long rx = TrafficStats.getTotalRxBytes();
            long tx = TrafficStats.getTotalTxBytes();
            boolean supported = rx != TrafficStats.UNSUPPORTED && tx != TrafficStats.UNSUPPORTED;
            if (supported) {
                if (lastTime == 0) {
                    lastRx = rx;
                    lastTx = tx;
                    lastTime = now;
                } else {
                    double dt = (now - lastTime) / 1000.0;
                    if (dt >= 0.5) {
                        rxRate = Math.max(0, (rx - lastRx) / dt);
                        txRate = Math.max(0, (tx - lastTx) / dt);
                        lastRx = rx;
                        lastTx = tx;
                        lastTime = now;
                    }
                }
            }
            updateText();
            // sejajarkan dengan pergantian detik jam HP supaya detik tidak melompat
            long delay = 1000 - (System.currentTimeMillis() % 1000) + 5;
            handler.postDelayed(this, delay);
        }
    };

    // ---------- Ping (TCP ke 1.1.1.1:443) ----------

    private void startPing() {
        if (pingThread != null) return;
        pingThread = new Thread(() -> {
            while (running) {
                if (Prefs.on(OverlayService.this, Prefs.SHOW_PING)) {
                    pingMs = measurePing();
                }
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "ping");
        pingThread.setDaemon(true);
        pingThread.start();
    }

    private static int measurePing() {
        long t0 = SystemClock.elapsedRealtime();
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("1.1.1.1", 443), 2000);
            return (int) (SystemClock.elapsedRealtime() - t0);
        } catch (Exception e) {
            return -1;
        }
    }
}
