package com.example.ytbg;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * تنزيل التحديث في خدمة أمامية (إشعار بشريط تقدّم وزر إلغاء) كي يستمر التنزيل بعد إخفاء النافذة أو مغادرة التطبيق.
 * عند الاكتمال يظهر إشعار «اضغط للتثبيت»؛ أما إن كانت نافذة التقدّم ظاهرة فيبدأ التثبيت مباشرة.
 * التنزيل والتحقق (نطاقات GitHub، الحزمة، التوقيع، SHA-256) كلها في AppUpdater.
 */
public class UpdateService extends Service {
    static final String A_START = "com.example.ytbg.UPD_START";
    static final String A_CANCEL = "com.example.ytbg.UPD_CANCEL";
    /** يُرسَل من إشعار الاكتمال إلى MainActivity لبدء التثبيت. */
    static final String A_INSTALL = "com.example.ytbg.INSTALL_UPDATE";

    private static final String CH_PROGRESS = "ytbg_update";
    private static final String CH_DONE = "ytbg_update_done";
    private static final int ID_PROGRESS = 4242;
    private static final int ID_DONE = 4243;

    static volatile boolean active = false;
    static volatile long doneBytes = 0;
    static volatile long totalBytes = 0;

    interface Listener {
        void onProgress(long done, long total);

        void onDone(String error);
    }

    private static volatile Listener listener;
    private static final Handler UI = new Handler(Looper.getMainLooper());

    static void setListener(Listener l) { listener = l; }

    static void clearListener(Listener l) {
        if (listener == l) listener = null;
    }

    private final AtomicBoolean cancel = new AtomicBoolean(false);
    private NotificationManager nm;
    private String relName = "";
    private long lastNotif = 0;

    static void start(Context c, AppUpdater.Release r) {
        Intent i = new Intent(c, UpdateService.class).setAction(A_START)
                .putExtra("apk", r.apk).putExtra("sha", r.sha256).putExtra("name", r.name);
        Compat.startFg(c, i);
    }

    static void cancel(Context c) {
        c.startService(new Intent(c, UpdateService.class).setAction(A_CANCEL));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CH_PROGRESS, "تنزيل التحديث", NotificationManager.IMPORTANCE_LOW));
            nm.createNotificationChannel(new NotificationChannel(CH_DONE, "اكتمال التحديث", NotificationManager.IMPORTANCE_DEFAULT));
        }
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String a = i == null ? null : i.getAction();
        if (A_CANCEL.equals(a)) {
            cancel.set(true);
            if (!active) stopSelf();
            return START_NOT_STICKY;
        }
        if (!A_START.equals(a) || active) {
            if (!active) stopSelf();
            return START_NOT_STICKY;
        }
        final AppUpdater.Release r = new AppUpdater.Release();
        r.apk = i.getStringExtra("apk") == null ? "" : i.getStringExtra("apk");
        r.sha256 = i.getStringExtra("sha") == null ? "" : i.getStringExtra("sha");
        r.name = i.getStringExtra("name") == null ? "" : i.getStringExtra("name");
        relName = r.name;
        active = true;
        doneBytes = 0;
        totalBytes = 0;
        cancel.set(false);
        nm.cancel(ID_DONE);
        Notification n = progressNotif(0, 0);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(ID_PROGRESS, n);
        }
        AppUpdater.download(this, r, cancel, (done, total) -> {
            doneBytes = done;
            totalBytes = total;
            long now = System.currentTimeMillis();
            if (now - lastNotif > 700) {
                lastNotif = now;
                nm.notify(ID_PROGRESS, progressNotif(done, total));
            }
            Listener l = listener;
            if (l != null) l.onProgress(done, total);
        }, err -> finish(err));
        return START_NOT_STICKY;
    }

    private void finish(String err) {
        active = false;
        Listener l = listener;
        stopForeground(true);
        nm.cancel(ID_PROGRESS);
        if (err == null) {
            if (l != null) {
                // نافذة التقدّم ظاهرة: تتولى بدء التثبيت
                l.onDone(null);
            } else {
                nm.notify(ID_DONE, doneNotif(true, "اكتمل تنزيل التحديث " + relName, "اضغط لتثبيته"));
            }
        } else if (AppUpdater.CANCELLED.equals(err)) {
            if (l != null) l.onDone(err);
        } else {
            if (l != null) l.onDone(err);
            else nm.notify(ID_DONE, doneNotif(false, "فشل تنزيل التحديث", err));
        }
        stopSelf();
    }

    private Notification.Builder base(String channel) {
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, channel) : new Notification.Builder(this);
    }

    private PendingIntent openApp(boolean install) {
        Intent i = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (install) i.setAction(A_INSTALL);
        return PendingIntent.getActivity(this, install ? 1 : 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification progressNotif(long done, long total) {
        int pct = total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
        String txt = total > 0
                ? String.format(Locale.US, "%d%%  (%d / %d م.ب)", pct, done >> 20, total >> 20)
                : String.format(Locale.US, "%d م.ب", done >> 20);
        PendingIntent cancelPi = PendingIntent.getService(this, 2,
                new Intent(this, UpdateService.class).setAction(A_CANCEL),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return base(CH_PROGRESS)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("تنزيل التحديث " + relName)
                .setContentText(txt)
                .setProgress(100, pct, total <= 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp(false))
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_stat), "إلغاء", cancelPi).build())
                .build();
    }

    private Notification doneNotif(boolean ok, String title, String text) {
        return base(CH_DONE)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(ok ? openApp(true) : openApp(false))
                .build();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
