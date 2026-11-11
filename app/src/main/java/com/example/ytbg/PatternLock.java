package com.example.ytbg;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** قفل بنمط خاص بالتطبيق وحده (مستقل عن نمط الهاتف). يُخزَّن ملح وتجزئة فقط، لا النمط نفسه. */
final class PatternLock {
    private static final String K_HASH = "lock_ptn";
    private static final String K_SALT = "lock_salt";
    private static final String K_FAIL = "lock_fail";
    private static final String K_UNTIL = "lock_until";

    private PatternLock() { }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE);
    }

    // ---------- التخزين ----------
    static boolean has(Context c) {
        SharedPreferences p = sp(c);
        String h = p.getString(K_HASH, ""), s = p.getString(K_SALT, "");
        return h.length() == 64 && s.length() == 32 && PatternMath.unhex(h) != null && PatternMath.unhex(s) != null;
    }

    static void save(Context c, String pattern) {
        byte[] salt = PatternMath.newSalt();
        sp(c).edit().putString(K_SALT, PatternMath.hex(salt))
                .putString(K_HASH, PatternMath.hex(PatternMath.hash(salt, pattern)))
                .putInt(K_FAIL, 0).putLong(K_UNTIL, 0L).commit();
    }

    static void clear(Context c) {
        sp(c).edit().remove(K_SALT).remove(K_HASH).remove(K_FAIL).remove(K_UNTIL).commit();
    }

    private static boolean verify(Context c, String pattern) {
        SharedPreferences p = sp(c);
        return PatternMath.matches(PatternMath.unhex(p.getString(K_SALT, "")),
                PatternMath.unhex(p.getString(K_HASH, "")), pattern);
    }

    /** المتبقي من فترة الحظر بالمللي ثانية (0 إن لم يكن محظورًا). */
    private static long lockRemaining(Context c) {
        long left = sp(c).getLong(K_UNTIL, 0L) - System.currentTimeMillis();
        // لو عُبث بالساعة وصار الحظر أطول من أقصى مدة فلا نصدّقه
        if (left > 900_000L) {
            sp(c).edit().putLong(K_UNTIL, System.currentTimeMillis() + 900_000L).commit();
            return 900_000L;
        }
        return Math.max(0L, left);
    }

    private static void recordFail(Context c) {
        SharedPreferences p = sp(c);
        int f = p.getInt(K_FAIL, 0) + 1;
        long ms = PatternMath.lockoutMs(f);
        p.edit().putInt(K_FAIL, f).putLong(K_UNTIL, ms > 0 ? System.currentTimeMillis() + ms : 0L).commit();
    }

    private static void resetFails(Context c) {
        sp(c).edit().putInt(K_FAIL, 0).putLong(K_UNTIL, 0L).commit();
    }

    // ---------- الواجهة ----------
    private static boolean dark(Context c) {
        int t = sp(c).getInt("theme", 0);
        if (t == 1) return false;
        if (t == 2) return true;
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private static final class Panel {
        Dialog dlg;
        TextView title, msg;
        PatternView pv;
        LinearLayout actions;
        int fg, sub, chip;
    }

    private static TextView textView(Activity a, String t, float sp, int color, boolean bold) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextSize(sp * FontPrefs.uiScale(a));
        v.setTextColor(color);
        v.setTypeface(FontPrefs.face(a, bold));
        v.setGravity(Gravity.CENTER);
        return v;
    }

    private static TextView actionButton(Activity a, Panel p, String t, View.OnClickListener l) {
        TextView b = textView(a, t, 14, p.fg, true);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(a, 14));
        g.setColor(p.chip);
        b.setBackground(g);
        b.setPadding(dp(a, 18), dp(a, 11), dp(a, 18), dp(a, 11));
        b.setClickable(true);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(a, 6), 0, dp(a, 6), 0);
        p.actions.addView(b, lp);
        return b;
    }

    /** شاشة كاملة معتمة: عنوان، رسالة، لوحة النمط، وصف أزرار. */
    private static Panel panel(final Activity a, String title, String msg, final Runnable onBack) {
        final boolean dk = dark(a);
        final Panel p = new Panel();
        p.fg = dk ? 0xFFF1F3F7 : 0xFF14171C;
        p.sub = dk ? 0xFF9BA3B1 : 0xFF5E6675;
        p.chip = dk ? 0xFF262A33 : 0xFFE8EBF0;
        int bg = dk ? 0xFF0E1014 : 0xFFF3F4F7;

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(dp(a, 24), dp(a, 24), dp(a, 24), dp(a, 24));
        col.setBackgroundColor(bg);

        p.title = textView(a, title, 22, p.fg, true);
        col.addView(p.title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        p.msg = textView(a, msg, 14, p.sub, false);
        p.msg.setMinLines(2);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.topMargin = dp(a, 8);
        mp.bottomMargin = dp(a, 16);
        col.addView(p.msg, mp);

        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int size = Math.max(dp(a, 220), Math.min(dp(a, 340), Math.round(Math.min(dm.widthPixels, dm.heightPixels) * 0.7f)));
        p.pv = new PatternView(a);
        p.pv.setColors(p.sub, 0xFFE5384D, 0xFFFF3B30);
        col.addView(p.pv, new LinearLayout.LayoutParams(size, size));

        p.actions = new LinearLayout(a);
        p.actions.setOrientation(LinearLayout.HORIZONTAL);
        p.actions.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        ap.topMargin = dp(a, 20);
        col.addView(p.actions, ap);

        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        sv.setBackgroundColor(bg);
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        p.dlg = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        p.dlg.setContentView(sv);
        p.dlg.setCancelable(false);
        p.dlg.setOnKeyListener((d, code, ev) -> {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (ev.getAction() == KeyEvent.ACTION_UP && onBack != null) onBack.run();
                return true;
            }
            return false;
        });
        Window w = p.dlg.getWindow();
        if (w != null) {   // لا لقطات شاشة لشاشة النمط
            w.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        }
        return p;
    }

    private static String fmt(long ms) {
        long s = (ms + 999) / 1000;
        return s >= 60 ? (s / 60) + " د " + (s % 60) + " ث" : s + " ث";
    }

    /**
     * يطلب النمط الحالي. onOk عند الصحة. onBack عند زر الرجوع أو «إلغاء».
     * onForgot (اختياري) يضيف زر «نسيت النمط؟». يُرجع النافذة ليتحكم بها المستدعي.
     */
    static Dialog ask(final Activity a, String title, final String msg, boolean showCancel,
                      final Runnable onOk, final Runnable onBack, final Runnable onForgot) {
        final Panel p = panel(a, title, msg, onBack);
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            long left = lockRemaining(a);
            if (left > 0) {
                p.pv.setInputEnabled(false);
                p.msg.setText("محاولات خاطئة كثيرة. انتظر " + fmt(left) + " ثم حاول.");
                h.postDelayed(tick[0], 1000);
            } else {
                p.pv.setInputEnabled(true);
                p.msg.setText(msg);
            }
        };
        p.pv.setListener(pat -> {
            if (lockRemaining(a) > 0) {
                p.pv.clear();
                return;
            }
            if (PatternMath.valid(pat) && verify(a, pat)) {
                resetFails(a);
                h.removeCallbacks(tick[0]);
                onOk.run();
                return;
            }
            recordFail(a);
            p.pv.showError();
            if (lockRemaining(a) > 0) {
                h.removeCallbacks(tick[0]);
                tick[0].run();
            } else {
                p.msg.setText("النمط غير صحيح. حاول مرة أخرى.");
            }
        });
        if (onForgot != null) actionButton(a, p, "نسيت النمط؟", v -> onForgot.run());
        if (showCancel) actionButton(a, p, "إلغاء", v -> {
            if (onBack != null) onBack.run();
        });
        p.dlg.setOnDismissListener(d -> h.removeCallbacks(tick[0]));
        p.dlg.show();
        tick[0].run();
        return p.dlg;
    }

    /** تعيين نمط جديد بخطوتين (رسم ثم تأكيد). onDone بعد الحفظ. */
    static void setup(final Activity a, final Runnable onDone) {
        final String hint = "ارسم نمطًا يصل 4 نقاط على الأقل دون رفع إصبعك."
                + (Guard.deviceSecure(a) ? "" : "\nتنبيه: جهازك بلا قفل شاشة، فلا استرجاع إن نسيت النمط.");
        final Panel p = panel(a, "نمط جديد للتطبيق", hint, null);
        final String[] first = new String[1];
        p.dlg.setOnKeyListener((d, code, ev) -> {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (ev.getAction() == KeyEvent.ACTION_UP) p.dlg.dismiss();
                return true;
            }
            return false;
        });
        p.pv.setListener(pat -> {
            if (pat.length() < PatternMath.MIN_DOTS) {
                p.msg.setText("النمط قصير: صِل " + PatternMath.MIN_DOTS + " نقاط على الأقل.");
                p.pv.showError();
                return;
            }
            if (first[0] == null) {
                first[0] = pat;
                p.title.setText("تأكيد النمط");
                p.msg.setText("ارسم النمط نفسه مرة ثانية.");
                p.pv.clear();
                return;
            }
            if (first[0].equals(pat)) {
                save(a, pat);
                p.dlg.dismiss();
                if (onDone != null) onDone.run();
            } else {
                first[0] = null;
                p.title.setText("نمط جديد للتطبيق");
                p.msg.setText("النمطان غير متطابقين. ابدأ من جديد.");
                p.pv.showError();
            }
        });
        actionButton(a, p, "إلغاء", v -> p.dlg.dismiss());
        p.dlg.show();
    }
}
