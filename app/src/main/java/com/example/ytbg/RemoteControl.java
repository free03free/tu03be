package com.example.ytbg;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.view.KeyEvent;

/**
 * دعم ريموت البلوتوث (سماعات، ريموت وسائط، خاتم/ريموت تقليب صفحات، لوحة مفاتيح بلوتوث).
 * - جلسة وسائط (MediaSession): تصل إليها أزرار تشغيل/إيقاف/التالي/السابق/تقديم/ترجيع حتى والشاشة مطفأة.
 * - keyToCmd: لريموتات ترسل مفاتيح لوحة (أسهم، Enter، PageUp/PageDown) والتطبيق في المقدمة.
 * - البيانات الوصفية (العنوان) تُرسل أيضًا فتظهر على شاشة السيارة/السماعة/الساعة.
 */
final class RemoteControl {
    static final int PLAY_PAUSE = 1, PLAY = 2, PAUSE = 3, NEXT = 4, PREV = 5, FWD = 6, REW = 7, STOP = 8,
            SPEED_UP = 9, SPEED_DOWN = 10, VOL_UP = 11, VOL_DOWN = 12,
            LIKE = 13, DISLIKE = 14, SPEED_TOGGLE = 15;

    interface OnCmd { void run(int cmd); }
    interface OnSeek { void run(long posMs); }

    private OnSeek seekCb;
    void setSeekListener(OnSeek s) { seekCb = s; }
    MediaSession.Token token() { return ms.getSessionToken(); }

    private static final long ACTIONS = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
            | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
            | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_FAST_FORWARD
            | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_STOP
            | PlaybackState.ACTION_SEEK_TO;

    private final MediaSession ms;
    private boolean active = false;
    private String lastTitle = null;
    private long lastDur = -1;

    static boolean enabled(Context c) {
        return c.getApplicationContext().getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE)
                .getBoolean("remote_ctl", true);
    }

    RemoteControl(Context c, String tag, final OnCmd cb) {
        ms = new MediaSession(c.getApplicationContext(), tag);
        ms.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { cb.run(PLAY); }
            @Override public void onPause() { cb.run(PAUSE); }
            @Override public void onStop() { cb.run(STOP); }
            @Override public void onSkipToNext() { cb.run(NEXT); }
            @Override public void onSkipToPrevious() { cb.run(PREV); }
            @Override public void onFastForward() { cb.run(FWD); }
            @Override public void onRewind() { cb.run(REW); }
            @Override public void onSeekTo(long pos) { if (seekCb != null) seekCb.run(pos); }
        });
        setState(false, 0);
    }

    boolean isActive() { return active; }

    void setActive(boolean on) {
        if (active == on) return;
        active = on;
        try { ms.setActive(on); } catch (Throwable ignored) { }
    }

    void setState(boolean playing, long posMs) {
        try {
            ms.setPlaybackState(new PlaybackState.Builder()
                    .setActions(ACTIONS)
                    .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                            Math.max(0, posMs), playing ? 1f : 0f)
                    .build());
        } catch (Throwable ignored) { }
    }

    void setMeta(String title, long durMs) {
        String t = title == null ? "" : title;
        if (t.equals(lastTitle) && durMs == lastDur) return;
        lastTitle = t;
        lastDur = durMs;
        try {
            ms.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, t)
                    .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, t)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "YT Background")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, durMs > 0 ? durMs : -1)
                    .build());
        } catch (Throwable ignored) { }
    }

    void release() {
        active = false;
        try { ms.setActive(false); } catch (Throwable ignored) { }
        try { ms.release(); } catch (Throwable ignored) { }
    }

    /** مفاتيح وسائط حقيقية (تعمل دائمًا). 0 = ليس مفتاح وسائط. */
    static int mediaKeyToCmd(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK: return PLAY_PAUSE;
            case KeyEvent.KEYCODE_MEDIA_PLAY: return PLAY;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: return PAUSE;
            case KeyEvent.KEYCODE_MEDIA_STOP: return STOP;
            case KeyEvent.KEYCODE_MEDIA_NEXT: return NEXT;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: return PREV;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return FWD;
            case KeyEvent.KEYCODE_MEDIA_REWIND: return REW;
            default: return 0;
        }
    }

    /** مفاتيح لوحة/ريموت تقليب الصفحات (تُعتمد فقط أثناء ملء الشاشة أو البطاقات). 0 = غير معني. */
    static int padKeyToCmd(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_PAGE_DOWN: return NEXT;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_PAGE_UP: return PREV;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_SPACE: return PLAY_PAUSE;
            default: return 0;
        }
    }

    // ---- إعادة تعيين الأزرار (فكرة KeyTranslator في SmartTube) ----
    /** أنواع الأزواج: 0 = الافتراضي، 1 = التالي/السابق، 2 = تقديم/ترجيع، 3 = سرعة +/−، 4 = صوت +/−. */
    static final String[] PAIR_LABELS = {"افتراضي", "التالي/السابق", "تقديم/ترجيع", "السرعة +/−", "الصوت +/−", "إعجاب/عدم إعجاب", "تبديل السرعة"};

    /** مجموعات الأزرار: المفتاح في الإعدادات، والزر «الأمامي» ثم «الخلفي». */
    static final String[] GROUP_KEYS = {"remap_pg", "remap_lr", "remap_ud", "remap_ffrw", "remap_np"};
    static final String[] GROUP_TITLES = {
            "PageDown / PageUp (ريموت تقليب الصفحات)",
            "السهم يمين / يسار",
            "السهم أعلى / أسفل",
            "أزرار تقديم / ترجيع الوسائط",
            "أزرار التالي / السابق الوسائط"};
    /** الافتراضي لكل مجموعة (0 = لا شيء، أي يمرّ الزر للنظام). */
    private static final int[] GROUP_DEFAULT = {1, 1, 0, 2, 1};

    /** رقم المجموعة للزر، أو -1. وfwd[0] = هل هو الزر الأمامي. */
    private static int groupOf(int k, boolean[] fwd) {
        switch (k) {
            case KeyEvent.KEYCODE_PAGE_DOWN: fwd[0] = true; return 0;
            case KeyEvent.KEYCODE_PAGE_UP: fwd[0] = false; return 0;
            case KeyEvent.KEYCODE_DPAD_RIGHT: fwd[0] = true; return 1;
            case KeyEvent.KEYCODE_DPAD_LEFT: fwd[0] = false; return 1;
            case KeyEvent.KEYCODE_DPAD_UP: fwd[0] = true; return 2;
            case KeyEvent.KEYCODE_DPAD_DOWN: fwd[0] = false; return 2;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: fwd[0] = true; return 3;
            case KeyEvent.KEYCODE_MEDIA_REWIND: fwd[0] = false; return 3;
            case KeyEvent.KEYCODE_MEDIA_NEXT: fwd[0] = true; return 4;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: fwd[0] = false; return 4;
            default: return -1;
        }
    }

    static int pairCmd(int type, boolean fwd) {
        switch (type) {
            case 1: return fwd ? NEXT : PREV;
            case 2: return fwd ? FWD : REW;
            case 3: return fwd ? SPEED_UP : SPEED_DOWN;
            case 4: return fwd ? VOL_UP : VOL_DOWN;
            case 5: return fwd ? LIKE : DISLIKE;
            case 6: return SPEED_TOGGLE;
            default: return 0;
        }
    }

    static int groupType(Context c, int g) {
        int v = c.getApplicationContext().getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE)
                .getInt(GROUP_KEYS[g], 0);
        if (v < 0 || v > 6) v = 0;
        return v == 0 ? GROUP_DEFAULT[g] : v;
    }

    /** يحوّل الزر إلى أمر حسب الإعدادات. 0 = غير معني. أسهم أعلى/أسفل تُعتمد فقط حين تُفعَّل. */
    static int mappedCmd(Context c, int k) {
        boolean[] fwd = new boolean[1];
        int g = groupOf(k, fwd);
        if (g < 0) return 0;
        return pairCmd(groupType(c, g), fwd[0]);
    }
}
