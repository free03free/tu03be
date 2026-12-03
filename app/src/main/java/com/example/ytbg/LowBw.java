package com.example.ytbg;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

/**
 * وضع الصبيب الضعيف: يحدد سقف جودة الفيديو.
 * الإعداد "lowbw": 0 = إيقاف، 1 = ضعيف (240p)، 2 = ضعيف جدًا (144p)، 3 = تلقائي، 4 = 2G.
 * النتيجة الفعلية من level(): 0 بلا سقف، 1 = 240p، 2 = 144p، 3 = 144p مع تخزين مسبق وحجب الصور.
 */
public final class LowBw {
    private LowBw() { }

    public static int pref(Context c) {
        return c.getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE).getInt("lowbw", 0);
    }

    /** مدة التخزين المسبق بالثواني في وضع 2G (15 أو 30 أو 60). */
    public static int bufSecs(Context c) {
        int v = c.getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE).getInt("lowbw_buf", 30);
        return (v == 15 || v == 60) ? v : 30;
    }

    public static int level(Context c) {
        int p = pref(c);
        if (p == 4) return 3;
        if (p != 3) return Math.max(0, Math.min(2, p));
        // تلقائي: قراءة تقدير سرعة الوصلة من النظام (تقدير اسمي وليس قياسًا فعليًا للسرعة)
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) return 0;
            int kbps = nc.getLinkDownstreamBandwidthKbps();
            if (kbps <= 0) return 0;
            if (kbps < 150) return 3;
            if (kbps < 400) return 2;
            if (kbps < 1500) return 1;
        } catch (Throwable ignored) { }
        return 0;
    }

    /** اسم الجودة في واجهة IFrame/المتصفح. */
    public static String quality(int level) {
        return level >= 2 ? "tiny" : "small";
    }
}
