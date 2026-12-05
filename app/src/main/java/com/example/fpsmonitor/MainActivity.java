package com.example.fpsmonitor;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class MainActivity extends Activity {

    private TextView status;
    private TextView brightLabel;
    private Button btnToggle;
    private SeekBar seek;
    private boolean askedWrite = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(40), dp(20), dp(20));
        sv.addView(col);

        TextView title = new TextView(this);
        title.setText("FPS & Net Monitor");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        col.addView(title);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        add(col, status);

        Button btnOverlay = new Button(this);
        btnOverlay.setText("1. Izinkan tampil di atas aplikasi lain");
        btnOverlay.setAllCaps(false);
        btnOverlay.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));
        add(col, btnOverlay);

        Button btnWrite = new Button(this);
        btnWrite.setText("2. Izinkan ubah kecerahan");
        btnWrite.setAllCaps(false);
        btnWrite.setOnClickListener(v -> Brightness.requestPermission(this));
        add(col, btnWrite);

        brightLabel = new TextView(this);
        brightLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        add(col, brightLabel);

        seek = new SeekBar(this);
        seek.setMax(254);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (!Brightness.canWrite(MainActivity.this)) {
                    if (!askedWrite) {
                        askedWrite = true;
                        Toast.makeText(MainActivity.this,
                                "Aktifkan izin ubah pengaturan sistem", Toast.LENGTH_LONG).show();
                        Brightness.requestPermission(MainActivity.this);
                    }
                    return;
                }
                Brightness.set(MainActivity.this, progress + 1);
                updateBrightLabel(progress + 1);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        col.addView(seek, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        btnToggle = new Button(this);
        btnToggle.setAllCaps(false);
        btnToggle.setOnClickListener(v -> toggle());
        add(col, btnToggle);

        TextView note = new TextView(this);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        note.setText("Cara pakai: ketuk overlay untuk membuka/menutup panel, seret untuk "
                + "memindahkan.\n\nKecepatan jaringan dibaca dari TrafficStats (total semua "
                + "aplikasi, Wi-Fi + data seluler).\n\nFPS adalah frame rate tampilan (vsync) "
                + "yang diukur lewat Choreographer. Android tidak mengizinkan aplikasi biasa "
                + "membaca FPS aplikasi/game lain tanpa root atau ADB.");
        add(col, note);

        setContentView(sv);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        askedWrite = false;
        int cur = Brightness.get(this);
        seek.setProgress(Math.max(0, Math.min(254, cur - 1)));
        updateBrightLabel(cur);
        refresh();
    }

    private void toggle() {
        if (OverlayService.running) {
            stopService(new Intent(this, OverlayService.class));
        } else {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Aktifkan izin tampil di atas aplikasi lain dulu",
                        Toast.LENGTH_LONG).show();
                return;
            }
            Intent i = new Intent(this, OverlayService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            moveTaskToBack(true);
        }
        btnToggle.postDelayed(this::refresh, 400);
    }

    private void refresh() {
        status.setText(String.format(Locale.US,
                "Izin overlay: %s\nIzin kecerahan: %s\nMonitor: %s",
                Settings.canDrawOverlays(this) ? "aktif" : "belum",
                Brightness.canWrite(this) ? "aktif" : "belum",
                OverlayService.running ? "berjalan" : "mati"));
        btnToggle.setText(OverlayService.running ? "Matikan monitor" : "Nyalakan monitor");
    }

    private void updateBrightLabel(int value) {
        brightLabel.setText(String.format(Locale.US, "Kecerahan: %d%%", Brightness.percent(value)));
    }

    private void add(LinearLayout col, View v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(14);
        col.addView(v, p);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
