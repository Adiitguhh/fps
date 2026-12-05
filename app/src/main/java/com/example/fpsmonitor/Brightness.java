package com.example.fpsmonitor;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

final class Brightness {
    private Brightness() {}

    static boolean canWrite(Context c) {
        return Settings.System.canWrite(c);
    }

    /** Nilai 1..255 */
    static int get(Context c) {
        try {
            return Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
        } catch (Settings.SettingNotFoundException e) {
            return 128;
        }
    }

    /** Nilai 1..255, otomatis mematikan mode kecerahan otomatis. */
    static void set(Context c, int value) {
        int v = Math.max(1, Math.min(255, value));
        Settings.System.putInt(c.getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, v);
    }

    static int percent(int value) {
        return Math.round(value * 100f / 255f);
    }

    static void requestPermission(Context c) {
        Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:" + c.getPackageName()));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }
}
