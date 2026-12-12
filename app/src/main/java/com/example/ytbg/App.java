package com.example.ytbg;

import android.app.Activity;
import android.app.Application;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.webkit.WebView;

/** إطار واضح حول العنصر المحدد عند التنقل بريموت الرسيفر. */
public class App extends Application implements Application.ActivityLifecycleCallbacks {

    private final java.util.Set<Activity> done =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private View marked;
    private Drawable previous;

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(this);
    }

    @Override
    public void onActivityResumed(Activity a) {
        if (Build.VERSION.SDK_INT < 23 || !done.add(a)) return;
        View root = a.getWindow().getDecorView();
        ViewTreeObserver watch = root.getViewTreeObserver();
        watch.addOnGlobalFocusChangeListener((old, now) -> mark(now));
        watch.addOnGlobalLayoutListener(() -> makeFocusable(root));
    }

    /** كل ما يُضغط باللمس يجب أن يصل إليه الريموت أيضًا. */
    private static void makeFocusable(View v) {
        if (v.hasOnClickListeners() && !v.isFocusable()) v.setFocusable(true);
        if (v instanceof ViewGroup && !(v instanceof WebView)) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) makeFocusable(g.getChildAt(i));
        }
    }

    private void mark(View now) {
        if (Build.VERSION.SDK_INT < 23) return;
        if (marked != null) marked.setForeground(previous);
        marked = null;
        previous = null;
        if (now == null || now.isInTouchMode() || now instanceof WebView) return;
        float dp = getResources().getDisplayMetrics().density;
        GradientDrawable frame = new GradientDrawable();
        frame.setColor(0x33FFC107);
        boolean big = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE).getBoolean("tv_big", false);
        frame.setStroke((int) ((big ? 8 : 4) * dp), 0xFFFF9800);
        frame.setCornerRadius(8 * dp);
        marked = now;
        previous = now.getForeground();
        now.setForeground(frame);
    }

    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityStarted(Activity a) { }
    @Override public void onActivityPaused(Activity a) { }
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
