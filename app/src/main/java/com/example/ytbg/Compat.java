package com.example.ytbg;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.view.WindowManager;

import java.util.Collections;

/** توافق مع أندرويد 7 (API 24): استدعاءات ظهرت في أندرويد 8 (API 26). */
final class Compat {
    private Compat() {}

    static void startFg(Context c, Intent i) {
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    /**
     * مع targetSdk 36 لا يستدعي أندرويد 16 الدالة onBackPressed، فيخرج التطبيق كليًا.
     * نسجّل معالج رجوع حديثًا يستدعيها بنفسه ليبقى منطق الرجوع الحالي كما هو.
     */
    static void routeBack(final android.app.Activity a) {
        if (Build.VERSION.SDK_INT < 33) return; // تحت 33 تُستدعى onBackPressed تلقائيًا
        try {
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    new android.window.OnBackInvokedCallback() {
                        @Override
                        @SuppressWarnings("deprecation")
                        public void onBackInvoked() {
                            a.onBackPressed();
                        }
                    });
        } catch (Throwable ignored) { }
    }

    static int overlayType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    /** فئة هدف المشاركة المعرّفة في res/xml/shortcuts.xml */
    static final String SHARE_CATEGORY = "com.example.ytbg.category.PLAY_YT";

    /** ينشر اختصار مشاركة ليظهر التطبيق في الصف العلوي من قائمة المشاركة (أندرويد 10+). */
    static void publishShareShortcut(Context c) {
        if (Build.VERSION.SDK_INT < 29) return;
        try {
            ShortcutManager sm = c.getSystemService(ShortcutManager.class);
            if (sm == null) return;
            final String id = "ytbg_share";
            for (ShortcutInfo s : sm.getDynamicShortcuts()) {
                if (id.equals(s.getId())) return;
            }
            ShortcutInfo si = new ShortcutInfo.Builder(c, id)
                    .setShortLabel(c.getString(R.string.app_title))
                    .setLongLived(true)
                    .setIcon(Icon.createWithResource(c, R.mipmap.ic_launcher))
                    .setCategories(Collections.singleton(SHARE_CATEGORY))
                    .setIntent(new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN))
                    .build();
            sm.addDynamicShortcuts(Collections.singletonList(si));
        } catch (Exception ignored) {
        }
    }
}
