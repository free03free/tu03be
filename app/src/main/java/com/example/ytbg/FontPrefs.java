package com.example.ytbg;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * خط مخصص يتحكم فيه المستخدم: نوع الخط (النظام / Sans / Serif / Monospace / ملف .ttf أو .otf من الجهاز)،
 * غامق، حجم نص التطبيق (البطاقات والمكتبة والإعدادات)، وحجم عناوين صفحة يوتيوب.
 * المفاتيح: font_mode, font_bold, font_ui_pct, title_pct. الملف المخصص: files/custom_font.ttf
 */
final class FontPrefs {
    static final String[] MODE_NAMES = {"النظام", "Sans", "Serif", "Mono", "ملف مخصص"};
    static final int MAX_FILE = 8 * 1024 * 1024;   // حد أقصى 8 ميغابايت للملف
    private static String b64Cache = null;
    private static long b64Stamp = -1;

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE);
    }

    static File customFile(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), "custom_font.ttf");
    }

    static int mode(Context c) {
        int m = sp(c).getInt("font_mode", 0);
        if (m < 0 || m > 4) m = 0;
        if (m == 4 && !customFile(c).exists()) m = 0;
        return m;
    }

    static boolean bold(Context c) {
        return sp(c).getBoolean("font_bold", false);
    }

    /** نسبة حجم نص التطبيق: من 1% دون حد عملي (سقف تقني 100000 لتفادي تجاوز الأرقام). */
    static int uiPct(Context c) {
        return Math.max(1, Math.min(100000, sp(c).getInt("font_ui_pct", 100)));
    }

    static float uiScale(Context c) {
        return uiPct(c) / 100f;
    }

    /** نسبة حجم عناوين يوتيوب: من 1% دون حد عملي. */
    static int titlePct(Context c) {
        return Math.max(1, Math.min(100000, sp(c).getInt("title_pct", 100)));
    }

    /** نسبة حجم تفاصيل الفيديوهات المقترحة (القناة والمشاهدات): من 1%. */
    static int metaPct(Context c) {
        return Math.max(1, Math.min(100000, sp(c).getInt("meta_pct", 100)));
    }

    /** تكبير/تصغير كل نص صفحة يوتيوب (WebView.setTextZoom): 10%–500%. */
    static int pagePct(Context c) {
        return Math.max(10, Math.min(500, sp(c).getInt("page_zoom", 100)));
    }

    // ---- نمط الترجمة (CC) داخل صفحة يوتيوب ----
    static final String[] CAP_COLOR_NAMES = {"الافتراضي", "أبيض", "أصفر", "سماوي"};
    static final String[] CAP_COLORS = {"", "#ffffff", "#ffeb3b", "#00e5ff"};
    static final String[] CAP_BG_NAMES = {"الافتراضي", "أسود شبه معتم", "شفاف"};
    static final String[] CAP_BGS = {"", "rgba(0,0,0,0.75)", "transparent"};

    static int capPct(Context c) {
        return Math.max(20, Math.min(400, sp(c).getInt("cap_pct", 100)));
    }

    static String capColor(Context c) {
        int i = sp(c).getInt("cap_color", 0);
        return CAP_COLORS[i < 0 || i >= CAP_COLORS.length ? 0 : i];
    }

    static String capBg(Context c) {
        int i = sp(c).getInt("cap_bg", 0);
        return CAP_BGS[i < 0 || i >= CAP_BGS.length ? 0 : i];
    }

    static boolean capActive(Context c) {
        return capPct(c) != 100 || !capColor(c).isEmpty() || !capBg(c).isEmpty();
    }

    static Typeface base(Context c) {
        switch (mode(c)) {
            case 1: return Typeface.SANS_SERIF;
            case 2: return Typeface.SERIF;
            case 3: return Typeface.MONOSPACE;
            case 4:
                try {
                    return Typeface.createFromFile(customFile(c));
                } catch (Throwable e) {
                    return Typeface.DEFAULT;
                }
            default: return Typeface.DEFAULT;
        }
    }

    /** الخط الفعلي: غامق إن طلبه العنصر أو فعّله المستخدم. */
    static Typeface face(Context c, boolean wantBold) {
        boolean b = wantBold || bold(c);
        Typeface t = base(c);
        return b ? Typeface.create(t, Typeface.BOLD) : t;
    }

    /** يحفظ ملف الخط المختار ويتحقق منه. يرجع null عند النجاح أو نص الخطأ. */
    static String importFont(Context c, Uri uri) {
        File tmp = new File(c.getApplicationContext().getFilesDir(), "custom_font.tmp");
        try (InputStream in = c.getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(tmp)) {
            if (in == null) return "تعذّر فتح الملف";
            byte[] buf = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_FILE) {
                    tmp.delete();
                    return "الملف كبير (الحد 8 ميغابايت)";
                }
                out.write(buf, 0, n);
            }
        } catch (Exception e) {
            tmp.delete();
            return "تعذّر قراءة الملف";
        }
        try {
            Typeface.createFromFile(tmp);   // يرمي استثناء إن لم يكن خطًا صالحًا
            if (Typeface.createFromFile(tmp) == null) throw new RuntimeException();
        } catch (Throwable e) {
            tmp.delete();
            return "الملف ليس خطًا صالحًا (استخدم .ttf أو .otf)";
        }
        File dst = customFile(c);
        if (dst.exists()) dst.delete();
        if (!tmp.renameTo(dst)) {
            tmp.delete();
            return "تعذّر حفظ الخط";
        }
        b64Cache = null;
        b64Stamp = -1;
        sp(c).edit().putInt("font_mode", 4).apply();
        return null;
    }

    static void removeCustom(Context c) {
        customFile(c).delete();
        b64Cache = null;
        b64Stamp = -1;
        if (sp(c).getInt("font_mode", 0) == 4) sp(c).edit().putInt("font_mode", 0).apply();
    }

    /** اسم العائلة لـ CSS في صفحة يوتيوب ("" = دون تغيير). */
    static String cssFamily(Context c) {
        switch (mode(c)) {
            case 1: return "sans-serif";
            case 2: return "serif";
            case 3: return "monospace";
            case 4: return "ytbgcf";
            default: return "";
        }
    }

    /** الملف المخصص كـ base64 (مخزَّن مؤقتًا) لحقنه في الصفحة، أو null. */
    static String base64(Context c) {
        File f = customFile(c);
        if (!f.exists()) return null;
        if (b64Cache != null && b64Stamp == f.lastModified()) return b64Cache;
        try (InputStream in = new java.io.FileInputStream(f)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            b64Cache = Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
            b64Stamp = f.lastModified();
            return b64Cache;
        } catch (Exception e) {
            return null;
        }
    }
}
