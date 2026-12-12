package com.example.ytbg;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final Pattern URL = Pattern.compile("https://\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern T_PARAM = Pattern.compile("[?&](?:t|start)=([0-9hmsHMS]+)");

    private static final int[] SKIPS = {5, 10, 15, 30};
    private static final int[] MAX_POS = {50, 100, 300, 1000};
    private static final int[] MAX_HIST = {50, 100, 200, 500};
    private TextView[] posChips, histChips, thumbChips;
    private static final int[] SPEEDS = {75, 100, 125, 150, 200};
    private static final int[] SLEEPS = {0, 15, 30, 60, 90};
    private static final int MINI_MIN = 56, MINI_MAX = 400, MINI_DEF = 160;

    private float dens;
    private int cBg, cCard, cText, cSub, cChip, cAccent, cDanger;
    private ScrollView scroll;
    private TextView[] themeChips;

    private static int mix(int a, int b, float t) {
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.rgb(r, g, bl);
    }

    /** عجلة ألوان: الزاوية = اللون، البعد عن المركز = التشبّع. */
    private static class ColorWheel extends View {
        interface Listener {
            void onColor(float h, float s, boolean done);
        }

        private final Paint wheel = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float hue, sat, val = 1f;
        private float cx, cy, rad;
        Listener listener;

        ColorWheel(android.content.Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
        }

        void set(float h, float s, float v) {
            hue = h;
            sat = s;
            val = v;
            invalidate();
        }

        void setValue(float v) {
            val = v;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            cx = w / 2f;
            cy = h / 2f;
            rad = Math.min(w, h) / 2f - 6 * getResources().getDisplayMetrics().density;
            int[] cols = new int[7];
            for (int i = 0; i < 7; i++) cols[i] = Color.HSVToColor(new float[]{(i * 60) % 360, 1f, 1f});
            wheel.setShader(new SweepGradient(cx, cy, cols, null));
            shade.setShader(new RadialGradient(cx, cy, rad, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawCircle(cx, cy, rad, wheel);
            c.drawCircle(cx, cy, rad, shade);
            Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
            dim.setColor(Color.BLACK);
            dim.setAlpha((int) ((1f - val) * 255));
            c.drawCircle(cx, cy, rad, dim);
            double a = Math.toRadians(hue);
            float mx = cx + (float) (Math.cos(a) * sat * rad);
            float my = cy + (float) (Math.sin(a) * sat * rad);
            float d = getResources().getDisplayMetrics().density;
            ring.setStrokeWidth(3 * d);
            ring.setColor(Color.WHITE);
            c.drawCircle(mx, my, 11 * d, ring);
            ring.setStrokeWidth(1.5f * d);
            ring.setColor(0xFF000000);
            c.drawCircle(mx, my, 13.5f * d, ring);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE
                    || act == MotionEvent.ACTION_UP) {
                float dx = e.getX() - cx, dy = e.getY() - cy;
                float dist = (float) Math.hypot(dx, dy);
                float h = (float) Math.toDegrees(Math.atan2(dy, dx));
                if (h < 0) h += 360f;
                hue = h;
                sat = Math.min(1f, dist / rad);
                invalidate();
                if (listener != null) listener.onColor(hue, sat, act == MotionEvent.ACTION_UP);
            }
            return true;
        }
    }

    private TextView listInfo, prevBtn, nextBtn;
    private LinearLayout listRow;
    private TextView stateChip, titleView, timeNow, timeTotal, sleepInfo, playBtn, rewBtn, fwdBtn;
    private SeekBar seek;
    private LinearLayout timeBox;
    private EditText input, startInput, nameInput;
    private Switch stopSw;
    private TextView[] skipChips, speedChips, sleepChips, endChips, shareChips;
    private SeekBar miniSeek;
    private TextView miniLabel;
    private boolean miniDrag = false;
    private long miniSent = 0;
    private LinearLayout queueBox;
    private String lastQueue = null;
    private Switch miniSw;
    private boolean suppress = false;
    private boolean pendingMini = false;
    private boolean dragging = false;
    private int sleepPick = 0;
    private SharedPreferences prefs;
    private final Handler h = new Handler(Looper.getMainLooper());

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            boolean act = PlayerService.active;
            boolean playing = act && PlayerService.playingNow;
            if (act) {
                titleView.setText(PlayerService.title);
                stateChip.setText(playing ? "\u25CF  يعمل الآن" : "\u25CF  متوقف مؤقتًا");
                stateChip.setTextColor(playing ? cAccent : cSub);
            } else {
                titleView.setText("لا يوجد تشغيل حاليًا");
                stateChip.setText("\u25CF  جاهز");
                stateChip.setTextColor(cSub);
            }
            playBtn.setText(playing ? "\u275A\u275A" : "\u25B6");

            boolean inList = act && PlayerService.listMode;
            listRow.setVisibility(inList ? View.VISIBLE : View.GONE);
            if (inList && PlayerService.plCount > 0 && PlayerService.plIndex >= 0) {
                listInfo.setText("قائمة تشغيل: فيديو "
                        + PlayerService.ltr((PlayerService.plIndex + 1) + " / " + PlayerService.plCount));
                listInfo.setVisibility(View.VISIBLE);
            } else if (inList) {
                listInfo.setText("قائمة تشغيل: جارٍ التحميل…");
                listInfo.setVisibility(View.VISIBLE);
            } else {
                listInfo.setVisibility(View.GONE);
            }

            int dur = PlayerService.dur;
            int pos = PlayerService.pos;
            boolean showTime = prefs.getBoolean("showtime", false) && act && dur > 0;
            timeBox.setVisibility(showTime ? View.VISIBLE : View.GONE);
            if (showTime && !dragging) {
                seek.setMax(dur / 1000);
                seek.setProgress(pos / 1000);
                timeNow.setText(PlayerService.fmt(pos));
                timeTotal.setText(PlayerService.fmt(dur));
            }

            long left = PlayerService.sleepAt - SystemClock.elapsedRealtime();
            if (act && PlayerService.sleepAt > 0 && left > 0) {
                sleepInfo.setText("سيتوقف التشغيل بعد " + PlayerService.arMinutes((int) (left / 60000 + 1)));
                sleepInfo.setVisibility(View.VISIBLE);
            } else {
                sleepInfo.setVisibility(View.GONE);
                if (sleepPick != 0) {
                    sleepPick = 0;
                    styleChips(sleepChips, 0);
                }
            }
            boolean sa = act && PlayerService.stopAfter;
            if (stopSw.isChecked() != sa) {
                suppress = true;
                stopSw.setChecked(sa);
                suppress = false;
            }
            boolean wantMini = prefs.getBoolean("mini", false) && Settings.canDrawOverlays(MainActivity.this);
            if (miniSw.isChecked() != wantMini) {
                suppress = true;
                miniSw.setChecked(wantMini);
                suppress = false;
            }
            if (!miniDrag) {
                int mw = Math.max(MINI_MIN, Math.min(MINI_MAX, prefs.getInt("mini_w", MINI_DEF)));
                if (miniSeek.getProgress() != mw - MINI_MIN) miniSeek.setProgress(mw - MINI_MIN);
                miniLabel.setText("حجم النافذة: " + mw);
            }
            if (!prefs.getString("queue", "").equals(lastQueue)) renderQueue();
            h.postDelayed(this, 1000);
        }
    };

    // ---------- أدوات الواجهة ----------
    private int dp(int v) {
        return (int) (v * dens + 0.5f);
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private RippleDrawable ripple(int color, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x33808080), round(color, radiusDp), null);
    }

    private LinearLayout.LayoutParams lp(int w, int hgt, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, hgt);
        p.topMargin = dp(top);
        return p;
    }

    // ---------- الإعدادات: قائمة فئات تفتح كل منها في صفحة مستقلة ----------
    private LinearLayout settingsList;
    private LinearLayout pageRoot, pageView, pageHolder;
    private TextView pageTitleView;
    private boolean inPage = false;

    /** يضيف صفًّا للفئة في قائمة الإعدادات ويرجع محتوى صفحتها (يُعرض عند الضغط على الصف). */
    private LinearLayout section(LinearLayout parent, String icon, int tint, final String title, String summary) {
        final int MPx = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WCx = ViewGroup.LayoutParams.WRAP_CONTENT;
        pageRoot = parent;
        if (settingsList == null) {
            settingsList = card();
            settingsList.setPadding(dp(6), dp(6), dp(6), dp(6));
            parent.addView(settingsList, lp(MPx, WCx, 10));
        } else {
            View div = new View(this);
            div.setBackgroundColor(0x22808080);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(MPx, 1);
            dl.setMarginStart(dp(68));
            dl.setMarginEnd(dp(12));
            settingsList.addView(div, dl);
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(68));
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        row.setClickable(true);
        row.setBackground(ripple(cCard, 16));
        TextView badge = new TextView(this);
        badge.setText(icon);
        badge.setTextSize(20);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(round((tint & 0x00FFFFFF) | 0x33000000, 12));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(44), dp(44));
        bl.setMarginEnd(dp(14));
        row.addView(badge, bl);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(title, 16, cText, true));
        TextView sm = text(summary, 12, cSub, false);
        sm.setSingleLine(true);
        sm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(sm);
        row.addView(col, new LinearLayout.LayoutParams(0, WCx, 1f));
        row.addView(text("\u2039", 26, cSub, false), new LinearLayout.LayoutParams(WCx, WCx));
        settingsList.addView(row, new LinearLayout.LayoutParams(MPx, WCx));
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(4), 0, dp(4), dp(12));
        row.setOnClickListener(v -> openPage(title, body));
        return body;
    }

    private void ensurePage() {
        if (pageView != null) return;
        pageView = new LinearLayout(this);
        pageView.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("\u2192", 22, cText, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(cChip, 22));
        back.setClickable(true);
        back.setOnClickListener(v -> closePage());
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(44), dp(44));
        bp.setMarginEnd(dp(12));
        head.addView(back, bp);
        pageTitleView = text("", 20, cText, true);
        head.addView(pageTitleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pageView.addView(head, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        LinearLayout pc = card();
        pageHolder = new LinearLayout(this);
        pageHolder.setOrientation(LinearLayout.VERTICAL);
        pc.addView(pageHolder, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        pageView.addView(pc, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 14));
        pageView.setVisibility(View.GONE);
        pageRoot.addView(pageView, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0));
    }

    private void openPage(String title, LinearLayout body) {
        ensurePage();
        pageTitleView.setText(title);
        pageHolder.removeAllViews();
        pageHolder.addView(body);
        for (int i = 0; i < pageRoot.getChildCount(); i++) {
            View c = pageRoot.getChildAt(i);
            c.setVisibility(c == pageView ? View.VISIBLE : View.GONE);
        }
        inPage = true;
        if (scroll != null) scroll.scrollTo(0, 0);
    }

    private void closePage() {
        if (!inPage || pageView == null) return;
        pageHolder.removeAllViews();
        for (int i = 0; i < pageRoot.getChildCount(); i++) {
            View c = pageRoot.getChildAt(i);
            c.setVisibility(c == pageView ? View.GONE : View.VISIBLE);
        }
        inPage = false;
        if (scroll != null) scroll.scrollTo(0, 0);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (inPage) {
            closePage();
            return;
        }
        super.onBackPressed();
    }

    /** عنوان فرعي داخل صفحة إعدادات لتجميع الخيارات. */
    private void heading(LinearLayout parent, String t) {
        boolean first = parent.getChildCount() == 0;
        if (!first) {
            View div = new View(this);
            div.setBackgroundColor(0x22808080);
            parent.addView(div, lp(ViewGroup.LayoutParams.MATCH_PARENT, 1, 18));
        }
        parent.addView(text(t, 14, cAccent, true), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, first ? 4 : 12));
    }

    /** يجعل بطاقة قابلة للطي: أول headerCount عناصر تبقى كرأس ظاهر دائمًا، والباقي يُطوى. الحالة تُحفظ (الافتراضي: مطوية). */
    private void collapse(final LinearLayout card, final String key, int headerCount) {
        final LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClickable(true);
        final LinearLayout hc = new LinearLayout(this);
        hc.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int n = card.getChildCount();
        View[] kids = new View[n];
        for (int i = 0; i < n; i++) kids[i] = card.getChildAt(i);
        card.removeAllViews();
        for (int i = 0; i < n; i++) {
            ViewGroup.LayoutParams lpk = kids[i].getLayoutParams();
            if (i < headerCount) hc.addView(kids[i], lpk);
            else body.addView(kids[i], lpk);
        }
        head.addView(hc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView arrow = text("", 18, cSub, true);
        arrow.setPadding(dp(10), dp(6), dp(2), dp(6));
        head.addView(arrow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        final boolean[] open = {prefs.getBoolean(key, false)};
        final Runnable apply = () -> {
            body.setVisibility(open[0] ? View.VISIBLE : View.GONE);
            arrow.setText(open[0] ? "\u25B4" : "\u25BE");
        };
        apply.run();
        head.setOnClickListener(v -> {
            open[0] = !open[0];
            prefs.edit().putBoolean(key, open[0]).apply();
            apply.run();
        });
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(round(cCard, 22));
        if (Build.VERSION.SDK_INT >= 21) c.setElevation(dp(dark() ? 0 : 2));
        return c;
    }

    // 0 = حسب النظام، 1 = فاتح، 2 = ليلي
    private boolean dark() {
        int t = prefs == null ? 0 : prefs.getInt("theme", 0);
        if (t == 1) return false;
        if (t == 2) return true;
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /** كل نص أُنشئ بالتطبيق مع حجمه الأصلي وغامقه، ليُعاد تطبيق الخط فورًا عند تغييره دون إعادة فتح الشاشة. */
    private final java.util.WeakHashMap<TextView, float[]> fontSpec = new java.util.WeakHashMap<>();

    private <T extends TextView> T styled(T v, float sp, boolean bold) {
        fontSpec.put(v, new float[]{sp, bold ? 1f : 0f});
        v.setTextSize(sp * FontPrefs.uiScale(this));
        v.setTypeface(FontPrefs.face(this, bold));
        return v;
    }

    private void applyFontAll() {
        float sc = FontPrefs.uiScale(this);
        for (java.util.Map.Entry<TextView, float[]> e : new ArrayList<>(fontSpec.entrySet())) {
            TextView v = e.getKey();
            float[] f = e.getValue();
            if (v == null || f == null) continue;
            v.setTextSize(f[0] * sc);
            v.setTypeface(FontPrefs.face(this, f[1] > 0));
        }
    }

    private TextView text(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(color);
        return styled(v, sp, bold);
    }

    private TextView button(String t, int bg, int fg, int sp, View.OnClickListener l) {
        TextView v = text(t, sp, fg, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(ripple(bg, 16));
        v.setClickable(true);
        v.setOnClickListener(l);
        return v;
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(cSub);
        e.setTextColor(cText);
        styled(e, 15, false);
        e.setSingleLine(true);
        e.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        e.setBackground(round(cChip, 14));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        return e;
    }

    /** زر يبدّل بين خيارات عند كل ضغطة ويحفظ رقم الخيار في الإعدادات. */
    private String histText() {
        String h = prefs.getString("vs_hist", "");
        if (h.isEmpty()) return "سجل البحث الصوتي: فارغ";
        StringBuilder sb = new StringBuilder("آخر عمليات البحث الصوتي:");
        int n = 0;
        for (String line : h.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab < 1) continue;
            String t = line.substring(0, tab);
            sb.append("\n\u2022 ").append(line.substring(tab + 1)).append("  [").append(t.equals("1") ? "قنوات" : t.equals("2") ? "قوائم" : "فيديوهات").append("]");
            if (++n >= 8) break;
        }
        return sb.toString();
    }

    private void cycleButton(LinearLayout parent, final String label, final String key, final String[] opts) {
        final TextView[] b = new TextView[1];
        final Runnable show = () -> b[0].setText(label + ": " + opts[Math.max(0, Math.min(opts.length - 1, prefs.getInt(key, 0)))] + "  \u21BB");
        b[0] = button(label, cChip, cText, 14, v -> {
            prefs.edit().putInt(key, (prefs.getInt(key, 0) + 1) % opts.length).apply();
            show.run();
        });
        show.run();
        parent.addView(b[0], lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
    }

    private TextView[] chips(LinearLayout parent, String[] labels, IntConsumer pick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] arr = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(labels[i]);
            styled(t, 14, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(2), dp(11), dp(2), dp(11));
            t.setClickable(true);
            t.setOnClickListener(v -> pick.accept(idx));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            p.leftMargin = dp(3);
            p.rightMargin = dp(3);
            row.addView(t, p);
            arr[i] = t;
        }
        parent.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        return arr;
    }

    private void styleChips(TextView[] arr, int sel) {
        for (int i = 0; i < arr.length; i++) {
            boolean on = i == sel;
            arr[i].setBackground(round(on ? cAccent : cChip, 12));
            arr[i].setTextColor(on ? Color.WHITE : cText);
        }
    }

    /** يحدّث أزرار السعة: يحدد الجاهز المطابق، وإلا يُظهر القيمة المخصصة على زر «مخصص». */
    private void refreshCapChips(TextView[] arr, int[] presets, int v) {
        int i = indexOf(presets, v, -1);
        if (i < 0) {
            arr[presets.length].setText("مخصص (" + v + ")");
            styleChips(arr, presets.length);
        } else {
            arr[presets.length].setText("مخصص");
            styleChips(arr, i);
        }
    }

    /** نافذة لإدخال عدد مخصص (10 إلى 5000). */
    private void pickCap(final String key, String title, final int[] presets, final TextView[] arr, int def) {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(prefs.getInt(key, def)));
        et.setSelectAllOnFocus(true);
        new android.app.AlertDialog.Builder(this).setTitle(title)
                .setMessage("أدخل رقمًا بين 10 و 5000")
                .setView(et)
                .setPositiveButton("حفظ", (d, w) -> {
                    int v;
                    try {
                        v = Integer.parseInt(et.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        toast("رقم غير صالح");
                        return;
                    }
                    if (v < 10 || v > 5000) {
                        toast("الرقم يجب أن يكون بين 10 و 5000");
                        return;
                    }
                    prefs.edit().putInt(key, v).apply();
                    refreshCapChips(arr, presets, v);
                })
                .setNegativeButton("إلغاء", null).show();
    }

    /** معلومات الجهاز لتشخيص البطء: إصدار أندرويد، الذاكرة، المعالج، وإصدار WebView. */
    private String deviceInfo() {
        String wv = "?";
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                android.content.pm.PackageInfo pi = android.webkit.WebView.getCurrentWebViewPackage();
                if (pi != null) wv = pi.versionName;
            }
        } catch (Exception ignored) {
        }
        String ram = "?";
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            ram = String.format(java.util.Locale.US, "%.1f GB", mi.totalMem / 1073741824.0);
        } catch (Exception ignored) {
        }
        return "الجهاز: Android " + android.os.Build.VERSION.RELEASE + " \u2022 " + android.os.Build.MODEL
                + " \u2022 RAM " + ram + " \u2022 CPU x" + Runtime.getRuntime().availableProcessors()
                + " \u2022 WebView " + wv;
    }

    private static int nearest(int[] a, int v) {
        int best = 0;
        for (int i = 1; i < a.length; i++) {
            if (Math.abs(a[i] - v) < Math.abs(a[best] - v)) best = i;
        }
        return best;
    }

    private void applyMiniSize() {
        if (PlayerService.active) {
            send(new Intent(this, PlayerService.class)
                    .setAction(PlayerService.A_MINI)
                    .putExtra(PlayerService.EXTRA_VALUE, 2));
        }
    }

    private void resetMini() {
        prefs.edit().putInt("mini_w", MINI_DEF).remove("mini_x").remove("mini_y").apply();
        miniSeek.setProgress(MINI_DEF - MINI_MIN);
        miniLabel.setText("حجم النافذة: " + MINI_DEF);
        if (PlayerService.active) {
            send(new Intent(this, PlayerService.class)
                    .setAction(PlayerService.A_MINI)
                    .putExtra(PlayerService.EXTRA_VALUE, 3));
        }
        toast("تمت استعادة الإعدادات الافتراضية");
    }

    private static String clean(String n) {
        if (n == null) return "";
        n = n.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim();
        return n.length() > 60 ? n.substring(0, 60) : n;
    }

    private static String entry(String url, String name) {
        String n = clean(name);
        return n.isEmpty() ? url : url + "\t" + n;
    }

    private static String entryUrl(String e) {
        int t = e.indexOf('\t');
        return t < 0 ? e : e.substring(0, t);
    }

    private static String entryName(String e) {
        int t = e.indexOf('\t');
        return t < 0 ? "" : e.substring(t + 1);
    }

    // إن كان نص المشاركة يبدأ بعنوان قبل الرابط نستخدمه اسمًا (بدون أي اتصال بالشبكة)
    private static String shareName(String raw, String url) {
        if (raw == null) return "";
        int k = raw.indexOf(url);
        return k <= 0 ? "" : clean(raw.substring(0, k));
    }

    private void renameEntry(final int idx) {
        List<String> l = readQueue();
        if (idx >= l.size()) return;
        final EditText e = field("اسم العنصر");
        e.setText(entryName(l.get(idx)));
        new android.app.AlertDialog.Builder(this)
                .setTitle("اسم العنصر")
                .setView(e)
                .setPositiveButton("حفظ", (dlg, which) -> {
                    List<String> l2 = readQueue();
                    if (idx < l2.size()) {
                        l2.set(idx, entry(entryUrl(l2.get(idx)), e.getText().toString()));
                        writeQueue(l2);
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** مفتاح ملوّن: أخضر عند التفعيل، أحمر عند التعطيل (في الوضعين الفاتح والليلي). */
    private void colorSwitch(Switch sw) {
        final int green = 0xFF2EAA5B, red = 0xFFD94452;
        GradientDrawable on = new GradientDrawable();
        on.setColor(green);
        on.setCornerRadius(dp(13));
        on.setSize(dp(48), dp(26));
        GradientDrawable off = new GradientDrawable();
        off.setColor(red);
        off.setCornerRadius(dp(13));
        off.setSize(dp(48), dp(26));
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked}, on);
        track.addState(new int[]{}, off);

        GradientDrawable knob = new GradientDrawable();
        knob.setShape(GradientDrawable.OVAL);
        knob.setColor(Color.WHITE);
        knob.setSize(dp(20), dp(20));
        InsetDrawable thumb = new InsetDrawable(knob, dp(3));

        sw.setTrackDrawable(track);
        sw.setThumbDrawable(thumb);
    }

    private Switch addSwitch(LinearLayout parent, String label, boolean checked,
                             CompoundButton.OnCheckedChangeListener l) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(text(label, 14, cText, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        colorSwitch(sw);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(l);
        r.addView(sw, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(r, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        return sw;
    }

    // ---------- الخط المخصص ----------
    private static final int REQ_FONT = 4401;
    private TextView fontPreview;
    private TextView[] fontChips;

    private void refreshFontPreview() {
        if (fontPreview == null) return;
        applyFontAll();
        if (fontChips != null) styleChips(fontChips, FontPrefs.mode(this));
    }

    private void pickFontFile() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"font/ttf", "font/otf", "font/sfnt",
                    "application/x-font-ttf", "application/x-font-otf", "application/octet-stream"});
            startActivityForResult(i, REQ_FONT);
        } catch (Exception e) {
            Toast.makeText(this, "لا يوجد تطبيق لاختيار الملفات", Toast.LENGTH_LONG).show();
        }
    }

    private static final int REQ_EXPORT = 4402, REQ_IMPORT = 4403;
    private boolean exportWithData = false;

    @SuppressWarnings("deprecation")
    private void startBackup(int mode) {   // 0 تصدير الإعدادات فقط، 1 تصدير مع القوائم، 2 استيراد
        try {
            exportWithData = mode == 1;
            Intent i = mode != 2
                    ? new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "ytbg-settings.json")
                    : new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(i, mode != 2 ? REQ_EXPORT : REQ_IMPORT);
        } catch (Exception e) {
            Toast.makeText(this, "لا يوجد تطبيق لاختيار الملفات", Toast.LENGTH_LONG).show();
        }
    }

    private void showRcInfo() {
        RemoteServer r = RemoteServer.current();
        if (r == null) {
            Toast.makeText(this, "الريموت غير مشغّل. فعّل المفتاح ثم افتح شاشة المتصفح", Toast.LENGTH_LONG).show();
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("ريموت الهاتف")
                .setMessage("افتح في متصفح هاتفك (نفس شبكة Wi-Fi):\n\n" + r.url() + "\n\nرمز الاقتران:\n" + r.code())
                .setPositiveButton("إغلاق", null).show();
    }

    // ---------- تحديث التطبيق من GitHub ----------
    private void buildUpdateUi(LinearLayout parent) {
        final int MP = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WC = ViewGroup.LayoutParams.WRAP_CONTENT;
        parent.addView(text("الإصدار المثبَّت: " + AppUpdater.installedName(this) + " (" + AppUpdater.installedCode(this) + ")", 14, cText, true), lp(WC, WC, 8));
        parent.addView(text("يبحث التطبيق في آخر إصدار منشور على GitHub، وينزّل ملف APK ويتأكد أنه لهذا التطبيق وموقَّع بنفس مفتاحه قبل التثبيت. لا اتصال إلا عند ضغطك على الزر، وتُقبل روابط github.com فقط (HTTPS).", 12, cSub, false), lp(WC, WC, 8));
        final EditText url = field("https://github.com/المالك/المستودع");
        String saved = prefs.getString("upd_url", "");
        url.setText(saved.isEmpty() ? AppUpdater.DEFAULT_URL : saved);
        url.setTextDirection(View.TEXT_DIRECTION_LTR);
        parent.addView(url, lp(MP, WC, 8));
        parent.addView(text("الرابط: https://github.com/المالك/المستودع (أو رابط ملف update.json). إن بقيت النقاط ... في الرابط فاستبدلها باسم المستودع.", 12, cSub, false), lp(WC, WC, 6));
        parent.addView(button("حفظ الرابط", cChip, cText, 14, v -> {
            String s = url.getText().toString().trim();
            if (AppUpdater.metaUrl(s) == null) {
                toast("رابط غير صالح: استبدل ... باسم المستودع، ويجب أن يكون من github.com");
                return;
            }
            prefs.edit().putString("upd_url", s).apply();
            toast("تم حفظ الرابط");
        }), lp(MP, WC, 8));
        parent.addView(button("التحقق من تحديث على GitHub", cAccent, 0xFFFFFFFF, 14, v -> checkForUpdate(url.getText().toString())), lp(MP, WC, 8));
        parent.addView(button("تثبيت آخر ملف منزَّل", cChip, cText, 14, v -> AppUpdater.install(this)), lp(MP, WC, 8));
        parent.addView(button("حذف الملفات المنزَّلة", cChip, cText, 14, v -> confirmDeleteDownloads()), lp(MP, WC, 8));
        parent.addView(text("إن لم يظهر مثبّت أندرويد فاسمح لهذا التطبيق بـ«تثبيت تطبيقات غير معروفة» من الإعدادات التي ستُفتح، ثم اضغط «تثبيت آخر ملف منزَّل».", 12, cSub, false), lp(WC, WC, 8));
    }

    private void confirmDeleteDownloads() {
        if (UpdateService.active) {
            toast("التنزيل جارٍ في الخلفية، انتظر حتى ينتهي أو ألغِه أولًا");
            return;
        }
        final long size = AppUpdater.downloadedBytes(this);
        if (size <= 0) {
            toast("لا توجد ملفات تحديث منزَّلة");
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("حذف الملفات المنزَّلة")
                .setMessage("سيُحذف ملف التحديث المنزَّل (" + android.text.format.Formatter.formatShortFileSize(this, size) + "). يمكنك تنزيله مجددًا لاحقًا.")
                .setPositiveButton("حذف", (d, w) -> toast(AppUpdater.deleteDownloaded(this)
                        ? "تم حذف الملفات المنزَّلة" : "تعذّر حذف بعض الملفات"))
                .setNegativeButton("إلغاء", null).show();
    }

    private void checkForUpdate(String input) {
        if (UpdateService.active) {
            toast("التنزيل جارٍ في الخلفية");
            showUpdateProgress();
            return;
        }
        final String s = input.trim();
        if (AppUpdater.metaUrl(s) == null) {
            toast("رابط غير صالح: استبدل ... باسم المستودع، ويجب أن يكون من github.com");
            return;
        }
        prefs.edit().putString("upd_url", s).apply();
        toast("جارٍ التحقق من التحديث…");
        AppUpdater.check(this, s, (rel, err) -> {
            if (isFinishing()) return;
            if (err != null) {
                new android.app.AlertDialog.Builder(this).setTitle("تعذّر التحقق").setMessage(err)
                        .setPositiveButton("حسنًا", null).show();
            } else if (rel == null || !rel.newer) {
                if (rel != null && !rel.name.isEmpty() && !rel.name.equals(AppUpdater.installedName(this))) {
                    // الأسماء مختلفة لكن الفحص لم يعدّه أحدث: نترك القرار للمستخدم
                    new android.app.AlertDialog.Builder(this).setTitle("لا يبدو أن هناك تحديثًا")
                            .setMessage("آخر إصدار منشور: " + rel.name + "\nالمثبَّت: " + AppUpdater.installedName(this)
                                    + "\n\nيمكنك تنزيله وتثبيته يدويًا إن أردت.")
                            .setPositiveButton("تنزيل على أي حال", (d, w) -> startUpdateDownload(rel))
                            .setNegativeButton("إغلاق", null).show();
                } else {
                    toast("أنت على أحدث إصدار" + (rel == null || rel.name.isEmpty() ? "" : " (" + rel.name + ")"));
                }
            } else {
                showUpdateFound(rel);
            }
        });
    }

    private void showUpdateFound(final AppUpdater.Release rel) {
        String msg = "الإصدار الجديد: " + rel.name + "\nالمثبَّت: " + AppUpdater.installedName(this)
                + (rel.changes.isEmpty() ? "" : "\n\n" + rel.changes);
        new android.app.AlertDialog.Builder(this).setTitle("يوجد تحديث").setMessage(msg)
                .setPositiveButton("تنزيل وتثبيت", (d, w) -> startUpdateDownload(rel))
                .setNegativeButton("لاحقًا", null).show();
    }

    private android.app.AlertDialog updDlg;
    private UpdateService.Listener updL;

    private static String updText(long done, long total) {
        return total > 0
                ? "جارٍ التنزيل… " + (done * 100 / total) + "%  (" + (done >> 20) + " / " + (total >> 20) + " م.ب)"
                : "جارٍ التنزيل… " + (done >> 20) + " م.ب";
    }

    private void detachUpdateUi() {
        if (updL != null) UpdateService.clearListener(updL);
        updL = null;
        if (updDlg != null) {
            try { updDlg.dismiss(); } catch (Exception ignored) { }
            updDlg = null;
        }
    }

    /** التنزيل يجري في UpdateService (خدمة أمامية) فيستمر عند إخفاء النافذة أو مغادرة التطبيق. */
    private void startUpdateDownload(AppUpdater.Release rel) {
        if (!UpdateService.active) UpdateService.start(this, rel);
        showUpdateProgress();
    }

    private void showUpdateProgress() {
        if (updDlg != null && updDlg.isShowing()) return;
        updDlg = new android.app.AlertDialog.Builder(this)
                .setTitle("تنزيل التحديث")
                .setMessage(updText(UpdateService.doneBytes, UpdateService.totalBytes))
                .setCancelable(false)
                .setNegativeButton("إلغاء", (d, w) -> {
                    detachUpdateUi();
                    UpdateService.cancel(this);
                })
                .setNeutralButton("إخفاء", (d, w) -> {
                    detachUpdateUi();
                    toast("يستمر التنزيل في الخلفية، وسيصلك إشعار عند اكتماله");
                })
                .create();
        updL = new UpdateService.Listener() {
            @Override
            public void onProgress(long done, long total) {
                android.app.AlertDialog d = updDlg;
                if (d != null) d.setMessage(updText(done, total));
            }

            @Override
            public void onDone(String err) {
                detachUpdateUi();
                if (isFinishing()) return;
                if (err == null) {
                    AppUpdater.install(MainActivity.this);
                } else if (!AppUpdater.CANCELLED.equals(err)) {
                    new android.app.AlertDialog.Builder(MainActivity.this).setTitle("فشل التحديث").setMessage(err)
                            .setPositiveButton("حسنًا", null).show();
                }
            }
        };
        UpdateService.setListener(updL);
        updDlg.show();
    }

    @Override
    protected void onDestroy() {
        detachUpdateUi();
        super.onDestroy();
    }

    private void confirmImport() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("استيراد الإعدادات")
                .setMessage("سيستبدل الملف إعداداتك الحالية. استورد ملفات صدّرتها أنت من هذا التطبيق فقط. المتابعة؟")
                .setPositiveButton("متابعة", (d, w) -> startBackup(2))
                .setNegativeButton("إلغاء", null).show();
    }

    /** قفل بنمط خاص بالتطبيق (مستقل عن نمط الهاتف): تعيين / تغيير / حذف. */
    private void buildPatternLockUi(LinearLayout parent) {
        final int MP = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WC = ViewGroup.LayoutParams.WRAP_CONTENT;
        final boolean has = PatternLock.has(this);
        final boolean off = prefs.getInt("app_lock", 0) == 0;
        String st;
        if (has) {
            st = off ? "نمط التطبيق محفوظ لكنه غير مفعّل لأن القفل «معطّل». اختر «عند كل فتح» أو غيره من الزر أعلاه."
                    : "نوع القفل: نمط خاص بالتطبيق (غير نمط الهاتف).";
        } else if (Guard.deviceSecure(this)) {
            st = "نوع القفل: قفل الجهاز (بصمة أو رقم أو نمط الهاتف). يمكنك بدلًا منه تعيين نمط خاص بالتطبيق وحده.";
        } else {
            st = "جهازك بلا قفل شاشة، فلا يعمل قفل التطبيق إلا بتعيين نمط خاص به.";
        }
        parent.addView(text(st, 12, cSub, false), lp(WC, WC, 8));
        if (!has) {
            parent.addView(button("تعيين نمط خاص بالتطبيق", cChip, cText, 14, v ->
                    PatternLock.setup(this, this::afterPatternSet)), lp(MP, WC, 8));
            return;
        }
        parent.addView(button("تغيير النمط", cChip, cText, 14, v ->
                askPattern("تغيير النمط", "ارسم النمط الحالي أولًا", () -> PatternLock.setup(this, this::afterPatternSet))),
                lp(MP, WC, 8));
        parent.addView(button("حذف نمط التطبيق", cChip, cDanger, 14, v ->
                askPattern("حذف النمط", "ارسم النمط الحالي لتأكيد الحذف", () -> {
                    PatternLock.clear(this);
                    Toast.makeText(this, "حُذف نمط التطبيق. يعود القفل لقفل الجهاز إن وُجد.", Toast.LENGTH_LONG).show();
                    recreate();
                })), lp(MP, WC, 8));
    }

    /** يطلب النمط الحالي ثم ينفّذ ok. */
    private void askPattern(String title, String msg, final Runnable ok) {
        final android.app.Dialog[] d = new android.app.Dialog[1];
        d[0] = PatternLock.ask(this, title, msg, true, () -> {
            d[0].dismiss();
            ok.run();
        }, () -> d[0].dismiss(), null);
    }

    private void afterPatternSet() {
        Guard.markUnlocked();   // لا نطلب النمط فور تعيينه
        if (prefs.getInt("app_lock", 0) == 0) {
            prefs.edit().putInt("app_lock", 1).apply();
            Toast.makeText(this, "تم تعيين النمط وتفعيل القفل عند كل فتح", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "تم تعيين النمط", Toast.LENGTH_SHORT).show();
        }
        recreate();
    }

    /** يمسح الكوكيز والتخزين والذاكرة المؤقتة (يُخرجك من حسابك في يوتيوب). */
    private void confirmClearBrowsing() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("مسح بيانات التصفح")
                .setMessage("سيُمسح تسجيل الدخول والكوكيز والذاكرة المؤقتة لصفحة يوتيوب. قوائمك وإعداداتك لا تتأثر.")
                .setPositiveButton("مسح", (d, w) -> {
                    try {
                        android.webkit.CookieManager.getInstance().removeAllCookies(null);
                        android.webkit.CookieManager.getInstance().flush();
                        android.webkit.WebStorage.getInstance().deleteAllData();
                        android.webkit.WebView tmp = new android.webkit.WebView(this);
                        tmp.clearCache(true);
                        tmp.clearHistory();
                        tmp.clearFormData();
                        tmp.destroy();
                        Toast.makeText(this, "تم مسح بيانات التصفح", Toast.LENGTH_LONG).show();
                    } catch (Throwable e) {
                        Toast.makeText(this, "تعذّر المسح", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("إلغاء", null).show();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int req, int res, Intent data) {
        if (Guard.handleResult(this, req, res)) return;
        super.onActivityResult(req, res, data);
        if (res == RESULT_OK && data != null && data.getData() != null && (req == REQ_EXPORT || req == REQ_IMPORT)) {
            String err = req == REQ_EXPORT ? Backup.export(this, data.getData(), exportWithData) : Backup.importFrom(this, data.getData());
            Toast.makeText(this, err != null ? err : (req == REQ_EXPORT ? "تم تصدير الإعدادات" : "تم استيراد الإعدادات"), Toast.LENGTH_LONG).show();
            if (err == null && req == REQ_IMPORT) recreate();
            return;
        }
        if (req == REQ_FONT && res == RESULT_OK && data != null && data.getData() != null) {
            String err = FontPrefs.importFont(this, data.getData());
            Toast.makeText(this, err == null ? "تم تفعيل الخط المخصص" : err, Toast.LENGTH_LONG).show();
            refreshFontPreview();
        }
    }

    /** شريط انزلاق من min إلى sliderMax، مع إدخال رقم يدويًا (من 1 بلا حد) بالضغط على القيمة، وزر «افتراضي». */
    private void addSlider(LinearLayout parent, final String label, final String key, final int min, final int sliderMax,
                           final int def, final Runnable after) {
        final TextView tv = text("", 13, cSub, false);
        final SeekBar sb = new SeekBar(this);
        sb.setMax(sliderMax - min);
        final Runnable show = () -> {
            int cur = Math.max(1, prefs.getInt(key, def));
            tv.setText(label + ": " + cur + "%  \u270E");
            sb.setProgress(Math.max(0, Math.min(sliderMax, cur) - min));
        };
        show.run();
        tv.setOnClickListener(v -> {
            final EditText et = new EditText(this);
            et.setInputType(InputType.TYPE_CLASS_NUMBER);
            et.setText(String.valueOf(Math.max(1, prefs.getInt(key, def))));
            et.setSelectAllOnFocus(true);
            new android.app.AlertDialog.Builder(this)
                    .setTitle(label)
                    .setMessage("اكتب أي قيمة من 1% فما فوق (بلا حد)")
                    .setView(et)
                    .setPositiveButton("حفظ", (d, w) -> {
                        int v2 = def;
                        try {
                            v2 = Integer.parseInt(et.getText().toString().trim());
                        } catch (Exception ignored) {
                        }
                        v2 = Math.max(1, Math.min(100000, v2));
                        prefs.edit().putInt(key, v2).apply();
                        show.run();
                        if (after != null) after.run();
                    })
                    .setNegativeButton("إلغاء", null)
                    .show();
        });
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(0, dp(6), 0, dp(6));
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView reset = button("\u21BA افتراضي " + def + "%", cChip, cText, 12, v -> {
            prefs.edit().putInt(key, def).apply();
            show.run();
            if (after != null) after.run();
        });
        reset.setPadding(dp(12), dp(8), dp(12), dp(8));
        row.addView(reset, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 14));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar b, int p, boolean fromUser) {
                if (!fromUser) return;
                int v = p + min;
                prefs.edit().putInt(key, v).apply();
                tv.setText(label + ": " + v + "%  \u270E");
                if (after != null) after.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar b) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar b) {
            }
        });
        parent.addView(sb, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 4));
    }

    private void buildFontSection(LinearLayout sec) {
        fontPreview = text("معاينة: بسم الله الرحمن الرحيم — Abc 123", 18, cText, false);
        fontPreview.setPadding(dp(14), dp(12), dp(14), dp(12));
        fontPreview.setBackground(round(cChip, 14));
        sec.addView(fontPreview, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        sec.addView(text("نوع الخط", 13, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        fontChips = chips(sec, new String[]{"النظام", "Sans", "Serif", "Mono", "ملفي"}, i -> {
            if (i == 4 && !FontPrefs.customFile(this).exists()) {
                pickFontFile();
                return;
            }
            prefs.edit().putInt("font_mode", i).apply();
            refreshFontPreview();
        });
        sec.addView(button("\uD83D\uDCC2  اختيار ملف خط من الجهاز (.ttf / .otf)", cChip, cText, 14, v -> pickFontFile()),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        sec.addView(button("حذف الخط المخصص", cChip, cDanger, 14, v -> {
            FontPrefs.removeCustom(this);
            refreshFontPreview();
            Toast.makeText(this, "تم حذف الخط المخصص", Toast.LENGTH_SHORT).show();
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        addSwitch(sec, "خط غامق", FontPrefs.bold(this), (cb, on) -> {
            prefs.edit().putBoolean("font_bold", on).apply();
            refreshFontPreview();
        });
        addSlider(sec, "حجم نص التطبيق (البطاقات والمكتبة والإعدادات)", "font_ui_pct", 1, 400, 100, this::refreshFontPreview);
        addSlider(sec, "حجم عناوين الفيديوهات (المقترحة وصفحة المشاهدة)", "title_pct", 1, 400, 100, null);
        addSlider(sec, "حجم نص تفاصيل الفيديوهات المقترحة (القناة والمشاهدات)", "meta_pct", 1, 400, 100, null);
        addSlider(sec, "تصغير/تكبير كل نص صفحة يوتيوب (يشمل العناوين والتفاصيل معًا)", "page_zoom", 20, 300, 100, null);
        heading(sec, "الترجمة (CC) داخل يوتيوب");
        addSwitch(sec, "منع ظهور الترجمة تلقائيًا في المتصفح والنافذة المصغّرة (في المتصفح تظهر إن فعّلتها أنت من زر الترجمة؛ في النافذة المصغّرة تُمنع دائمًا ويسري على الفيديو التالي)", prefs.getBoolean("cap_noauto", true),
                (cb, on) -> prefs.edit().putBoolean("cap_noauto", on).apply());
        addSlider(sec, "حجم نص الترجمة", "cap_pct", 20, 300, 100, null);
        cycleButton(sec, "لون نص الترجمة", "cap_color", FontPrefs.CAP_COLOR_NAMES);
        cycleButton(sec, "خلفية الترجمة", "cap_bg", FontPrefs.CAP_BG_NAMES);
        sec.addView(text("يُطبَّق على شاشات التطبيق عند فتحها من جديد، وعلى عناوين يوتيوب عند العودة للمتصفح. "
                + "الخط المخصص داخل صفحة يوتيوب قد لا يظهر إن منعه الموقع، أما في شاشات التطبيق فيعمل دائمًا. "
                + "الإشعار يبقى بخط النظام.", 12, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12));
        refreshFontPreview();
    }

    private List<String> readQueue() {
        List<String> l = new ArrayList<>();
        String q = prefs.getString("queue", "");
        if (!q.isEmpty()) {
            for (String s : q.split("\n")) {
                if (!s.isEmpty()) l.add(s);
            }
        }
        return l;
    }

    private void writeQueue(List<String> l) {
        prefs.edit().putString("queue", android.text.TextUtils.join("\n", l)).apply();
        renderQueue();
    }

    private TextView queueTitle;

    private void renderQueue() {
        lastQueue = prefs.getString("queue", "");
        queueBox.removeAllViews();
        List<String> q = readQueue();
        if (queueTitle != null) queueTitle.setText(q.isEmpty() ? "قائمة الانتظار" : "قائمة الانتظار (" + q.size() + ")");
        if (q.isEmpty()) {
            queueBox.addView(text("القائمة فارغة. أضف روابط بزر «إضافة للقائمة».", 13, cSub, false));
            return;
        }
        for (int i = 0; i < q.size(); i++) {
            final int idx = i;
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            String e = q.get(i);
            String id = PlayerService.parseVideoId(entryUrl(e));
            String nm = entryName(e);
            TextView lab = text((i + 1) + ".  "
                    + (nm.isEmpty() ? (id == null ? (PlayerService.parseListId(entryUrl(e)) != null ? "قائمة تشغيل / قناة" : "?") : "youtu.be/" + id) : nm), 14, cText, false);
            lab.setPadding(0, dp(8), 0, dp(8));
            lab.setClickable(true);
            lab.setOnClickListener(v -> renameEntry(idx));
            r.addView(lab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            r.addView(button("\u2715", cChip, cDanger, 14, v -> {
                List<String> l = readQueue();
                if (idx < l.size()) {
                    l.remove(idx);
                    writeQueue(l);
                }
            }), new LinearLayout.LayoutParams(dp(40), dp(40)));
            queueBox.addView(r, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 6));
        }
    }

    private void onQueueAdd() {
        String u = extract(input.getText().toString());
        if (u == null || !PlayerService.isPlayable(u)) {
            toast(rejectMsg(u));
            return;
        }
        List<String> l = readQueue();
        if (l.size() >= 50) {
            toast("القائمة ممتلئة (50)");
            return;
        }
        l.add(entry(u, nameInput.getText().toString()));
        writeQueue(l);
        input.setText("");
        nameInput.setText("");
        toast("أُضيف إلى القائمة (" + l.size() + ")");
    }

    private void onNextNow() {
        if (PlayerService.active) {
            send(PlayerService.A_NEXT);
            return;
        }
        List<String> q = readQueue();
        while (!q.isEmpty()) {
            String u = entryUrl(q.remove(0));
            if (PlayerService.isPlayable(u)) {
                writeQueue(q);
                play(u, urlStart(u));
                return;
            }
        }
        writeQueue(q);
        toast("القائمة فارغة");
    }

    private void setMini(boolean on) {
        prefs.edit().putBoolean("mini", on).apply();
        if (PlayerService.active) {
            send(new Intent(this, PlayerService.class)
                    .setAction(PlayerService.A_MINI)
                    .putExtra(PlayerService.EXTRA_VALUE, on ? 1 : 0));
        }
    }

    private static int indexOf(int[] a, int v, int def) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return def;
    }

    private void updateSkipLabels() {
        int sk = prefs.getInt("skip", 10);
        rewBtn.setText("\u21BA  " + sk);
        fwdBtn.setText(sk + "  \u21BB");
    }

    // ---------- بناء الشاشة ----------
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Compat.routeBack(this);
        Guard.applySecure(this);
        prefs = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE);
        dens = getResources().getDisplayMetrics().density;
        boolean dk = dark();
        int custom = prefs.getInt("bgcolor", 0);
        if (custom != 0) {
            // خلفية مخصصة: ألوان النص والبطاقات تتبع سطوع اللون المختار
            double lum = (0.299 * Color.red(custom) + 0.587 * Color.green(custom)
                    + 0.114 * Color.blue(custom)) / 255.0;
            dk = lum < 0.5;
            cBg = custom;
            cCard = dk ? mix(custom, Color.WHITE, 0.08f) : mix(custom, Color.WHITE, 0.7f);
            cChip = dk ? mix(custom, Color.WHITE, 0.16f) : mix(custom, Color.BLACK, 0.07f);
        } else {
            cBg = dk ? 0xFF0E1014 : 0xFFF3F4F7;
            cCard = dk ? 0xFF181B21 : 0xFFFFFFFF;
            cChip = dk ? 0xFF262A33 : 0xFFE8EBF0;
        }
        cText = dk ? 0xFFF1F3F7 : 0xFF14171C;
        cSub = dk ? 0xFF9BA3B1 : 0xFF5E6675;
        cAccent = 0xFFE5384D;
        cDanger = dk ? 0xFFFF8A94 : 0xFFC62839;

        getWindow().setStatusBarColor(cBg);
        getWindow().setNavigationBarColor(cBg);
        if (!dk) {
            int f = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) f |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            getWindow().getDecorView().setSystemUiVisibility(f);
        }

        ScrollView sv = new ScrollView(this);
        scroll = sv;
        sv.setBackgroundColor(cBg);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(16), dp(20), dp(16), dp(28));
        sv.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final int MP = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WC = ViewGroup.LayoutParams.WRAP_CONTENT;

        // رأس الصفحة
        root.addView(text(getString(R.string.app_title), 26, cText, true), lp(MP, WC, 0));
        root.addView(text("تشغيل صوت يوتيوب في الخلفية", 14, cSub, false), lp(MP, WC, 2));

        // ===== بطاقة التشغيل الحالي =====
        LinearLayout now = card();
        stateChip = text("", 13, cSub, true);
        now.addView(stateChip, lp(WC, WC, 0));
        titleView = text("", 18, cText, true);
        titleView.setMaxLines(3);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        now.addView(titleView, lp(MP, WC, 8));
        listInfo = text("", 13, cAccent, true);
        listInfo.setVisibility(View.GONE);
        now.addView(listInfo, lp(MP, WC, 4));

        timeBox = new LinearLayout(this);
        timeBox.setOrientation(LinearLayout.VERTICAL);
        timeBox.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        seek = new SeekBar(this);
        seek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        seek.setProgressTintList(ColorStateList.valueOf(cAccent));
        seek.setThumbTintList(ColorStateList.valueOf(cAccent));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(cChip));
        timeBox.addView(seek, lp(MP, WC, 6));
        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        timeNow = text("0:00", 13, cSub, false);
        timeTotal = text("0:00", 13, cSub, false);
        times.addView(timeNow, new LinearLayout.LayoutParams(0, WC, 1f));
        timeTotal.setGravity(Gravity.END);
        times.addView(timeTotal, new LinearLayout.LayoutParams(0, WC, 1f));
        timeBox.addView(times, lp(MP, WC, 0));
        now.addView(timeBox, lp(MP, WC, 4));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser) timeNow.setText(PlayerService.fmt(p * 1000));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                dragging = false;
                if (PlayerService.active) {
                    send(new Intent(MainActivity.this, PlayerService.class)
                            .setAction(PlayerService.A_SEEK)
                            .putExtra(PlayerService.EXTRA_START, sb.getProgress()));
                }
            }
        });

        LinearLayout tr = new LinearLayout(this);
        tr.setOrientation(LinearLayout.HORIZONTAL);
        tr.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        rewBtn = button("", cChip, cText, 16, v -> sendIfActive(PlayerService.A_REW));
        playBtn = button("\u25B6", cAccent, Color.WHITE, 22, v -> sendIfActive(PlayerService.A_TOGGLE));
        fwdBtn = button("", cChip, cText, 16, v -> sendIfActive(PlayerService.A_FWD));
        LinearLayout.LayoutParams sideLp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, dp(64), 1.3f);
        midLp.leftMargin = dp(10);
        midLp.rightMargin = dp(10);
        tr.addView(rewBtn, sideLp);
        tr.addView(playBtn, midLp);
        tr.addView(fwdBtn, new LinearLayout.LayoutParams(0, dp(56), 1f));
        now.addView(tr, lp(MP, WC, 14));

        // أزرار التالي/السابق: تظهر فقط أثناء تشغيل قائمة تشغيل أو قناة
        listRow = new LinearLayout(this);
        listRow.setOrientation(LinearLayout.HORIZONTAL);
        listRow.setVisibility(View.GONE);
        prevBtn = button("\u23EE  السابق", cChip, cText, 14, v -> sendIfActive(PlayerService.A_PREV));
        nextBtn = button("التالي  \u23ED", cChip, cText, 14, v -> sendIfActive(PlayerService.A_NEXT));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        plp.rightMargin = dp(5);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        nlp.leftMargin = dp(5);
        listRow.addView(prevBtn, plp);
        listRow.addView(nextBtn, nlp);
        now.addView(listRow, lp(MP, WC, 10));

        TextView stop = button("إيقاف وإغلاق التشغيل", cChip, cDanger, 15,
                v -> sendIfActive(PlayerService.A_STOP));
        now.addView(stop, lp(MP, dp(48), 10));
        collapse(now, "open_now", 3);
        root.addView(now, lp(MP, WC, 16));

        // ===== بطاقة تشغيل رابط =====
        LinearLayout link = card();
        link.addView(text("تشغيل رابط", 16, cText, true), lp(WC, WC, 0));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        input = field("الصق رابط فيديو أو قائمة تشغيل أو قناة");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        input.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        row.addView(input, new LinearLayout.LayoutParams(0, WC, 1f));
        TextView paste = button("لصق", cChip, cText, 14, v -> pasteLink());
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(64), dp(48));
        pl.rightMargin = dp(8);
        row.addView(paste, pl);
        link.addView(row, lp(MP, WC, 10));

        startInput = field("وقت البدء (اختياري)  مثل 2:45");
        startInput.setInputType(InputType.TYPE_CLASS_TEXT);
        startInput.setTextDirection(View.TEXT_DIRECTION_LTR);
        startInput.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        link.addView(startInput, lp(MP, WC, 8));

        nameInput = field("اسم يظهر في القائمة (اختياري)");
        nameInput.setInputType(InputType.TYPE_CLASS_TEXT);
        link.addView(nameInput, lp(MP, WC, 8));

        LinearLayout acts = new LinearLayout(this);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        TextView go = button("تشغيل", cAccent, Color.WHITE, 16, v -> onPlayClicked());
        TextView jump = button("انتقال للوقت", cChip, cText, 14, v -> onJumpClicked());
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(0, dp(52), 1.2f);
        LinearLayout.LayoutParams jl = new LinearLayout.LayoutParams(0, dp(52), 1f);
        jl.rightMargin = dp(8);
        acts.addView(go, gl);
        acts.addView(jump, jl);
        link.addView(acts, lp(MP, WC, 12));
        link.addView(button("إضافة للقائمة", cChip, cText, 14, v -> onQueueAdd()), lp(MP, dp(46), 8));
        collapse(link, "open_link", 1);
        root.addView(link, lp(MP, WC, 14));

        // ===== بطاقة قائمة الانتظار =====
        LinearLayout qc = card();
        queueTitle = text("قائمة الانتظار", 16, cText, true);
        qc.addView(queueTitle, lp(WC, WC, 0));
        queueBox = new LinearLayout(this);
        queueBox.setOrientation(LinearLayout.VERTICAL);
        qc.addView(queueBox, lp(MP, WC, 8));
        LinearLayout qa = new LinearLayout(this);
        qa.setOrientation(LinearLayout.HORIZONTAL);
        qa.addView(button("التالي الآن", cAccent, Color.WHITE, 14, v -> onNextNow()),
                new LinearLayout.LayoutParams(0, dp(46), 1f));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        cp.rightMargin = dp(8);
        qa.addView(button("مسح القائمة", cChip, cDanger, 14, v -> writeQueue(new ArrayList<>())), cp);
        qc.addView(qa, lp(MP, WC, 10));
        qc.addView(text("اضغط على اسم العنصر لتغييره.", 12, cSub, false), lp(WC, WC, 8));
        collapse(qc, "open_queue", 1);
        root.addView(qc, lp(MP, WC, 14));

        // ===== بطاقة الإعدادات =====
        TextView setTitle = text("الإعدادات", 20, cText, true);
        root.addView(setTitle, lp(WC, WC, 6));
        LinearLayout secPlay = section(root, "\uD83C\uDFA7", 0xFF2979FF, "التشغيل", "التقديم والسرعة، مؤقت النوم، الاستئناف، القوائم");
        LinearLayout secFb = section(root, "f", 0xFF1877F2, "حساب فيسبوك", "تسجيل الدخول لتشغيل الفيديوهات الخاصة");
        secFb.addView(text("سجّل الدخول مرة واحدة ليتمكن المشغّل من تشغيل فيديوهات فيسبوك التي تتطلب حسابًا ويتجاوز نافذة «تسجيل الدخول». كلمة المرور لا يقرؤها التطبيق، وتُحفظ جلسة الدخول على جهازك فقط.", 12, cSub, false), lp(WC, WC, 8));
        final TextView fbLogin = button("تسجيل الدخول إلى فيسبوك", cChip, cText, 14, v -> startActivity(new Intent(this, FbLoginActivity.class)));
        secFb.addView(fbLogin, lp(WC, WC, 8));
        final TextView fbOut = button("تسجيل الخروج من فيسبوك", cChip, cText, 14, v -> {
            FbLoginActivity.clearFb();
            toast("تم تسجيل الخروج من فيسبوك");
        });
        secFb.addView(fbOut, lp(WC, WC, 8));
        LinearLayout secYt = section(root, "\u25B6", 0xFFE5384D, "صفحة يوتيوب", "إخفاء Shorts، نسخة الجوال، وضع الأداء");
        LinearLayout secBrowse = section(root, "\uD83C\uDCCF", 0xFF5E35B1, "التصفح بالبطاقات", "السحب في ملء الشاشة، مصدر البطاقات، خطوة الصوت");
        LinearLayout secMic = section(root, "\uD83C\uDFA4", 0xFF8E24AA, "الميكروفون", "متى يعمل، والبحث الصوتي");
        LinearLayout secVoice = section(root, "\uD83C\uDF99", 0xFFD81B60, "التحكم الصوتي", "الأوامر، القاموس، قوالب بصمة الصوت");
        LinearLayout secRemote = section(root, "\uD83D\uDD18", 0xFF3949AB, "ريموت بلوتوث", "أزرار السماعة والريموت");
        LinearLayout secMini = section(root, "\uD83D\uDCFA", 0xFF8E24AA, "النافذة المصغرة", "حجم النافذة ومكانها والفقاعة");
        LinearLayout secShare = section(root, "\uD83D\uDD17", 0xFF2EAA5B, "المشاركة وقائمة الانتظار", "سلوك مشاركة الروابط");
        LinearLayout secLook = section(root, "\uD83C\uDFA8", 0xFFFB8C00, "المظهر والعرض", "الثيم، لون الخلفية، عرض المكتبة");
        LinearLayout secFont = section(root, "Aa", 0xFF00897B, "الخط", "النوع، الحجم، الغامق، ملف خط مخصص");
        buildFontSection(secFont);
        LinearLayout secSecurity = section(root, "\uD83D\uDD12", 0xFFC62828, "الأمان والخصوصية", "قفل التطبيق، الوضع الصارم، منع اللقطات، مسح البيانات");
        cycleButton(secSecurity, "قفل التطبيق", "app_lock", Guard.LOCK_LABELS);
        buildPatternLockUi(secSecurity);
        addSwitch(secSecurity, "الوضع الصارم: حجب كل اتصال خارج نطاقات يوتيوب وجوجل (يعطّل DeArrow للصور)", prefs.getBoolean("strict_net", false),
                (cb, on) -> prefs.edit().putBoolean("strict_net", on).apply());
        addSwitch(secSecurity, "منع لقطات الشاشة وإخفاء التطبيق في «التطبيقات الأخيرة» (يسري عند إعادة الفتح)", prefs.getBoolean("secure_flag", false),
                (cb, on) -> prefs.edit().putBoolean("secure_flag", on).apply());
        secSecurity.addView(button("مسح بيانات التصفح وتسجيل الخروج", cChip, cText, 14, v -> confirmClearBrowsing()), lp(MP, WC, 8));
        secSecurity.addView(text("الحماية المدمجة: التنقل مقصور على نطاقات يوتيوب وجوجل، التنزيلات معطّلة، أذونات الكاميرا والميكروفون والموقع للصفحات مرفوضة، لا جسر جافا للصفحات، تصفح آمن مفعّل، لا نسخ احتياطي سحابي، وخطأ الشهادة يلغي التحميل. الميزات الخارجية (SponsorBlock وDeArrow والعدّاد) معطّلة افتراضيًا.", 12, cSub, false), lp(WC, WC, 8));
        LinearLayout secBackup = section(root, "\uD83D\uDCBE", 0xFF546E7A, "نسخ احتياطي", "تصدير واستيراد كل الإعدادات");
        secBackup.addView(text("يحفظ كل الإعدادات والقوائم (الاشتراكات والسجل وقائمة الانتظار…) في ملف JSON واحد، لتستعيدها بعد إعادة التثبيت أو على جهاز آخر. ملف الخط المخصص لا يدخل فيه.", 13, cSub, false), lp(MP, WC, 8));
        secBackup.addView(button("تصدير الإعدادات فقط (موصى به)", cChip, cText, 14, v -> startBackup(0)), lp(MP, WC, 8));
        secBackup.addView(button("تصدير الإعدادات مع القوائم والسجل", cChip, cText, 14, v -> startBackup(1)), lp(MP, WC, 8));
        secBackup.addView(button("استيراد الإعدادات من ملف", cChip, cText, 14, v -> confirmImport()), lp(MP, WC, 8));
        secBackup.addView(text("الملف نص عادي غير مشفّر: احفظه في مكان خاص ولا تشاركه. إعدادات الأمان (القفل وغيره) لا تدخل فيه ولا تُستورد منه، وكذلك أي مفتاح يشبه الأسرار.", 12, cSub, false), lp(WC, WC, 8));
        LinearLayout secUpdate = section(root, "\u2B07", 0xFF2E7D32, "تحديث التطبيق", "التحقق من إصدار جديد على GitHub وتثبيته");
        buildUpdateUi(secUpdate);
        LinearLayout secOpen = section(root, "\uD83D\uDD17", 0xFF1565C0, "الفتح من الروابط والمشاركة", "ظهور التطبيق عند فتح روابط يوتيوب");
        secOpen.addView(text("ليظهر هذا التطبيق كخيار عند الضغط على رابط يوتيوب في المتصفح أو واتساب: افتح الإعدادات ← «إضافة روابط» ← فعّل روابط يوتيوب. في أندرويد 12+ لا يظهر التطبيق للروابط إلا بعد هذه الخطوة. أما المشاركة من تطبيق يوتيوب فتعمل مباشرة، ويظهر التطبيق في الصف العلوي بعد استخدامه مرة.", 13, cSub, false), lp(MP, WC, 8));
        secOpen.addView(button("فتح إعدادات «الفتح افتراضيًا»", cChip, cText, 14, v -> openByDefault()), lp(MP, WC, 8));
        secLook.addView(text("عرض قوائم المكتبة (الاشتراكات والسجل)", 13, cSub, false), lp(WC, WC, 12));
        thumbChips = chips(secLook, new String[]{"عادي", "صور مصغرة"}, i -> {
            prefs.edit().putBoolean("thumbs", i == 1).apply();
            styleChips(thumbChips, i);
        });
        styleChips(thumbChips, prefs.getBoolean("thumbs", true) ? 1 : 0);
        addSwitch(secYt, "إخفاء Shorts / Reels", prefs.getBoolean("hide_shorts", true),
                (cb, on) -> prefs.edit().putBoolean("hide_shorts", on).apply());
        addSwitch(secYt, "إخفاء تبويب «أنت» في الشريط السفلي بجانب Shorts", prefs.getBoolean("hide_you", true),
                (cb, on) -> prefs.edit().putBoolean("hide_you", on).apply());
        addSwitch(secYt, "إخفاء تبويب «الاشتراكات» في الشريط السفلي", prefs.getBoolean("hide_subs", true),
                (cb, on) -> prefs.edit().putBoolean("hide_subs", on).apply());
        addSwitch(secYt, "فرض نسخة الجوال من يوتيوب (أخف وأسرع، مفيد للتابلت)", prefs.getBoolean("mobile_ua", true),
                (cb, on) -> prefs.edit().putBoolean("mobile_ua", on).apply());
        heading(secBrowse, "التوسيع والسحب");
        addSwitch(secBrowse, "ملء شاشة التابلت عند توسيع الفيديو (تكبير بنفس النسبة مع قص الأطراف، بدون تمديد)", prefs.getBoolean("fs_fill", false),
                (cb, on) -> prefs.edit().putBoolean("fs_fill", on).apply());
        secBrowse.addView(text("السحب يمينًا/يسارًا في وضع التوسيع لتصفح فيديوهات متسلسلة (بطاقات متوقفة، وعند «تشغيل» يعود لملء الشاشة تلقائيًا)", 13, cSub, false), lp(WC, WC, 16));
        final TextView[][] swChips = new TextView[1][];
        swChips[0] = chips(secBrowse, new String[]{"إيقاف", "من السجل", "من المقترحات", "من اشتراكاتي (عشوائي)"}, i -> {
            prefs.edit().putInt("swipe_src", i).apply();
            styleChips(swChips[0], i);
        });
        styleChips(swChips[0], Math.max(0, Math.min(3, prefs.getInt("swipe_src", 1))));
        heading(secBrowse, "الاتجاه والتكرار");
        addSwitch(secBrowse, "اتجاه السحب عربي: السحب لليمين = التالي، ولليسار = السابق", prefs.getBoolean("swipe_rtl", true),
                (cb, on) -> prefs.edit().putBoolean("swipe_rtl", on).apply());
        addSwitch(secBrowse, "السجل: السماح بإعادة بطاقات سبق عرضها عند نفاد الجديد", prefs.getBoolean("hist_repeat", false),
                (cb, on) -> prefs.edit().putBoolean("hist_repeat", on).apply());
        addSwitch(secBrowse, "المقترحات: السماح بإعادة بطاقات سبق عرضها", prefs.getBoolean("sugg_repeat", false),
                (cb, on) -> prefs.edit().putBoolean("sugg_repeat", on).apply());
        addSwitch(secBrowse, "اشتراكاتي: السماح بإعادة بطاقات سبق عرضها", prefs.getBoolean("subs_repeat", false),
                (cb, on) -> prefs.edit().putBoolean("subs_repeat", on).apply());
        addSwitch(secRemote, "تفعيل ريموت البلوتوث وأزرار السماعة", prefs.getBoolean("remote_ctl", true),
                (cb, on) -> prefs.edit().putBoolean("remote_ctl", on).apply());
        heading(secPlay, "SponsorBlock (تخطي الإعلانات داخل الفيديو)");
        addSwitch(secPlay, "تخطي مقاطع الرعاة والترويج تلقائيًا (يتصل بخادم sponsor.ajay.app)", prefs.getBoolean("sb_on", false),
                (cb, on) -> prefs.edit().putBoolean("sb_on", on).apply());
        addSwitch(secPlay, "تخطي المقدمة والخاتمة أيضًا", prefs.getBoolean("sb_extra", false),
                (cb, on) -> prefs.edit().putBoolean("sb_extra", on).apply());
        secPlay.addView(text("يعمل على الفيديو داخل صفحة يوتيوب فقط، لا في التشغيل بالخلفية. يُرسَل جزء من بصمة معرّف الفيديو لا المعرّف نفسه.", 12, cSub, false), lp(WC, WC, 8));
        heading(secPlay, "DeArrow وعدّاد عدم الإعجاب وتخطي الصمت");
        addSwitch(secPlay, "DeArrow: استبدال عناوين الفيديوهات المبالغ فيها بعناوين المجتمع", prefs.getBoolean("de_on", false),
                (cb, on) -> prefs.edit().putBoolean("de_on", on).apply());
        addSwitch(secPlay, "DeArrow: استبدال الصور المصغّرة أيضًا (تجريبي)", prefs.getBoolean("de_thumb", false),
                (cb, on) -> prefs.edit().putBoolean("de_thumb", on).apply());
        addSwitch(secPlay, "عرض عدد عدم الإعجاب (Return YouTube Dislike)", prefs.getBoolean("ryd_on", false),
                (cb, on) -> prefs.edit().putBoolean("ryd_on", on).apply());
        addSwitch(secPlay, "تخطي الصمت تلقائيًا بتسريع المقاطع الصامتة (تجريبي)", prefs.getBoolean("sil_on", false),
                (cb, on) -> prefs.edit().putBoolean("sil_on", on).apply());
        cycleButton(secPlay, "سرعة تجاوز الصمت", "sil_speed", new String[]{"2x", "2.5x", "3x", "4x"});
        heading(secPlay, "عزل صوت الكلام (تقليل الموسيقى والمؤثرات)");
        addSwitch(secPlay, "عزل الكلام: تقليل الموسيقى والمؤثرات في الخلفية (تجريبي)", prefs.getBoolean("voice_on", false),
                (cb, on) -> prefs.edit().putBoolean("voice_on", on).apply());
        cycleButton(secPlay, "قوة العزل", "voice_mode", new String[]{"خفيف: فلترة الصوت فقط", "قوي: فلترة + كتم المقاطع التي بلا كلام"});
        secPlay.addView(text("يعمل في صفحة يوتيوب وفي التشغيل بالخلفية (يُطبَّق عند بدء كل تشغيل، فأعد التشغيل بعد تغيير الإعداد). هذا فلترة للإشارة وليس فصلًا بالذكاء الاصطناعي: يُضعف الموسيقى والمؤثرات كثيرًا لكنه لا يزيل موسيقى مدمجة تحت صوت المتحدث بالكامل.", 12, cSub, false), lp(WC, WC, 8));
        secPlay.addView(text("هذه الميزات تتصل بخوادم خارجية (DeArrow وSponsorBlock على sponsor.ajay.app، والعدّاد على returnyoutubedislikeapi.com) وتعمل في صفحة يوتيوب فقط. العدّاد يرسل معرّف الفيديو نفسه. تخطي الصمت قد لا يعمل على كل الأجهزة، فأطفئه إن لاحظت انقطاعًا في الصوت.", 12, cSub, false), lp(WC, WC, 8));
        heading(secRemote, "تنقل الريموت وريموت الهاتف (مثل YouTube TV)");
        addSwitch(secRemote, "إطار تحديد كبير (للجلوس بعيدًا عن الشاشة)", prefs.getBoolean("tv_big", false),
                (cb, on) -> prefs.edit().putBoolean("tv_big", on).apply());
        addSwitch(secRemote, "التنقل بأسهم الريموت داخل صفحة يوتيوب مع إطار تحديد حول العنصر", prefs.getBoolean("tv_nav", true),
                (cb, on) -> prefs.edit().putBoolean("tv_nav", on).apply());
        cycleButton(secRemote, "لون إطار التحديد", "tv_ring", new String[]{"أصفر", "أخضر", "سماوي", "أبيض"});
        secRemote.addView(text("الأسهم تحرّك التحديد، وOK يضغط العنصر، والسهم لأعلى عند أول الصفحة ينقل التحديد إلى الشريط العلوي.", 12, cSub, false), lp(WC, WC, 8));
        addSwitch(secRemote, "تشغيل ريموت الهاتف (يظهر عنوان ورمز اقتران على الشاشة)", prefs.getBoolean("rc_on", false),
                (cb, on) -> {
                    prefs.edit().putBoolean("rc_on", on).apply();
                    if (on) Toast.makeText(this, "افتح شاشة المتصفح ليظهر رمز الاقتران", Toast.LENGTH_LONG).show();
                });
        secRemote.addView(button("عرض عنوان الريموت ورمز الاقتران", cChip, cText, 14, v -> showRcInfo()), lp(MP, WC, 8));
        secRemote.addView(text("الأمان: يستمع الريموت على شبكة Wi-Fi المحلية فقط ويرفض أي جهاز من خارجها. رمز الاقتران 10 رموز عشوائية يتجدد عند كل تشغيل ولا يُرسَل عبر الشبكة، وكل أمر موقّع ومرقّم فلا يمكن تزويره أو إعادته. بعد 5 محاولات خاطئة يُقفل 5 دقائق، ويتوقف وحده بعد 15 دقيقة بلا استخدام، ويُطفأ عند كل تشغيل جديد للتطبيق. لا يستطيع فتح روابط ولا تنفيذ نصوص، بل أوامر تحكم فقط. الاتصال غير مشفّر (HTTP) فلا تستعمله على شبكة عامة.", 12, cSub, false), lp(WC, WC, 8));
        heading(secRemote, "إعادة تعيين الأزرار");
        secRemote.addView(text("اختر وظيفة كل زوج أزرار (تعمل والتطبيق في المقدمة؛ الأسهم تعمل في ملء الشاشة أو البطاقات).", 13, cSub, false), lp(WC, WC, 8));
        for (int gi = 0; gi < RemoteControl.GROUP_KEYS.length; gi++) {
            cycleButton(secRemote, RemoteControl.GROUP_TITLES[gi], RemoteControl.GROUP_KEYS[gi], RemoteControl.PAIR_LABELS);
        }
        heading(secRemote, "أزرار عامة");
        cycleButton(secRemote, "ضغط OK المطوّل (في ملء الشاشة)", "ok_long", new String[]{"قائمة خيارات الفيديو (الافتراضي)", "تبديل السرعة", "إعجاب", "بلا وظيفة"});
        addSwitch(secRemote, "أزرار الأرقام 0–9 تقفز إلى 0%–90% من الفيديو (في ملء الشاشة)", prefs.getBoolean("num_seek", false),
                (cb, on) -> prefs.edit().putBoolean("num_seek", on).apply());
        addSwitch(secRemote, "الخروج بضغطتَي رجوع (تفاديًا للخروج بالخطأ)", prefs.getBoolean("back_double", false),
                (cb, on) -> prefs.edit().putBoolean("back_double", on).apply());
        secRemote.addView(text("الأزرار المدعومة: تشغيل/إيقاف، التالي والسابق (تبديل الفيديو بالبطاقات)، تقديم وترجيع، وإيقاف (يلغي البطاقات).", 13, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        secRemote.addView(text("في ملء الشاشة تعمل أيضًا ريموتات لوحة المفاتيح: الأسهم يمين/يسار، PageUp/PageDown، وEnter أو مسافة للتشغيل.", 13, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        heading(secMic, "التفعيل");
        addSwitch(secMic, "تفعيل الميكروفون والأوامر الصوتية (دون إنترنت)", prefs.getBoolean("voice_ctl", false),
                (cb, on) -> prefs.edit().putBoolean("voice_ctl", on).apply());
        cycleButton(secMic, "متى يعمل الميكروفون", "mic_mode", new String[]{"في ملء الشاشة فقط (الوضع الحالي)", "منذ فتح التطبيق"});
        secMic.addView(text("«منذ فتح التطبيق» يُبقي الميكروفون يستمع لأوامرك طوال وجود التطبيق في المقدمة (يتوقف عند مغادرته)، ويظهر زر 🎙 في الشريط العلوي لفتحه وإغلاقه. يستهلك بطارية أكثر قليلًا.", 12, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        addSwitch(secMic, "أمر «اغلاق الميكروفون» يطفئ التفعيل نهائيًا", prefs.getBoolean("mic_off_persist", false),
                (cb, on) -> prefs.edit().putBoolean("mic_off_persist", on).apply());
        secMic.addView(text("مطفأ: «اغلاق الميكروفون» يغلقه لهذه الجلسة فقط ويعود عند فتح التطبيق مجددًا أو بزر 🎙. مفعّل: يُطفئ سويتش التفعيل أعلاه.", 12, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        addSwitch(secMic, "مؤشر الاستماع (دائرة حمراء تومض على زر 🎙 العلوي)", prefs.getBoolean("mic_ind", true),
                (cb, on) -> prefs.edit().putBoolean("mic_ind", on).apply());
        addSwitch(secMic, "في وضع «منذ فتح التطبيق»: العمل فقط عند توصيل سماعة أو بلوتوث", prefs.getBoolean("mic_headset", false),
                (cb, on) -> prefs.edit().putBoolean("mic_headset", on).apply());

        heading(secMic, "كلمة التنبيه");
        addSwitch(secMic, "اشتراط كلمة تنبيه قبل الأوامر (في وضع «منذ فتح التطبيق» خارج ملء الشاشة)", prefs.getBoolean("wake_on", false),
                (cb, on) -> prefs.edit().putBoolean("wake_on", on).apply());
        final EditText wakeEt = field("يا يوتيوب");
        wakeEt.setText(prefs.getString("wake_phrase", "يا يوتيوب"));
        wakeEt.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int af) { }
            public void onTextChanged(CharSequence s, int st, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) { prefs.edit().putString("wake_phrase", s.toString().trim()).apply(); }
        });
        secMic.addView(wakeEt, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        cycleButton(secMic, "مدة الإصغاء للأوامر بعد كلمة التنبيه", "wake_win", new String[]{"10 ثوانٍ", "6 ثوانٍ", "15 ثانية"});
        secMic.addView(text("مثال: «يا يوتيوب بحث» أو قل «يا يوتيوب» ثم الأمر. تقلل الأوامر الخاطئة من صوت الفيديو. لا تُطلب أثناء ملء الشاشة ولا أثناء نتائج البحث.", 12, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        heading(secMic, "أوامر الفيديو");
        addSwitch(secMic, "تفعيل «اشترك» و«أعجبني» و«احفظ / المشاهدة لاحقًا» بالصوت", prefs.getBoolean("cmd_extra", true),
                (cb, on) -> prefs.edit().putBoolean("cmd_extra", on).apply());
        cycleButton(secMic, "أمر «اشترك» يعمل على", "sub_mode", new String[]{"اشتراك محلي بالتطبيق", "اشتراك يوتيوب", "الاثنان معًا"});
        secMic.addView(text("تعمل داخل صفحة فيديو. «اشتراك يوتيوب» و«احفظ» يحتاجان تسجيل الدخول، ويعتمدان على أزرار الصفحة فقد يتغيران مع تحديثات يوتيوب. يمكن تعديل كلمات هذه الأوامر من قسم الأوامر الصوتية.", 12, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        heading(secMic, "البحث الصوتي");
        cycleButton(secMic, "نوع البحث الافتراضي", "vs_type", new String[]{"فيديوهات", "قنوات", "قوائم تشغيل"});
        addSwitch(secMic, "شريط تذكير بالأوامر أسفل النتائج", prefs.getBoolean("vs_footer", true),
                (cb, on) -> prefs.edit().putBoolean("vs_footer", on).apply());
        addSwitch(secMic, "عرض النتائج في طبقة خاصة بالتطبيق (صور وعناوين) بدل ترقيم صفحة يوتيوب", prefs.getBoolean("vs_native", false),
                (cb, on) -> prefs.edit().putBoolean("vs_native", on).apply());
        addSwitch(secMic, "حفظ سجل البحث الصوتي (للأمر «ابحث مرة أخرى»)", prefs.getBoolean("vs_hist_on", true),
                (cb, on) -> prefs.edit().putBoolean("vs_hist_on", on).apply());
        final TextView histTv = text(histText(), 12, cSub, false);
        secMic.addView(histTv, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        secMic.addView(button("مسح سجل البحث الصوتي", 0xFF424242, 0xFFFFFFFF, 14, v -> {
            prefs.edit().remove("vs_hist").apply();
            histTv.setText(histText());
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 8));
        secMic.addView(text("قل «بحث» ثم انطق ما تريد. غيّر النوع بكلامك: ابدأ بـ«قناة» أو «قائمة تشغيل» أو «فيديو». تظهر النتائج مرقّمة ثم قل: «رقم واحد» … «رقم عشرة» للفتح والتشغيل، «التالي» و«رجوع» للتمرير، «إلغاء» للإغلاق، و«ابحث مرة أخرى» لإعادة آخر بحث. عند اختيار قناة تظهر فيديوهاتها مرقّمة، وعند اختيار قائمة تشغيل تبدأ من أول فيديو. يحتاج إنترنت وخدمة التعرف على الكلام من جوجل.", 12, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        secVoice.addView(text("الأوامر: «تشغيل البطاقة» «التالي» «رجوع» «تشغيل» «إلغاء» «اغلاق البطاقة» «اغلاق الميكروفون» «زيادة الصوت» «انقاص الصوت» «كتم الصوت» «ايقاف الفيديو» «تشغيل الفيديو» «بحث» «رقم N»", 13, cSub, false), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        secVoice.addView(text("النموذج الصوتي يُنزَّل ويُضمَّن تلقائيًا عند البناء. إن لم يُضمَّن (فشل التنزيل) ضع نموذج Vosk عربيًا (مجلد مفكوك أو zip) في: "
                + VoiceControl.baseDir(this).getAbsolutePath(), 12, cSub, false), lp(WC, WC, 16));
        secBrowse.addView(button("مسح قائمة كل البطاقات المعروضة (لتعود للظهور)", cChip, cText, 13,
                v -> {
                    prefs.edit().remove("seen_sub").apply();
                    android.widget.Toast.makeText(this, "تم المسح", android.widget.Toast.LENGTH_SHORT).show();
                }), lp(MP, dp(44), 8));
        addSwitch(secVoice, "وضع التشخيص: يعرض رسالة بما سمعه التطبيق وهل طابق أمرًا (لاختبار كلمات القاموس)", prefs.getBoolean("voice_debug", false),
                (cb, on) -> prefs.edit().putBoolean("voice_debug", on).apply());
        heading(secBrowse, "الصوت بالسحب");
        secBrowse.addView(text("خطوة الصوت (عدد الدرجات): اكتب رقمًا من 1 إلى 50، يُطبَّق على السحب والأمر الصوتي معًا. السحب: كل حركة قصيرة = هذا العدد من الدرجات. الأمر الصوتي: مثلًا 2 يعني «زيادة الصوت» تزيد 2 ثم 4 ثم 6 عند التكرار (والعكس في الإنقاص). درجات النظام عادةً 15 درجة.", 13, cSub, false), lp(WC, WC, 16));
        final EditText stepEt = field("1");
        stepEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        stepEt.setText(String.valueOf(prefs.getInt("vol_deg", prefs.getInt("vol_vstep", 1))));
        stepEt.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            public void onTextChanged(CharSequence a, int b, int c, int d) { }
            public void afterTextChanged(android.text.Editable e) {
                try {
                    int n = Integer.parseInt(e.toString().trim());
                    prefs.edit().putInt("vol_deg", Math.max(1, Math.min(50, n))).apply();
                } catch (Exception ignored) {
                }
            }
        });
        secBrowse.addView(stepEt, lp(MP, WC, 8));
        heading(secVoice, "قاموس الأوامر");
        secVoice.addView(text("قاموس الأوامر الصوتية: اكتب الكلمات أو العبارات المقبولة لكل أمر مفصولة بفاصلة (يمكن أن تكون العبارة عدة كلمات). تُطبَّق عند الدخول لملء الشاشة. افصل بين الكلمات بفاصلة (،) وإلا اعتُبرت عدة كلمات متتالية عبارةً واحدة تُنطق معًا. كلمة غير موجودة في النموذج الصوتي قد لا تُلتقط.", 13, cSub, false), lp(WC, WC, 16));
        for (int di = 0; di < VoiceControl.DICT_CMDS.length; di++) {
            final int idx = di;
            secVoice.addView(text(VoiceControl.DICT_LABELS[idx], 13, cText, true), lp(WC, WC, 10));
            final EditText de = field("");
            de.setSingleLine(false);
            de.setText(VoiceControl.dictGet(this, idx));
            de.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
                public void onTextChanged(CharSequence a, int b, int c, int d) { }
                public void afterTextChanged(android.text.Editable e) {
                    prefs.edit().putString(VoiceControl.dictKey(idx), e.toString()).apply();
                }
            });
            secVoice.addView(de, lp(MP, WC, 4));
            secVoice.addView(button("استعادة الافتراضي", cChip, cText, 12, v -> de.setText(VoiceControl.dictDefault(idx))), lp(MP, dp(40), 4));
        }
        heading(secVoice, "قوالب بصمة الصوت");
        secVoice.addView(text("قوالب صوتية (بصمة صوتك): سجّل صوتك لكل أمر 3 مرات (حتى 5) بنفس الطريقة التي ستنطقها. يعمل القالب بجانب القاموس النصي ولا يحتاج أن تكون الكلمة ضمن نموذج الصوت. سجّل في مكان هادئ وبنفس المسافة من الميكروفون. اضغط «تسجيل» ثم تكلم فور ظهور الرسالة.", 13, cSub, false), lp(WC, WC, 16));
        final TextView[][] sensChips = new TextView[1][];
        sensChips[0] = chips(secVoice, new String[]{"صارم", "متوسط", "متساهل"}, i -> {
            prefs.edit().putInt("vt_sens", i).apply();
            styleChips(sensChips[0], i);
        });
        styleChips(sensChips[0], Math.max(0, Math.min(2, prefs.getInt("vt_sens", 1))));
        final boolean[] recBusy = {false};
        for (int ti = 0; ti < VoiceControl.DICT_CMDS.length; ti++) {
            final int cmdId = VoiceControl.DICT_CMDS[ti];
            secVoice.addView(text(VoiceControl.DICT_LABELS[ti], 13, cText, true), lp(WC, WC, 10));
            final TextView cnt = text("القوالب المسجلة: " + VoiceTemplates.count(this, cmdId) + " / " + VoiceTemplates.MAX_TPL, 12, cSub, false);
            secVoice.addView(cnt, lp(WC, WC, 2));
            secVoice.addView(button("تسجيل قالب", cChip, cText, 12, v -> {
                if (recBusy[0]) return;
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 78);
                    android.widget.Toast.makeText(this, "امنح صلاحية الميكروفون ثم اضغط «تسجيل قالب» مجددًا", android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                if (VoiceTemplates.count(this, cmdId) >= VoiceTemplates.MAX_TPL) {
                    android.widget.Toast.makeText(this, "اكتمل العدد، احذف القوالب لإعادة التسجيل", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                recBusy[0] = true;
                android.widget.Toast.makeText(this, "🎙 تكلم الآن…", android.widget.Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    String res;
                    short[] pcm = VoiceTemplates.recordUtterance();
                    float[][] feat = pcm == null ? null : VoiceTemplates.features(pcm, pcm.length);
                    if (feat == null) res = "لم يُسمع كلام واضح، حاول مجددًا";
                    else if (!VoiceTemplates.save(this, cmdId, feat)) res = "تعذر الحفظ";
                    else res = "تم حفظ القالب";
                    final String msg = res;
                    runOnUiThread(() -> {
                        recBusy[0] = false;
                        cnt.setText("القوالب المسجلة: " + VoiceTemplates.count(this, cmdId) + " / " + VoiceTemplates.MAX_TPL);
                        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show();
                    });
                }).start();
            }), lp(MP, dp(40), 4));
            secVoice.addView(button("حذف قوالب هذا الأمر", cChip, cText, 12, v -> {
                VoiceTemplates.clear(this, cmdId);
                cnt.setText("القوالب المسجلة: 0 / " + VoiceTemplates.MAX_TPL);
            }), lp(MP, dp(40), 4));
        }
        secYt.addView(text("وضع الصبيب الضعيف: يحدّ جودة الفيديو ليقلّ التقطيع", 13, cSub, false), lp(WC, WC, 12));
        final TextView[][] lbChips = new TextView[1][];
        lbChips[0] = chips(secYt, new String[]{"إيقاف", "ضعيف (240p)", "ضعيف جدًا (144p)", "تلقائي", "2G: تخزين مسبق"}, i -> {
            prefs.edit().putInt("lowbw", i).apply();
            styleChips(lbChips[0], i);
        });
        styleChips(lbChips[0], Math.max(0, Math.min(4, prefs.getInt("lowbw", 0))));
        secYt.addView(text("مدة التخزين المسبق في وضع 2G:", 13, cSub, false), lp(WC, WC, 8));
        final int[] bufVals = {15, 30, 60};
        final TextView[][] bufChips = new TextView[1][];
        bufChips[0] = chips(secYt, new String[]{"15 ثانية", "30 ثانية", "60 ثانية"}, i -> {
            prefs.edit().putInt("lowbw_buf", bufVals[i]).apply();
            styleChips(bufChips[0], i);
        });
        int curBuf = prefs.getInt("lowbw_buf", 30);
        styleChips(bufChips[0], curBuf == 15 ? 0 : curBuf == 60 ? 2 : 1);
        secYt.addView(text("يسري على الفيديو التالي أو بعد ثوانٍ في الصفحة المفتوحة. «2G»: 144p مع إيقاف مؤقت حتى يتجمّع نحو 30 ثانية ثم تشغيل بلا تقطيع (تتخلله وقفات انتظار)، وحجب الصور في التصفح لتوفير البيانات. «تلقائي» يعتمد على تقدير النظام لسرعة الشبكة، وهو تقدير وليس قياسًا فعليًا. للعودة إلى الجودة العادية بعد الإيقاف أعد فتح الفيديو.", 12, cSub, false), lp(WC, WC, 8));
        addSwitch(secYt, "وضع الأداء (للأجهزة البطيئة): يخفف الفحوصات الدورية", prefs.getBoolean("perf", false),
                (cb, on) -> prefs.edit().putBoolean("perf", on).apply());
        addSwitch(secYt, "إظهار شريط التقدّم القابل للسحب في نافذة الفيديو المصغّرة", prefs.getBoolean("mini_seek", true),
                (cb, on) -> prefs.edit().putBoolean("mini_seek", on).apply());
        final TextView thBtn = button("سماكة شريط النافذة المصغّرة: " + prefs.getInt("mini_seek_th", 6) + " (اضغط للتغيير)", cChip, cText, 14, v -> {
            final android.widget.EditText et = new android.widget.EditText(this);
            et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            et.setText(String.valueOf(prefs.getInt("mini_seek_th", 6)));
            et.setSelectAllOnFocus(true);
            new android.app.AlertDialog.Builder(this).setTitle("سماكة الشريط")
                    .setMessage("أدخل رقمًا من 1 إلى 12 (الافتراضي 6). يزداد قليلًا أثناء السحب.")
                    .setView(et)
                    .setPositiveButton("حفظ", (d, w) -> {
                        int n;
                        try { n = Integer.parseInt(et.getText().toString().trim()); }
                        catch (NumberFormatException e) { toast("رقم غير صالح"); return; }
                        if (n < 1 || n > 12) { toast("الرقم يجب أن يكون بين 1 و 12"); return; }
                        prefs.edit().putInt("mini_seek_th", n).apply();
                        ((TextView) v).setText("سماكة شريط النافذة المصغّرة: " + n + " (اضغط للتغيير)");
                    })
                    .setNegativeButton("إلغاء", null).show();
        });
        secYt.addView(thBtn, lp(WC, WC, 8));
        addSwitch(secYt, "إخفاء شريط التشغيل السفلي (العنوان وشريط التقدّم) أسفل التطبيق", prefs.getBoolean("hide_bar", true),
                (cb, on) -> prefs.edit().putBoolean("hide_bar", on).apply());
        addSwitch(secYt, "إظهار أزرار القفز المخصّص (±) في الإشعار", prefs.getBoolean("min_btns", true),
                (cb, on) -> prefs.edit().putBoolean("min_btns", on).apply());
        final TextView stepBtn = button("مدة قفز أزرار الإشعار: " + PlayerService.minStepOf(this) + " ثانية (اضغط للتغيير)", cChip, cText, 14, v -> {
            final android.widget.EditText et = new android.widget.EditText(this);
            et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            et.setText(String.valueOf(PlayerService.minStepOf(this)));
            et.setSelectAllOnFocus(true);
            new android.app.AlertDialog.Builder(this).setTitle("مدة القفز")
                    .setMessage("أدخل عدد الثواني من 1 إلى 3600 (الافتراضي 60 = دقيقة). تُطبَّق على زرَّي − و + في الإشعار.")
                    .setView(et)
                    .setPositiveButton("حفظ", (d, w) -> {
                        int n;
                        try { n = Integer.parseInt(et.getText().toString().trim()); }
                        catch (NumberFormatException e) { toast("رقم غير صالح"); return; }
                        if (n < 1 || n > 3600) { toast("الرقم يجب أن يكون بين 1 و 3600"); return; }
                        prefs.edit().putInt("min_step", n).apply();
                        ((TextView) v).setText("مدة قفز أزرار الإشعار: " + n + " ثانية (اضغط للتغيير)");
                    })
                    .setNegativeButton("إلغاء", null).show();
        });
        secYt.addView(stepBtn, lp(WC, WC, 8));
        addSwitch(secYt, "إظهار شريط التقدّم القابل للنقر في الإشعار", prefs.getBoolean("show_nbar", true),
                (cb, on) -> prefs.edit().putBoolean("show_nbar", on).apply());
        final TextView nthBtn = button("سماكة شريط الإشعار: " + prefs.getInt("nbar_th", 8) + " (اضغط للتغيير)", cChip, cText, 14, v -> {
            final android.widget.EditText et = new android.widget.EditText(this);
            et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            et.setText(String.valueOf(prefs.getInt("nbar_th", 8)));
            et.setSelectAllOnFocus(true);
            new android.app.AlertDialog.Builder(this).setTitle("سماكة شريط الإشعار")
                    .setMessage("أدخل رقمًا من 2 إلى 24 (الافتراضي 8). كلما قلّ الرقم صار الشريط أرقّ.")
                    .setView(et)
                    .setPositiveButton("حفظ", (d, w) -> {
                        int n;
                        try { n = Integer.parseInt(et.getText().toString().trim()); }
                        catch (NumberFormatException e) { toast("رقم غير صالح"); return; }
                        if (n < 2 || n > 24) { toast("الرقم يجب أن يكون بين 2 و 24"); return; }
                        prefs.edit().putInt("nbar_th", n).apply();
                        ((TextView) v).setText("سماكة شريط الإشعار: " + n + " (اضغط للتغيير)");
                    })
                    .setNegativeButton("إلغاء", null).show();
        });
        secYt.addView(nthBtn, lp(WC, WC, 8));
        final TextView segBtn = button("دقة شريط الإشعار: " + prefs.getInt("seg_count", 20) + " جزءًا (اضغط للتغيير)", cChip, cText, 14, v -> {
            final android.widget.EditText et = new android.widget.EditText(this);
            et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            et.setText(String.valueOf(prefs.getInt("seg_count", 20)));
            et.setSelectAllOnFocus(true);
            new android.app.AlertDialog.Builder(this).setTitle("دقة شريط الإشعار")
                    .setMessage("عدد الأجزاء القابلة للنقر، من 5 إلى 60. كلما زاد العدد زادت دقة القفز.")
                    .setView(et)
                    .setPositiveButton("حفظ", (d, w) -> {
                        int n;
                        try { n = Integer.parseInt(et.getText().toString().trim()); }
                        catch (NumberFormatException e) { toast("رقم غير صالح"); return; }
                        if (n < 5 || n > 60) { toast("الرقم يجب أن يكون بين 5 و 60"); return; }
                        prefs.edit().putInt("seg_count", n).apply();
                        ((TextView) v).setText("دقة شريط الإشعار: " + n + " جزءًا (اضغط للتغيير)");
                    })
                    .setNegativeButton("إلغاء", null).show();
        });
        secYt.addView(segBtn, lp(WC, WC, 8));
        secYt.addView(text(deviceInfo(), 12, cSub, false), lp(WC, WC, 8));
        secYt.addView(text("يُخفي أقسام Shorts وتبويبها، ويرجع تلقائيًا إن فُتح رابط Shorts. يتغير شكل يوتيوب أحيانًا فقد يظهر بعضها.", 12, cSub, false), lp(WC, WC, 8));
        secYt.addView(button("فتح الاشتراكات المحلية والسجل", cChip, cText, 13,
                v -> startActivity(new Intent(this, LibraryActivity.class))), lp(MP, dp(44), 12));

        heading(secPlay, "التحكم بالتشغيل");
        secPlay.addView(text("مدة التقديم / الترجيع (ثانية)", 13, cSub, false), lp(WC, WC, 12));
        skipChips = chips(secPlay, new String[]{"5", "10", "15", "30"}, i -> {
            prefs.edit().putInt("skip", SKIPS[i]).apply();
            styleChips(skipChips, i);
            updateSkipLabels();
        });

        secPlay.addView(text("سرعة التشغيل", 13, cSub, false), lp(WC, WC, 16));
        speedChips = chips(secPlay, new String[]{"0.75x", "1x", "1.25x", "1.5x", "2x"}, i -> {
            prefs.edit().putInt("speed", SPEEDS[i]).apply();
            styleChips(speedChips, i);
            sendIfActive(PlayerService.A_SPEED);
        });

        secPlay.addView(text("مؤقت النوم (دقيقة)", 13, cSub, false), lp(WC, WC, 16));
        sleepChips = chips(secPlay, new String[]{"إيقاف", "15", "30", "60", "90"}, i -> {
            if (i > 0 && !PlayerService.active) {
                toast("ابدأ تشغيل فيديو أولًا");
                return;
            }
            sleepPick = i;
            styleChips(sleepChips, i);
            if (PlayerService.active) {
                send(new Intent(this, PlayerService.class)
                        .setAction(PlayerService.A_SLEEP)
                        .putExtra(PlayerService.EXTRA_VALUE, SLEEPS[i]));
            }
        });
        sleepInfo = text("", 13, cAccent, true);
        sleepInfo.setVisibility(View.GONE);
        secPlay.addView(sleepInfo, lp(WC, WC, 8));
        stopSw = addSwitch(secPlay, "إيقاف بعد انتهاء هذا الفيديو", false, (cb, on) -> {
            if (suppress) return;
            if (!PlayerService.active) {
                suppress = true;
                cb.setChecked(false);
                suppress = false;
                toast("ابدأ تشغيل فيديو أولًا");
                return;
            }
            send(new Intent(this, PlayerService.class)
                    .setAction(PlayerService.A_STOPAFTER)
                    .putExtra(PlayerService.EXTRA_VALUE, on ? 1 : 0));
        });

        heading(secPlay, "الانتهاء والقوائم");
        secPlay.addView(text("عند انتهاء الفيديو", 13, cSub, false), lp(WC, WC, 16));
        endChips = chips(secPlay, new String[]{"إيقاف", "إعادة", "التالي بالقائمة"}, i -> {
            prefs.edit().putInt("endmode", i).apply();
            styleChips(endChips, i);
        });

        secPlay.addView(text("قوائم التشغيل والقنوات", 13, cSub, false), lp(WC, WC, 16));
        addSwitch(secPlay, "تشغيل عشوائي", prefs.getBoolean("shuffle", false), (cb, on) -> {
            prefs.edit().putBoolean("shuffle", on).apply();
            if (PlayerService.active) send(PlayerService.A_LISTOPT);
        });
        addSwitch(secPlay, "تكرار القائمة عند انتهائها", prefs.getBoolean("loop", false), (cb, on) -> {
            prefs.edit().putBoolean("loop", on).apply();
            if (PlayerService.active) send(PlayerService.A_LISTOPT);
        });

        heading(secPlay, "الخلفية والاستئناف");
        addSwitch(secPlay, "متابعة الفيديو في الخلفية تلقائيًا عند مغادرة التطبيق", prefs.getBoolean("auto_bg", true),
                (cb, on) -> prefs.edit().putBoolean("auto_bg", on).apply());

        addSwitch(secPlay, "استئناف كل فيديو من آخر موضع توقف عنده", prefs.getBoolean("resume", true),
                (cb, on) -> prefs.edit().putBoolean("resume", on).apply());
        secPlay.addView(button("مسح مواضع الاستئناف المحفوظة", cChip, cText, 13, v -> {
            prefs.edit().remove("positions").apply();
            toast("تم المسح");
        }), lp(MP, dp(44), 12));

        secPlay.addView(text("عدد مواضع التوقف المحفوظة (فيديوهات)", 13, cSub, false), lp(WC, WC, 16));
        posChips = chips(secPlay, new String[]{"50", "100", "300", "1000", "مخصص"}, i -> {
            if (i < MAX_POS.length) {
                prefs.edit().putInt("max_pos", MAX_POS[i]).apply();
                refreshCapChips(posChips, MAX_POS, MAX_POS[i]);
            } else {
                pickCap("max_pos", "عدد مواضع التوقف", MAX_POS, posChips, 300);
            }
        });
        refreshCapChips(posChips, MAX_POS, prefs.getInt("max_pos", 300));

        secPlay.addView(text("عدد عناصر السجل المحفوظة", 13, cSub, false), lp(WC, WC, 16));
        histChips = chips(secPlay, new String[]{"50", "100", "200", "500", "مخصص"}, i -> {
            if (i < MAX_HIST.length) {
                prefs.edit().putInt("max_hist", MAX_HIST[i]).apply();
                refreshCapChips(histChips, MAX_HIST, MAX_HIST[i]);
            } else {
                pickCap("max_hist", "عدد عناصر السجل", MAX_HIST, histChips, 200);
            }
        });
        refreshCapChips(histChips, MAX_HIST, prefs.getInt("max_hist", 200));

        LinearLayout mr = new LinearLayout(this);
        mr.setOrientation(LinearLayout.HORIZONTAL);
        mr.setGravity(Gravity.CENTER_VERTICAL);
        mr.addView(text("إظهار نافذة فيديو فوق التطبيقات", 14, cText, false),
                new LinearLayout.LayoutParams(0, WC, 1f));
        miniSw = new Switch(this);
        colorSwitch(miniSw);
        miniSw.setOnCheckedChangeListener((cb, on) -> {
            if (suppress) return;
            if (on && !Settings.canDrawOverlays(this)) {
                pendingMini = true;
                suppress = true;
                cb.setChecked(false);
                suppress = false;
                toast("فعّل «السماح بالظهور فوق التطبيقات» ثم ارجع");
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
                return;
            }
            setMini(on);
        });
        mr.addView(miniSw, new LinearLayout.LayoutParams(WC, WC));
        secMini.addView(mr, lp(MP, WC, 8));
        miniLabel = text("", 13, cSub, false);
        secMini.addView(miniLabel, lp(WC, WC, 10));
        miniSeek = new SeekBar(this);
        miniSeek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        miniSeek.setMax(MINI_MAX - MINI_MIN);
        miniSeek.setProgressTintList(ColorStateList.valueOf(cAccent));
        miniSeek.setThumbTintList(ColorStateList.valueOf(cAccent));
        miniSeek.setProgressBackgroundTintList(ColorStateList.valueOf(cChip));
        miniSeek.setProgress(prefs.getInt("mini_w", MINI_DEF) - MINI_MIN);
        miniSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) return;
                int w = p + MINI_MIN;
                miniLabel.setText("حجم النافذة: " + w);
                prefs.edit().putInt("mini_w", w).apply();
                long now = SystemClock.uptimeMillis();
                if (now - miniSent > 120) {
                    miniSent = now;
                    applyMiniSize();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                miniDrag = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                miniDrag = false;
                applyMiniSize();
            }
        });
        secMini.addView(miniSeek, lp(MP, WC, 4));
        // شكل إطار التلفاز حول النافذة المصغّرة + معاينة
        secMini.addView(text("إطار النافذة المصغّرة (على شكل تلفاز)", 14, cText, true), lp(WC, WC, 12));
        final android.widget.FrameLayout tvPrev = new android.widget.FrameLayout(this);
        final View tvScreen = new View(this);
        final TvFrame tvView = new TvFrame(this);
        tvPrev.addView(tvScreen);
        tvPrev.addView(tvView, new android.widget.FrameLayout.LayoutParams(MP, MP));
        final TextView[] tvBtn = new TextView[1];
        final Runnable tvShow = () -> {
            int tvS = Math.max(0, Math.min(TvFrame.COUNT - 1, prefs.getInt("mini_frame", TvFrame.DEFAULT)));
            int tvPw = dp(240);
            int[] tvMg = TvFrame.margins(tvS, tvPw);
            android.widget.FrameLayout.LayoutParams tvSl = new android.widget.FrameLayout.LayoutParams(MP, MP);
            tvSl.setMargins(tvMg[0], tvMg[1], tvMg[2], tvMg[3]);
            tvScreen.setLayoutParams(tvSl);
            GradientDrawable tvG = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF1E3A5F, 0xFF0B1626});
            tvScreen.setBackground(tvG);
            tvView.setStyle(tvS);
            LinearLayout.LayoutParams tvPl = lp(tvPw, TvFrame.height(tvS, tvPw), 8);
            tvPl.gravity = Gravity.CENTER_HORIZONTAL;
            tvPrev.setLayoutParams(tvPl);
            tvBtn[0].setText("الشكل: " + TvFrame.NAMES[tvS] + "  \u21BB");
        };
        final View.OnClickListener tvNext = v -> {
            int tvS = (prefs.getInt("mini_frame", TvFrame.DEFAULT) + 1) % TvFrame.COUNT;
            prefs.edit().putInt("mini_frame", tvS).apply();
            tvShow.run();
            applyMiniSize();
        };
        tvBtn[0] = button("", cChip, cText, 14, tvNext);
        secMini.addView(tvBtn[0], lp(MP, WC, 8));
        secMini.addView(tvPrev, lp(dp(240), dp(135), 8));
        tvPrev.setOnClickListener(tvNext);
        tvShow.run();
        secMini.addView(text("اضغط الزر أو المعاينة لتبديل الشكل: بدون إطار، تلفاز عصري رفيع، تلفاز قديم خشبي، تلفاز بهوائي، شاشة على حامل، إطار نيون. يُطبَّق فورًا على النافذة المفتوحة، وتبقى نسبة الفيديو 16:9 داخل الإطار.", 12, cSub, false), lp(WC, WC, 6));
        secMini.addView(button("استعادة الحجم والمكان الافتراضيين", cChip, cText, 13, v -> resetMini()),
                lp(MP, dp(44), 8));
        secMini.addView(text("اسحب النافذة لتحريكها، اقرص بإصبعين أو اسحب الزاوية لتغيير الحجم، "
                + "انقر عليها للتشغيل/الإيقاف، اضغط مطولًا لإخفاء الفيديو مع بقاء الصوت، \n"
                + "ولإظهاره مجددًا استخدم زر «إظهار الفيديو» في إشعار التشغيل، و\u2715 لإغلاق النافذة.", 12, cSub, false), lp(WC, WC, 8));

        addSwitch(secMini, "تشغيل أي فيديو أختاره مباشرة في النافذة المصغّرة (تشغيل سريع بدل فتح صفحة الفيديو)",
                prefs.getBoolean("mini_direct", false), (cb, on) -> {
                    prefs.edit().putBoolean("mini_direct", on).apply();
                    if (on && !Settings.canDrawOverlays(this)) {
                        toast("فعّل «السماح بالظهور فوق التطبيقات» ثم ارجع ليعمل التشغيل المباشر");
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    }
                });
        secMini.addView(text("عند التفعيل: النقر على أي فيديو في يوتيوب داخل التطبيق يشغّله فورًا في النافذة المصغّرة وتبقى أنت في الصفحة نفسها. "
                + "إن كانت النافذة تعمل أصلًا يتبدّل الفيديو داخلها بلا إعادة تحميل (أسرع)، وأول فيديو فقط يحتاج لحظة لتجهيز المشغّل.", 12, cSub, false), lp(WC, WC, 6));
        addSwitch(secMini, "إظهار فقاعة صغيرة بعد إخفاء الفيديو (للإظهار بضغطة مطولة)",
                prefs.getBoolean("bubble", false),
                (cb, on) -> prefs.edit().putBoolean("bubble", on).apply());

        addSwitch(secShare, "اسأل عن اسم العنصر عند مشاركة فيديو للقائمة",
                prefs.getBoolean("ask_name", true),
                (cb, on) -> prefs.edit().putBoolean("ask_name", on).apply());
        secShare.addView(text("عند مشاركة فيديو من يوتيوب", 13, cSub, false), lp(WC, WC, 16));
        shareChips = chips(secShare, new String[]{"ذكي", "للقائمة دائمًا", "استبدال دائمًا"}, i -> {
            prefs.edit().putInt("sharemode", i).apply();
            styleChips(shareChips, i);
        });
        secShare.addView(text("ذكي: يُضاف للقائمة إذا كان هناك فيديو يعمل الآن، وإذا كان متوقفًا مؤقتًا "
                + "أو معطّلًا يستبدل الفيديو الحالي.", 12, cSub, false), lp(WC, WC, 4));

        secLook.addView(text("المظهر", 13, cSub, false), lp(WC, WC, 16));
        themeChips = chips(secLook, new String[]{"تلقائي", "فاتح", "ليلي"}, i -> {
            if (prefs.getInt("theme", 0) == i) return;
            prefs.edit().putInt("theme", i).remove("bgcolor").apply();
            recreate();
        });
        secLook.addView(text("لون الخلفية — حرّك الدائرة لاختيار اللون، والشريط للسطوع", 13, cSub, false),
                lp(WC, WC, 16));

        final float[] hsv = new float[]{0f, 0f, 1f};
        int saved = prefs.getInt("bgcolor", 0);
        if (saved != 0) Color.colorToHSV(saved, hsv);
        final ColorWheel wheel = new ColorWheel(this);
        wheel.set(hsv[0], hsv[1], hsv[2]);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(dp(220), dp(220));
        wl.gravity = Gravity.CENTER_HORIZONTAL;
        wl.topMargin = dp(8);
        secLook.addView(wheel, wl);

        final SeekBar valSeek = new SeekBar(this);
        valSeek.setMax(95);
        valSeek.setProgress(Math.round(hsv[2] * 100f) - 5);
        valSeek.setProgressTintList(ColorStateList.valueOf(cAccent));
        valSeek.setThumbTintList(ColorStateList.valueOf(cAccent));
        valSeek.setProgressBackgroundTintList(ColorStateList.valueOf(cChip));
        secLook.addView(valSeek, lp(MP, WC, 8));

        final Runnable[] applyBg = new Runnable[1];
        wheel.listener = (h, sat, done) -> {
            hsv[0] = h;
            hsv[1] = sat;
            if (scroll != null) scroll.setBackgroundColor(Color.HSVToColor(hsv));
            if (done) applyBg[0].run();
        };
        valSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) return;
                hsv[2] = (p + 5) / 100f;
                wheel.setValue(hsv[2]);
                if (scroll != null) scroll.setBackgroundColor(Color.HSVToColor(hsv));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                applyBg[0].run();
            }
        });
        applyBg[0] = () -> {
            int col = Color.HSVToColor(hsv) | 0xFF000000;
            if (col == prefs.getInt("bgcolor", 0)) return;
            prefs.edit().putInt("bgcolor", col).apply();
            recreate();
        };
        secLook.addView(button("استعادة لون الخلفية الافتراضي", cChip, cText, 13, v -> {
            prefs.edit().remove("bgcolor").apply();
            recreate();
        }), lp(MP, dp(44), 8));

        LinearLayout sw = new LinearLayout(this);
        sw.setOrientation(LinearLayout.HORIZONTAL);
        sw.setGravity(Gravity.CENTER_VERTICAL);
        TextView swLabel = text("إظهار الوقت وشريط التقدم داخل التطبيق", 14, cText, false);
        sw.addView(swLabel, new LinearLayout.LayoutParams(0, WC, 1f));
        Switch swv = new Switch(this);
        colorSwitch(swv);
        swv.setChecked(prefs.getBoolean("showtime", false));
        swv.setOnCheckedChangeListener((cb, on) -> prefs.edit().putBoolean("showtime", on).apply());
        sw.addView(swv, new LinearLayout.LayoutParams(WC, WC));
        secLook.addView(sw, lp(MP, WC, 18));

        TextView foot = text("بدون إعلانات  \u2022  بدون تتبّع  \u2022  بدون مكتبات خارجية", 12, cSub, false);
        foot.setGravity(Gravity.CENTER);
        root.addView(foot, lp(MP, WC, 18));

        styleChips(themeChips, prefs.getInt("theme", 0));
        styleChips(shareChips, shareMode());
        styleChips(skipChips, indexOf(SKIPS, prefs.getInt("skip", 10), 1));
        styleChips(speedChips, indexOf(SPEEDS, prefs.getInt("speed", 100), 1));
        styleChips(sleepChips, 0);
        styleChips(endChips, prefs.getInt("endmode", 0));
        updateSkipLabels();

        setContentView(sv);

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        Compat.publishShareShortcut(this);
        handle(getIntent());
    }

    private void onPlayClicked() {
        String u = extract(input.getText().toString());
        if (u == null || !PlayerService.isPlayable(u)) {
            toast(rejectMsg(u));
            return;
        }
        String raw = startInput.getText().toString().trim();
        int st;
        if (raw.isEmpty()) {
            st = urlStart(u); // -1 = تلقائي (استئناف من آخر موضع إن وُجد)
        } else {
            st = parseTime(raw);
            if (st < 0) {
                toast("وقت البدء غير صالح");
                return;
            }
        }
        play(u, st);
    }

    private void onJumpClicked() {
        String raw = startInput.getText().toString().trim();
        int st = parseTime(raw);
        if (raw.isEmpty() || st < 0) {
            toast("اكتب وقتًا صالحًا أولًا");
            return;
        }
        if (!PlayerService.active) {
            toast("لا يوجد تشغيل حاليًا");
            return;
        }
        send(new Intent(this, PlayerService.class)
                .setAction(PlayerService.A_SEEK)
                .putExtra(PlayerService.EXTRA_START, st));
    }

    private void pasteLink() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip()) {
            ClipData d = cm.getPrimaryClip();
            if (d != null && d.getItemCount() > 0) {
                CharSequence t = d.getItemAt(0).coerceToText(this);
                if (t != null && t.length() > 0 && t.length() < 4096) {
                    input.setText(t);
                    return;
                }
            }
        }
        toast("الحافظة فارغة");
    }

    private void sendIfActive(String action) {
        if (PlayerService.active) {
            send(action);
        } else {
            toast("لا يوجد تشغيل حاليًا");
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Guard.onResume(this);
        h.post(refresh);
        if (pendingMini) {
            pendingMini = false;
            if (Settings.canDrawOverlays(this)) setMini(true);
        }
    }

    @Override
    protected void onPause() {
        Guard.onPause();
        h.removeCallbacks(refresh);
        super.onPause();
    }

    private void handle(Intent i) {
        if (i != null && UpdateService.A_INSTALL.equals(i.getAction())) {
            AppUpdater.install(this);
            return;
        }
        if (i == null) return;
        final boolean view = Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null;
        final String raw;
        if (view) raw = i.getDataString();
        else if (Intent.ACTION_SEND.equals(i.getAction())) raw = i.getStringExtra(Intent.EXTRA_TEXT);
        else return;
        String u = extract(raw);
        if (u == null || !PlayerService.isPlayable(u)) {
            if (view) {
                openElsewhere(i); // رابط لا نشغّله (قناة @ مثلًا): نسلّمه لتطبيق آخر بدل رفضه
                return;
            }
            if (u != null) toast(rejectMsg(u));
            return;
        }
        if (PlayerService.parseFbUrl(u) != null) {
            // فيسبوك: مشغّل وسيط فقط. تشغيل فوري بلا قائمة انتظار ولا أسماء ولا سجل
            play(u, 0);
            toast("بدأ تشغيل فيديو فيسبوك");
            finish();
            return;
        }
        int sm = shareMode();
        boolean toQueue = PlayerService.active
                && (sm == 1 || (sm == 0 && PlayerService.playingNow));
        if (toQueue) {
            List<String> l = readQueue();
            if (l.size() >= 50) {
                toast("القائمة ممتلئة (50)");
                finish();
                return;
            }
            String sn = shareName(raw, u);
            if (prefs.getBoolean("ask_name", true)) {
                askNameThenAdd(u, sn);
                return;
            }
            l.add(entry(u, sn));
            writeQueue(l);
            toast("أُضيف إلى قائمة الانتظار (" + l.size() + ")");
            finish();
            return;
        }
        play(u, urlStart(u));
        toast("بدأ التشغيل في الخلفية");
        finish();
    }

    /** يسلّم رابط https لا يدعمه التطبيق إلى متصفح/يوتيوب الأصلي (مع استبعاد نفسه). */
    private void openElsewhere(Intent src) {
        try {
            Uri d = src.getData();
            if (d == null || !"https".equalsIgnoreCase(d.getScheme())) {
                finish();
                return;
            }
            Intent ch = Intent.createChooser(new Intent(Intent.ACTION_VIEW, d), "فتح الرابط باستخدام");
            ch.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                    new android.content.ComponentName[]{new android.content.ComponentName(this, MainActivity.class)});
            startActivity(ch);
        } catch (Exception e) {
            toast("تعذّر فتح الرابط");
        }
        finish();
    }

    /** يفتح شاشة «الفتح افتراضيًا» ليفعّل المستخدم روابط يوتيوب لهذا التطبيق (أندرويد 12+). */
    private void openByDefault() {
        try {
            Uri pkg = Uri.parse("package:" + getPackageName());
            startActivity(new Intent(Build.VERSION.SDK_INT >= 31
                    ? Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS
                    : Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg));
        } catch (Exception e) {
            toast("افتح: إعدادات التطبيق ← الفتح افتراضيًا");
        }
    }

    /** نافذة صغيرة لكتابة اسم العنصر قبل إضافته لقائمة الانتظار (عند المشاركة). */
    private void askNameThenAdd(final String url, String suggested) {
        final EditText e = field("اسم العنصر (اختياري)");
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setText(suggested == null ? "" : suggested);
        e.setSelection(e.getText().length());
        // نافذة الحوار فاتحة دائمًا، فنثبّت ألوان الحقل لتبقى مقروءة في الوضع الليلي
        e.setTextColor(0xFF14171C);
        e.setHintTextColor(0xFF777777);
        e.setBackground(round(0xFFE8EBF0, 14));
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(this)
                .setTitle("إضافة إلى قائمة الانتظار")
                .setView(box)
                .setPositiveButton("إضافة", (dlg, w) -> {
                    List<String> l = readQueue();
                    if (l.size() < 50) {
                        l.add(entry(url, e.getText().toString().trim()));
                        writeQueue(l);
                        toast("أُضيف إلى قائمة الانتظار (" + l.size() + ")");
                    }
                })
                .setNegativeButton("إلغاء", null)
                .create();
        d.setOnDismissListener(x -> finish());
        d.getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
    }

    // 0 = ذكي، 1 = للقائمة دائمًا، 2 = استبدال دائمًا (مع ترحيل الإعداد القديم)
    private int shareMode() {
        if (prefs.contains("sharemode")) return Math.max(0, Math.min(2, prefs.getInt("sharemode", 0)));
        if (prefs.contains("share_queue") && !prefs.getBoolean("share_queue", true)) return 2;
        return 0;
    }

    private void play(String url, int start) {
        if (!PlayerService.isPlayable(url)) {
            toast(rejectMsg(url));
            return;
        }
        Intent i = new Intent(this, PlayerService.class)
                .setAction(PlayerService.A_PLAY)
                .putExtra(PlayerService.EXTRA_URL, url)
                .putExtra(PlayerService.EXTRA_START, start);
        Compat.startFg(this, i);
    }

    private void send(String action) {
        startService(new Intent(this, PlayerService.class).setAction(action));
    }

    private void send(Intent i) {
        startService(i);
    }

    private String rejectMsg(String u) {
        if (u != null && PlayerService.isUnresolvedChannel(u)) {
            return "رابط القناة بصيغة @ غير مدعوم. افتح القناة ← «التشغيل الكامل» وانسخ رابط قائمة التشغيل، أو استخدم رابط /channel/UC…";
        }
        return "الرابط غير صالح (يُقبل رابط يوتيوب، أو رابط فيديو عام من فيسبوك)";
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private static String extract(String text) {
        if (text == null) return null;
        Matcher m = URL.matcher(text);
        if (!m.find()) return null;
        String u = m.group();
        while (!u.isEmpty() && ".,;)]}>\"'".indexOf(u.charAt(u.length() - 1)) >= 0) {
            u = u.substring(0, u.length() - 1);
        }
        return u.length() > 2048 ? null : u;
    }

    // يلتقط ?t=90 أو &start=90 أو t=1m30s أو t=1h2m3s من الرابط (-1 إن لم يوجد)
    private static int urlStart(String url) {
        Matcher m = T_PARAM.matcher(url);
        if (m.find()) return ytTime(m.group(1));
        return -1;
    }

    /** يحوّل 90 أو 1m30s أو 1h2m3s إلى ثوانٍ، و-1 إن كانت الصيغة غير صالحة. */
    static int ytTime(String t) {
        if (t == null || t.isEmpty() || t.length() > 12) return -1;
        try {
            if (t.matches("\\d{1,7}")) return Integer.parseInt(t);
            Matcher m = Pattern.compile("(?i)^(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s)?$").matcher(t);
            if (!m.matches()) return -1;
            int h = m.group(1) == null ? 0 : Integer.parseInt(m.group(1));
            int mi = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            int se = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
            return h * 3600 + mi * 60 + se;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // يقبل: 90 أو 2:45 أو 2.45 أو 2و45 أو 1:02:03 (وأرقامًا عربية)، ويعيد -1 إن كان غير صالح
    private static int parseTime(String s) {
        if (s == null) return 0;
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c >= '\u0660' && c <= '\u0669') c = (char) ('0' + (c - '\u0660'));
            else if (c >= '\u06F0' && c <= '\u06F9') c = (char) ('0' + (c - '\u06F0'));
            sb.append(c);
        }
        s = sb.toString().trim();
        if (s.isEmpty()) return 0;
        try {
            int t = 0;
            for (String part : s.split("[:.,\u060C\u0648\\s]+")) {
                if (part.isEmpty()) continue;
                int v = Integer.parseInt(part);
                if (v < 0) return -1;
                t = t * 60 + v;
            }
            return t;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
