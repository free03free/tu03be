package com.example.ytbg;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;

import java.util.Locale;

/** حماية التطبيق: قفل بقفل الجهاز، منع لقطات الشاشة، وقائمة النطاقات المسموحة للوضع الصارم. */
final class Guard {
    static final int REQ_LOCK = 4490;
    /** خيارات القفل: 0 معطّل، 1 عند كل فتح، 2 بعد دقيقة، 3 بعد 5 دقائق. */
    static final String[] LOCK_LABELS = {"معطّل", "عند كل فتح", "بعد دقيقة من الخروج", "بعد 5 دقائق من الخروج"};
    private static final long[] GRACE = {0, 3000, 60000, 300000};

    private static boolean unlocked = false;
    private static boolean asking = false;
    private static long lastActive = 0;
    /** شاشة النمط الحالية ونشاطها، وهل نحن في مسار «نسيت النمط؟» (التحقق بقفل الجهاز). */
    private static android.app.Dialog dlg = null;
    private static Activity dlgOwner = null;
    private static boolean forgot = false;

    private static final String[] STRICT_SUFFIXES = {
            "youtube.com", "youtube-nocookie.com", "ytimg.com", "googlevideo.com", "googleapis.com",
            "gstatic.com", "googleusercontent.com", "ggpht.com", "google.com"};

    /** هل النطاق مسموح في الوضع الصارم؟ */
    static boolean strictHostAllowed(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.US);
        for (String s : STRICT_SUFFIXES) {
            if (h.equals(s) || h.endsWith("." + s)) return true;
        }
        return false;
    }

    private static android.content.SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE);
    }

    /** يمنع لقطات الشاشة ويُخفي المعاينة في «التطبيقات الأخيرة» إن فُعّل الخيار. */
    private static boolean booted = false;

    static void applySecure(Activity a) {
        try {
            if (!booted) {   // ريموت الهاتف لا يعمل إلا بعد تفعيل صريح في كل تشغيل للتطبيق
                booted = true;
                sp(a).edit().putBoolean("rc_on", false).apply();
            }
            if (sp(a).getBoolean("secure_flag", false)) {
                a.getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
            }
        } catch (Throwable ignored) { }
    }

    private static boolean lockNeeded(Activity a) {
        int mode = Math.max(0, Math.min(GRACE.length - 1, sp(a).getInt("app_lock", 0)));
        if (mode == 0) return false;
        if (!unlocked) return true;
        return SystemClock.elapsedRealtime() - lastActive > GRACE[mode];
    }

    /** يُستدعى من onResume في كل نشاط. */
    static void onResume(Activity a) {
        try {
            if (!lockNeeded(a)) {
                a.getWindow().getDecorView().setVisibility(View.VISIBLE);
                return;
            }
            if (PatternLock.has(a)) {   // نمط خاص بالتطبيق (مستقل عن قفل الجهاز)
                a.getWindow().getDecorView().setVisibility(View.INVISIBLE);
                showPattern(a);
                return;
            }
            KeyguardManager km = (KeyguardManager) a.getSystemService(Context.KEYGUARD_SERVICE);
            if (km == null || !km.isDeviceSecure()) return;   // لا قفل للجهاز: لا يمكن فرض القفل
            a.getWindow().getDecorView().setVisibility(View.INVISIBLE);
            if (asking) return;
            Intent i = km.createConfirmDeviceCredentialIntent("فتح التطبيق", "أدخل قفل الجهاز للمتابعة");
            if (i == null) {
                a.getWindow().getDecorView().setVisibility(View.VISIBLE);
                return;
            }
            asking = true;
            a.startActivityForResult(i, REQ_LOCK);
        } catch (Throwable t) {
            asking = false;
            try { a.getWindow().getDecorView().setVisibility(View.VISIBLE); } catch (Throwable ignored) { }
        }
    }

    /** يُستدعى من onPause. */
    static void onPause() {
        if (unlocked) lastActive = SystemClock.elapsedRealtime();
    }

    /** true إن كانت النتيجة تخص القفل. */
    static boolean handleResult(Activity a, int req, int res) {
        if (req != REQ_LOCK) return false;
        if (forgot) {   // مسار «نسيت النمط؟»: نجاح قفل الجهاز يحذف النمط، والفشل يُبقي شاشة النمط
            forgot = false;
            if (res == Activity.RESULT_OK) {
                PatternLock.clear(a);
                unlockNow(a);
            }
            return true;
        }
        asking = false;
        if (res == Activity.RESULT_OK) {
            unlocked = true;
            lastActive = SystemClock.elapsedRealtime();
            a.getWindow().getDecorView().setVisibility(View.VISIBLE);
        } else {
            unlocked = false;
            a.finishAffinity();
        }
        return true;
    }

    /** يُستدعى بعد تعيين نمط جديد حتى لا يُطلب فورًا. */
    static void markUnlocked() {
        unlocked = true;
        lastActive = SystemClock.elapsedRealtime();
    }

    private static void dismissDlg() {
        try {
            if (dlg != null) dlg.dismiss();
        } catch (Throwable ignored) { }
        dlg = null;
        dlgOwner = null;
    }

    private static void unlockNow(Activity a) {
        unlocked = true;
        asking = false;
        lastActive = SystemClock.elapsedRealtime();
        dismissDlg();
        try {
            a.getWindow().getDecorView().setVisibility(View.VISIBLE);
        } catch (Throwable ignored) { }
    }

    /** يعرض شاشة النمط فوق النشاط (مرة واحدة لكل نشاط حتى يُفتح القفل). */
    private static void showPattern(final Activity a) {
        if (dlg != null && dlgOwner == a && dlg.isShowing() && !a.isFinishing() && !a.isDestroyed()) return;
        dismissDlg();
        asking = true;
        dlgOwner = a;
        Runnable forgotAction = null;
        if (deviceSecure(a)) {
            forgotAction = () -> new android.app.AlertDialog.Builder(a)
                    .setTitle("نسيت النمط؟")
                    .setMessage("سنطلب قفل الجهاز. عند نجاحه يُحذف النمط الحالي، وتعيّن نمطًا جديدًا من الإعدادات.")
                    .setPositiveButton("متابعة", (d, w) -> {
                        try {
                            KeyguardManager km = (KeyguardManager) a.getSystemService(Context.KEYGUARD_SERVICE);
                            Intent i = km == null ? null
                                    : km.createConfirmDeviceCredentialIntent("استرجاع الدخول", "أدخل قفل الجهاز لحذف النمط");
                            if (i != null) {
                                forgot = true;
                                a.startActivityForResult(i, REQ_LOCK);
                            }
                        } catch (Throwable ignored) {
                            forgot = false;
                        }
                    })
                    .setNegativeButton("إلغاء", null).show();
        }
        dlg = PatternLock.ask(a, "التطبيق مقفل", "ارسم النمط لفتح التطبيق", false,
                () -> unlockNow(a),
                () -> {   // زر الرجوع: خروج من التطبيق دون كشف محتواه
                    unlocked = false;
                    asking = false;
                    dismissDlg();
                    a.finishAffinity();
                },
                forgotAction);
    }

    static boolean deviceSecure(Context c) {
        KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceSecure();
    }
}
