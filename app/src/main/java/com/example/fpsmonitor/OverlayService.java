package com.example.fpsmonitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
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

import java.util.Locale;

public class OverlayService extends Service implements Choreographer.FrameCallback {

    static final String ACTION_STOP = "com.example.fpsmonitor.STOP";
    private static final String CHANNEL_ID = "monitor";
    private static final int NOTIF_ID = 1;

    static volatile boolean running = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private WindowManager.LayoutParams lp;
    private LinearLayout root;
    private LinearLayout panel;
    private TextView tvMain;
    private TextView tvBright;
    private SeekBar seek;
    private boolean expanded = false;
    private boolean attached = false;
    private boolean askedWrite = false;

    // FPS
    private int frames = 0;
    private long fpsWindowStart = 0;
    private int fps = 0;

    // Jaringan
    private long lastRx = 0, lastTx = 0, lastTime = 0;
    private double rxRate = 0, txRate = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        startAsForeground();

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izin tampil di atas aplikasi lain belum aktif", Toast.LENGTH_LONG).show();
            stopSelf();
            return;
        }

        buildView();
        wm.addView(root, lp);
        attached = true;
        running = true;

        updateText();
        Choreographer.getInstance().postFrameCallback(this);
        handler.post(netTick);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        Choreographer.getInstance().removeFrameCallback(this);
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

    private void startAsForeground() {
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
    }

    // ---------- Tampilan overlay ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void buildView() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xD9111418);
        bg.setCornerRadius(dp(14));
        root.setBackground(bg);
        root.setPadding(dp(10), dp(6), dp(10), dp(6));

        tvMain = new TextView(this);
        tvMain.setTextColor(0xFFFFFFFF);
        tvMain.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvMain.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        root.addView(tvMain, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);

        tvBright = new TextView(this);
        tvBright.setTextColor(0xFFCCCCCC);
        tvBright.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = dp(8);
        panel.addView(tvBright, tp);

        seek = new SeekBar(this);
        seek.setMax(254);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (!Brightness.canWrite(OverlayService.this)) {
                    if (!askedWrite) {
                        askedWrite = true;
                        Toast.makeText(OverlayService.this,
                                "Aktifkan izin ubah pengaturan sistem", Toast.LENGTH_LONG).show();
                        Brightness.requestPermission(OverlayService.this);
                    }
                    return;
                }
                Brightness.set(OverlayService.this, progress + 1);
                updateBrightLabel(progress + 1);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        panel.addView(seek, new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button btnMin = smallButton("Kecilkan");
        btnMin.setOnClickListener(v -> setExpanded(false));
        Button btnClose = smallButton("Tutup");
        btnClose.setOnClickListener(v -> stopSelf());
        row.addView(btnMin, new LinearLayout.LayoutParams(0, dp(36), 1f));
        row.addView(btnClose, new LinearLayout.LayoutParams(0, dp(36), 1f));
        panel.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(panel);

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
        lp.x = dp(12);
        lp.y = dp(80);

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
                        if (moved) {
                            lp.x = startX + (int) dx;
                            lp.y = startY + (int) dy;
                            wm.updateViewLayout(root, lp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) setExpanded(!expanded);
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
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
            int cur = Brightness.get(this);
            seek.setProgress(Math.max(0, Math.min(254, cur - 1)));
            updateBrightLabel(cur);
            askedWrite = false;
        }
        panel.setVisibility(expanded ? View.VISIBLE : View.GONE);
        updateText();
    }

    private void updateBrightLabel(int value) {
        tvBright.setText(String.format(Locale.US, "Kecerahan: %d%%", Brightness.percent(value)));
    }

    private void updateText() {
        String down = formatSpeed(rxRate);
        String up = formatSpeed(txRate);
        if (expanded) {
            tvMain.setText(String.format(Locale.US,
                    "FPS  %d\n\u2193 %s\n\u2191 %s", fps, down, up));
        } else {
            tvMain.setText(String.format(Locale.US,
                    "%d FPS  \u2193 %s", fps, down));
        }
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

    @Override
    public void doFrame(long frameTimeNanos) {
        if (!running) return;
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
    }

    // ---------- Kecepatan jaringan (TrafficStats) ----------

    private final Runnable netTick = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            long rx = TrafficStats.getTotalRxBytes();
            long tx = TrafficStats.getTotalTxBytes();
            if (lastTime != 0
                    && rx != TrafficStats.UNSUPPORTED
                    && tx != TrafficStats.UNSUPPORTED) {
                double dt = (now - lastTime) / 1000.0;
                if (dt > 0) {
                    rxRate = Math.max(0, (rx - lastRx) / dt);
                    txRate = Math.max(0, (tx - lastTx) / dt);
                }
            }
            lastRx = rx;
            lastTx = tx;
            lastTime = now;
            updateText();
            handler.postDelayed(this, 1000);
        }
    };
}
