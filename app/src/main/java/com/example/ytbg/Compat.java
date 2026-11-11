package com.example.ytbg;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.WindowManager;

/** توافق مع أندرويد 7 (API 24): استدعاءات ظهرت في أندرويد 8 (API 26). */
final class Compat {
    private Compat() {}

    static void startFg(Context c, Intent i) {
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    static int overlayType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }
}
