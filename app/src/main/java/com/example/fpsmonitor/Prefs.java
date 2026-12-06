package com.example.fpsmonitor;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    static final String SHOW_FPS = "show_fps";
    static final String SHOW_DOWN = "show_down";
    static final String SHOW_UP = "show_up";
    static final String SHOW_PING = "show_ping";
    static final String SHOW_BAT = "show_bat";
    static final String SHOW_TEMP = "show_temp";
    static final String SHOW_RAM = "show_ram";
    static final String SHOW_CLOCK = "show_clock";

    static final String COLOR = "color";
    static final String TEXT_SP = "text_sp";
    static final String BG_PERCENT = "bg_percent";
    static final String LOCK = "lock";
    static final String POS_X = "pos_x";
    static final String POS_Y = "pos_y";
    static final String INTRO_DONE = "intro_done";

    private Prefs() {}

    static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    /** FPS dan unduh aktif secara bawaan, sisanya mati. */
    static boolean on(Context c, String key) {
        boolean def = key.equals(SHOW_FPS) || key.equals(SHOW_DOWN);
        return sp(c).getBoolean(key, def);
    }

    static void setBool(Context c, String key, boolean v) {
        sp(c).edit().putBoolean(key, v).apply();
    }

    static void setInt(Context c, String key, int v) {
        sp(c).edit().putInt(key, v).apply();
    }

    static int color(Context c) {
        return sp(c).getInt(COLOR, 0xFFFFFFFF);
    }

    static int textSp(Context c) {
        return sp(c).getInt(TEXT_SP, 14);
    }

    static int bgPercent(Context c) {
        return sp(c).getInt(BG_PERCENT, 85);
    }
}
