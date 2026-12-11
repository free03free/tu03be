package com.example.ytbg;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.File;

/** يكمل صوت الفيديو المنزَّل بعد مغادرة الشاشة. */
public class OfflineAudioService extends Service {
    static OfflineAudioService active;
    String path;
    private MediaPlayer mp;
    private final AudioManager.OnAudioFocusChangeListener focus = change -> {
        if (change < 0 && playing()) { mp.pause(); show(); }
    };

    int position() { return mp == null ? 0 : mp.getCurrentPosition(); }

    boolean playing() { return mp != null && mp.isPlaying(); }

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    @SuppressWarnings("deprecation")
    public int onStartCommand(Intent i, int flags, int id) {
        String action = i == null ? "stop" : String.valueOf(i.getAction());
        if (action.equals("toggle") && mp != null) {
            if (mp.isPlaying()) mp.pause();
            else { requestFocus(); mp.start(); }
            show();
        } else if (action.equals("play")) {
            active = this;
            path = i.getStringExtra("path");
            show();
            try {
                if (mp != null) mp.release();
                mp = new MediaPlayer();
                mp.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
                mp.setDataSource(path);
                mp.prepare();
                mp.seekTo(i.getIntExtra("pos", 0));
                mp.setOnCompletionListener(p -> {
                    getSharedPreferences("offline", MODE_PRIVATE).edit()
                            .remove("pos:" + new File(path).getName()).apply();
                    path = null;
                    stopSelf();
                });
                requestFocus();
                mp.start();
                show();
            } catch (Exception e) {
                stopSelf();
            }
        } else {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private void requestFocus() {
        ((AudioManager) getSystemService(AUDIO_SERVICE))
                .requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
    }

    private PendingIntent action(String a, int code) {
        return PendingIntent.getService(this, code, new Intent(this, OfflineAudioService.class).setAction(a),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @SuppressWarnings("deprecation")
    private void show() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel("offline", "التنزيلات", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "offline");
        } else {
            b = new Notification.Builder(this);
        }
        b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(new File(path).getName().replaceAll(" \\d+\\.mp4$", ""))
                .setOngoing(true)
                .addAction(R.drawable.ic_n_play, playing() ? "إيقاف مؤقت" : "تشغيل", action("toggle", 1))
                .addAction(R.drawable.ic_n_close, "إغلاق", action("stop", 2))
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, OfflineActivity.class),
                        PendingIntent.FLAG_IMMUTABLE));
        startForeground(7302, b.build());
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onDestroy() {
        if (mp != null) {
            if (path != null) getSharedPreferences("offline", MODE_PRIVATE).edit()
                    .putInt("pos:" + new File(path).getName(), position()).apply();
            mp.release();
            mp = null;
        }
        ((AudioManager) getSystemService(AUDIO_SERVICE)).abandonAudioFocus(focus);
        active = null;
        super.onDestroy();
    }
}
