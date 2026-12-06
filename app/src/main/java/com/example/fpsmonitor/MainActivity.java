package com.example.fpsmonitor;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class MainActivity extends Activity {

    private static final int[] COLORS = {
            0xFFFFFFFF, 0xFF4CD964, 0xFFFFD60A, 0xFF40C8E0, 0xFFFF9F0A, 0xFFFF6B9D
    };

    private static final String[][] GUIDE = {
            {"Selamat datang",
                    "Aplikasi ini menampilkan jendela kecil melayang di atas aplikasi lain, berisi: "
                            + "FPS, kecepatan unduh/unggah, ping, baterai, suhu, pemakaian RAM, dan jam.\n\n"
                            + "Semua info bisa kamu pilih sendiri, dan jendelanya bisa digeser."},
            {"Langkah 1: Izin tampil",
                    "Ketuk tombol \"1. Izinkan tampil di atas aplikasi lain\", cari aplikasi ini, "
                            + "lalu aktifkan. Tanpa izin ini jendela tidak bisa muncul.\n\n"
                            + "Izin kecerahan sudah tidak diperlukan lagi."},
            {"Langkah 2: Agar tidak mati sendiri",
                    "Ketuk tombol \"2. Agar tidak mati sendiri (baterai)\", lalu pilih Izinkan, "
                            + "supaya Android tidak menghentikan aplikasi saat menghemat baterai.\n\n"
                            + "Baca juga halaman terakhir panduan ini."},
            {"Langkah 3: Nyalakan",
                    "Ketuk \"3. Nyalakan monitor\". Jendela muncul dan aplikasi pindah ke latar belakang.\n\n"
                            + "Untuk mematikan: ketuk Tutup di jendela, tombol Matikan di notifikasi, "
                            + "atau tombol di aplikasi ini."},
            {"Memakai jendela",
                    "- Ketuk jendela untuk membuka panel. Ketuk lagi atau tombol Kecilkan untuk memperkecil.\n"
                            + "- Seret untuk memindahkan. Posisi terakhir diingat.\n"
                            + "- Di panel ada slider transparansi dan tombol Tutup."},
            {"Pengaturan",
                    "Di halaman utama: centang info yang mau ditampilkan, pilih warna teks, ukuran teks, "
                            + "transparansi jendela, dan kunci posisi.\n\nPerubahan langsung terlihat di jendela."},
            {"Soal akurasi",
                    "- FPS = frame rate tampilan HP, bukan FPS game. Android tidak mengizinkan aplikasi "
                            + "membaca FPS aplikasi lain tanpa root/ADB.\n"
                            + "- Kecepatan jaringan = total semua aplikasi, dihitung tiap detik.\n"
                            + "- Ping = waktu respon ke server Cloudflare (1.1.1.1), bukan server game.\n"
                            + "- Suhu = suhu baterai, bukan CPU.\n"
                            + "- RAM = pemakaian memori seluruh sistem."},
            {"Agar tidak dimatikan pembersih RAM",
                    "Pembersih RAM bawaan HP bisa menghentikan paksa aplikasi. Cara mencegahnya:\n\n"
                            + "1. Buka daftar aplikasi terbaru, tekan lama kartu aplikasi ini, pilih Kunci (gembok).\n"
                            + "2. Masukkan aplikasi ini ke daftar pengecualian di aplikasi pembersih/keamanan bawaan.\n"
                            + "3. Di pengaturan baterai aplikasi, pilih Tanpa batasan.\n\n"
                            + "Xiaomi/Redmi/POCO: aktifkan Mulai otomatis, dan Hemat baterai: Tanpa batasan.\n"
                            + "Samsung: Baterai > Batas penggunaan di latar belakang > Aplikasi yang tidak pernah tidur > tambahkan aplikasi ini.\n"
                            + "Oppo/Realme/OnePlus: Baterai > izinkan aktivitas latar belakang dan peluncuran otomatis.\n"
                            + "Vivo: Baterai > Konsumsi daya latar belakang > izinkan.\n\n"
                            + "Nama menu bisa berbeda di tiap versi."}
    };

    private LinearLayout col;
    private TextView status;
    private Button btnToggle;
    private View[] swatches;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView sv = new ScrollView(this);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(40), dp(20), dp(32));
        sv.addView(col);

        col.addView(text("FPS & Net Monitor", 26, true));
        status = text("", 15, false);
        add(status, 12);

        add(text("Langkah memulai", 18, true), 20);
        add(button("1. Izinkan tampil di atas aplikasi lain", v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())))), 8);
        add(button("2. Agar tidak mati sendiri (baterai)", v -> requestIgnoreBattery()), 8);
        btnToggle = button("", v -> toggle());
        add(btnToggle, 8);
        add(button("Bantuan / panduan", v -> showGuide(0)), 8);

        add(text("Info yang ditampilkan", 18, true), 24);
        addCheck("FPS", Prefs.SHOW_FPS);
        addCheck("Kecepatan unduh", Prefs.SHOW_DOWN);
        addCheck("Kecepatan unggah", Prefs.SHOW_UP);
        addCheck("Ping", Prefs.SHOW_PING);
        addCheck("Baterai (persen dan pengisian)", Prefs.SHOW_BAT);
        addCheck("Suhu baterai", Prefs.SHOW_TEMP);
        addCheck("Pemakaian RAM", Prefs.SHOW_RAM);
        addCheck("Jam (jam:menit:detik)", Prefs.SHOW_CLOCK);

        add(text("Tampilan jendela", 18, true), 24);
        add(text("Warna teks", 15, false), 8);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        swatches = new View[COLORS.length];
        for (int i = 0; i < COLORS.length; i++) {
            final int c = COLORS[i];
            View sw = new View(this);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(40), dp(40));
            p.rightMargin = dp(8);
            sw.setOnClickListener(x -> {
                Prefs.setInt(this, Prefs.COLOR, c);
                refreshSwatches();
            });
            row.addView(sw, p);
            swatches[i] = sw;
        }
        add(row, 6);
        refreshSwatches();

        final TextView tvSize = text("", 15, false);
        add(tvSize, 16);
        SeekBar sbSize = new SeekBar(this);
        sbSize.setMax(14);
        sbSize.setProgress(Prefs.textSp(this) - 10);
        tvSize.setText("Ukuran teks: " + Prefs.textSp(this) + " sp");
        sbSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                int v = progress + 10;
                tvSize.setText("Ukuran teks: " + v + " sp");
                if (fromUser) Prefs.setInt(MainActivity.this, Prefs.TEXT_SP, v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        add(sbSize, 0);

        final TextView tvBg = text("", 15, false);
        add(tvBg, 16);
        SeekBar sbBg = new SeekBar(this);
        sbBg.setMax(100);
        sbBg.setProgress(Prefs.bgPercent(this));
        tvBg.setText("Transparansi latar jendela: " + Prefs.bgPercent(this) + "% pekat");
        sbBg.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                tvBg.setText("Transparansi latar jendela: " + progress + "% pekat");
                if (fromUser) Prefs.setInt(MainActivity.this, Prefs.BG_PERCENT, progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        add(sbBg, 0);

        addCheck("Kunci posisi jendela (tidak bisa digeser)", Prefs.LOCK);

        TextView note = text("Tips: agar tidak dimatikan pembersih RAM, kunci aplikasi ini di daftar "
                + "aplikasi terbaru. Detailnya ada di Bantuan / panduan.", 13, false);
        add(note, 20);

        setContentView(sv);

        if (Prefs.sp(this).getBoolean(Prefs.INTRO_DONE, false)) {
            requestNotifPermission();
        } else {
            showGuide(0);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    // ---------- Aksi ----------

    private void toggle() {
        if (OverlayService.running) {
            stopService(new Intent(this, OverlayService.class));
        } else {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Aktifkan izin tampil di atas aplikasi lain dulu (langkah 1)",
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

    private boolean ignoringBattery() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void requestIgnoreBattery() {
        if (ignoringBattery()) {
            Toast.makeText(this, "Sudah diizinkan", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    private void refresh() {
        status.setText(String.format(Locale.US,
                "Izin tampil di atas aplikasi: %s\nBebas optimasi baterai: %s\nMonitor: %s",
                Settings.canDrawOverlays(this) ? "aktif" : "belum",
                ignoringBattery() ? "aktif" : "belum",
                OverlayService.running ? "berjalan" : "mati"));
        btnToggle.setText(OverlayService.running ? "3. Matikan monitor" : "3. Nyalakan monitor");
    }

    private void refreshSwatches() {
        int cur = Prefs.color(this);
        for (int i = 0; i < swatches.length; i++) {
            boolean sel = COLORS[i] == cur;
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(COLORS[i]);
            g.setStroke(dp(sel ? 4 : 1), sel ? 0xFF000000 : 0xFF888888);
            swatches[i].setBackground(g);
        }
    }

    private void requestNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    // ---------- Panduan ----------

    private void showGuide(final int page) {
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle((page + 1) + "/" + GUIDE.length + "  " + GUIDE[page][0]);
        b.setMessage(GUIDE[page][1]);
        b.setOnCancelListener(d -> finishGuide());
        if (page < GUIDE.length - 1) {
            b.setPositiveButton("Lanjut", (d, w) -> showGuide(page + 1));
            b.setNeutralButton("Lewati", (d, w) -> finishGuide());
        } else {
            b.setPositiveButton("Selesai", (d, w) -> finishGuide());
        }
        if (page > 0) {
            b.setNegativeButton("Kembali", (d, w) -> showGuide(page - 1));
        }
        b.show();
    }

    private void finishGuide() {
        Prefs.setBool(this, Prefs.INTRO_DONE, true);
        requestNotifPermission();
    }

    // ---------- Pembantu tampilan ----------

    private void addCheck(String label, String key) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        cb.setChecked(Prefs.on(this, key));
        cb.setOnCheckedChangeListener((b, checked) -> Prefs.setBool(this, key, checked));
        add(cb, 2);
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setOnClickListener(l);
        return b;
    }

    private void add(View v, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(topDp);
        col.addView(v, p);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
