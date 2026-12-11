package com.example.ytbg;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

/**
 * المكتبة: اشتراكات محلية (بدون تسجيل دخول) مع أحدث فيديوهات كل قناة عبر خلاصة RSS العامة من يوتيوب،
 * وسجل التشغيل. كل البيانات مخزنة على الجهاز فقط.
 */
public class LibraryActivity extends Activity {

    static final int MAX_SUBS = 60;
    private static final Pattern CH_ID = Pattern.compile("^UC[A-Za-z0-9_-]{22}$");

    // ---------- تخزين الاشتراكات (يستخدمه BrowserActivity أيضًا) ----------
    static List<String[]> readSubs(SharedPreferences p) {
        List<String[]> l = new ArrayList<>();
        for (String e : p.getString("subs", "").split("\n")) {
            if (e.length() > 25 && e.charAt(24) == '\t') {
                String id = e.substring(0, 24);
                if (CH_ID.matcher(id).matches()) l.add(new String[]{id, e.substring(25)});
            }
        }
        return l;
    }

    static void writeSubs(SharedPreferences p, List<String[]> l) {
        StringBuilder sb = new StringBuilder();
        for (String[] c : l) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(c[0]).append('\t').append(c[1]);
        }
        p.edit().putString("subs", sb.toString()).apply();
    }

    /** 1 = أُضيفت، 0 = موجودة مسبقًا، -1 = القائمة ممتلئة، -2 = معرّف غير صالح */
    static int addSub(SharedPreferences p, String id, String name) {
        if (id == null || !CH_ID.matcher(id).matches()) return -2;
        List<String[]> l = readSubs(p);
        for (String[] c : l) if (c[0].equals(id)) return 0;
        if (l.size() >= MAX_SUBS) return -1;
        String nm = name == null ? "" : name.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        if (nm.length() > 80) nm = nm.substring(0, 80);
        if (nm.isEmpty()) nm = id;
        l.add(new String[]{id, nm});
        writeSubs(p, l);
        return 1;
    }

    // ---------- الواجهة ----------
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private SharedPreferences prefs;
    private LinearLayout box;
    private TextView tabSubs, tabHist;
    private int tab = 1; // السجل أولًا
    private boolean selMode = false;
    private final java.util.LinkedHashSet<String> sel = new java.util.LinkedHashSet<>();
    private final List<String> histIds = new ArrayList<>();
    private final List<String> subIds = new ArrayList<>();
    private LinearLayout selBar;
    private int fg, sub, card, bar;
    private final int red = 0xFFE5384D;
    private volatile int feedGen = 0;
    private boolean feedLoading = false;
    private List<String[]> feed = null; // {videoId, title, channel, date}

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private TextView label(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp * FontPrefs.uiScale(this));
        v.setTextColor(color);
        v.setTypeface(FontPrefs.face(this, bold));
        return v;
    }

    private TextView iconBtn(String t, int color, View.OnClickListener l) {
        TextView v = label(t, 20, color, false);
        v.setGravity(Gravity.CENTER);
        v.setClickable(true);
        v.setOnClickListener(l);
        return v;
    }

    private TextView chip(String t, boolean on, View.OnClickListener l) {
        TextView v = label(t, 14, on ? Color.WHITE : fg, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(round(on ? red : card, 20));
        v.setClickable(true);
        v.setOnClickListener(l);
        return v;
    }

    private LinearLayout.LayoutParams gap() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(8);
        return p;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Guard.onResume(this);
    }

    @Override
    protected void onPause() {
        Guard.onPause();
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int req, int res, Intent data) {
        if (Guard.handleResult(this, req, res)) return;
        super.onActivityResult(req, res, data);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Compat.routeBack(this);
        Guard.applySecure(this);
        prefs = getSharedPreferences(PlayerService.PREFS, MODE_PRIVATE);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bar = dark ? 0xFF121212 : 0xFFFFFFFF;
        fg = dark ? 0xFFF1F1F1 : 0xFF0F0F0F;
        sub = dark ? 0xFFAAAAAA : 0xFF606060;
        card = dark ? 0xFF262626 : 0xFFF2F2F2;
        tab = getIntent().getIntExtra("tab", 1) == 0 ? 0 : 1;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(bar);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), 0, dp(6), 0);
        TextView title = label("المكتبة", 18, red, true);
        title.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        top.addView(iconBtn("\u2B07", fg, v -> startActivity(new Intent(this, OfflineActivity.class))),
                new LinearLayout.LayoutParams(dp(44), dp(48)));
        top.addView(iconBtn("\u2715", fg, v -> finish()), new LinearLayout.LayoutParams(dp(44), dp(48)));
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(12), 0, dp(12), dp(6));
        tabHist = chip("السجل", tab == 1, v -> setTab(1));
        tabSubs = chip("الاشتراكات", tab == 0, v -> setTab(0));
        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(0, dp(40), 1f);
        t1.leftMargin = dp(6);
        LinearLayout.LayoutParams t2 = new LinearLayout.LayoutParams(0, dp(40), 1f);
        t2.rightMargin = dp(6);
        tabs.addView(tabHist, t1);
        tabs.addView(tabSubs, t2);
        root.addView(tabs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        selBar = new LinearLayout(this);
        selBar.setOrientation(LinearLayout.VERTICAL);
        selBar.setPadding(dp(12), dp(2), dp(12), dp(6));
        selBar.setVisibility(View.GONE);
        root.addView(selBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView sv = new ScrollView(this);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(4), dp(12), dp(20));
        sv.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        render();
    }

    private void setTab(int t) {
        tab = t;
        selMode = false;
        sel.clear();
        tabSubs.setBackground(round(t == 0 ? red : card, 20));
        tabSubs.setTextColor(t == 0 ? Color.WHITE : fg);
        tabHist.setBackground(round(t == 1 ? red : card, 20));
        tabHist.setTextColor(t == 1 ? Color.WHITE : fg);
        render();
    }

    private void render() {
        box.removeAllViews();
        final boolean th = prefs.getBoolean("thumbs", true);
        box.addView(chip(th ? "العرض: صور مصغرة" : "العرض: عادي", false, v -> {
            prefs.edit().putBoolean("thumbs", !th).apply();
            render();
        }), new LinearLayout.LayoutParams(dp(190), dp(36)));
        if (tab == 0) renderSubs(); else renderHistory();
        updateSelBar();
    }

    private View row(String title, String subtitle, View.OnClickListener open,
                     View.OnClickListener play, View.OnClickListener del) {
        return row(title, subtitle, open, play, del, true);
    }

    private View row(String title, String subtitle, View.OnClickListener open,
                     View.OnClickListener play, View.OnClickListener del, boolean avatar) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(8), dp(6), dp(8));
        r.setBackground(round(card, 16));
        // صورة رمزية دائرية بأول حرف من اسم القناة
        String ini = title == null || title.trim().isEmpty() ? "?" : title.trim().substring(0, title.trim().offsetByCodePoints(0, 1)).toUpperCase(Locale.getDefault());
        TextView av = label(ini, 18, Color.WHITE, true);
        av.setGravity(Gravity.CENTER);
        GradientDrawable ag = new GradientDrawable();
        ag.setShape(GradientDrawable.OVAL);
        ag.setColor(red);
        av.setBackground(ag);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(44), dp(44));
        alp.setMarginEnd(dp(12));
        if (avatar) r.addView(av, alp);
        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView t = label(title, 14, fg, true);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView st = label(subtitle, 12, sub, false);
            st.setSingleLine(true);
            st.setEllipsize(TextUtils.TruncateAt.END);
            txt.addView(st);
        }
        txt.setClickable(true);
        txt.setOnClickListener(open);
        r.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (play != null) {
            r.addView(iconBtn("\u25B6", red, play), new LinearLayout.LayoutParams(dp(44), dp(44)));
        }
        if (del != null) {
            r.addView(iconBtn("\u2715", sub, del), new LinearLayout.LayoutParams(dp(40), dp(44)));
        }
        return r;
    }

    // ---------- صور مصغرة ----------
    private static final Pattern VID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final android.util.LruCache<String, Bitmap> THUMBS =
            new android.util.LruCache<String, Bitmap>(Math.max(2 * 1024 * 1024,
                    (int) (Runtime.getRuntime().maxMemory() / 16))) {
                @Override
                protected int sizeOf(String k, Bitmap b) {
                    return b.getByteCount();
                }
            };
    private final ExecutorService imgPool = Executors.newFixedThreadPool(3);

    private void loadThumb(final ImageView iv, final String id) {
        if (!VID.matcher(id).matches()) return;
        iv.setTag(id);
        Bitmap c = THUMBS.get(id);
        if (c != null) {
            iv.setImageBitmap(c);
            return;
        }
        try {
            imgPool.execute(() -> {
                final Bitmap b = readThumb(id);
                if (b == null) return;
                THUMBS.put(id, b);
                h.post(() -> {
                    if (!isFinishing() && id.equals(iv.getTag())) iv.setImageBitmap(b);
                });
            });
        } catch (Exception ignored) {
        }
    }

    /** يقرأ الصورة من كاش القرص أو يحمّلها (https من i.ytimg.com فقط، حد 600KB) ثم يخزّنها. */
    private Bitmap readThumb(String id) {
        File dir = new File(getCacheDir(), "thumbs");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = new File(dir, id + ".jpg");
        if (f.length() > 0) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) return b;
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://i.ytimg.com/vi/" + id + "/mqdefault.jpg").openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[8192];
                int n;
                long tot = 0;
                while ((n = in.read(buf)) > 0) {
                    tot += n;
                    if (tot > 600000) throw new IOException("too big");
                    out.write(buf, 0, n);
                }
            }
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b == null) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            } else {
                pruneThumbs(dir);
            }
            return b;
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void pruneThumbs(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= 300) return;
        java.util.Arrays.sort(fs, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < fs.length - 200; i++) {
            //noinspection ResultOfMethodCallIgnored
            fs[i].delete();
        }
    }

    /** بطاقة فيديو عصرية: صورة مصغرة مستديرة + عنوان + تفاصيل، زر 🎧 فوق الصورة للتشغيل في الخلفية. */
    private View videoRow(String id, String title, String meta1, String meta2, String stop,
                          View.OnClickListener open, View.OnClickListener play, View.OnClickListener del) {
        if (!prefs.getBoolean("thumbs", true)) {
            // الوضع العادي: قائمة نصية بدون صور
            StringBuilder sb = new StringBuilder();
            for (String m : new String[]{meta1, meta2, stop}) {
                if (m == null || m.isEmpty()) continue;
                if (sb.length() > 0) sb.append("  \u2022  ");
                sb.append(m);
            }
            return row(title, sb.toString(), open, play, del, false);
        }
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(8), dp(8), dp(4), dp(8));
        r.setBackground(round(card, 16));

        FrameLayout th = new FrameLayout(this);
        th.setClipToOutline(true);
        th.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
            }
        });
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(0x33888888);
        th.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        th.setClickable(true);
        th.setOnClickListener(open);
        if (play != null) {
            TextView hp = label("\uD83C\uDFA7", 13, Color.WHITE, false);
            hp.setGravity(Gravity.CENTER);
            GradientDrawable og = new GradientDrawable();
            og.setShape(GradientDrawable.OVAL);
            og.setColor(0xB3000000);
            hp.setBackground(og);
            hp.setClickable(true);
            hp.setOnClickListener(play);
            FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(dp(32), dp(32),
                    Gravity.BOTTOM | Gravity.END);
            hl.setMargins(dp(4), dp(4), dp(4), dp(4));
            th.addView(hp, hl);
        }
        r.addView(th, new LinearLayout.LayoutParams(dp(124), dp(70)));
        loadThumb(iv, id);

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView t = label(title, 14, fg, true);
        t.setMaxLines(3);
        t.setEllipsize(TextUtils.TruncateAt.END);
        txt.addView(t);
        if (meta1 != null && !meta1.isEmpty()) {
            TextView m = label(meta1, 12, sub, false);
            m.setSingleLine(true);
            m.setEllipsize(TextUtils.TruncateAt.END);
            txt.addView(m);
        }
        if (meta2 != null && !meta2.isEmpty()) {
            TextView m = label(meta2, 11, sub, false);
            m.setSingleLine(true);
            txt.addView(m);
        }
        if (stop != null && !stop.isEmpty()) {
            TextView m = label("\u23F1 " + stop, 11, red, true);
            m.setSingleLine(true);
            txt.addView(m);
        }
        txt.setClickable(true);
        txt.setOnClickListener(open);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(dp(10));
        tl.setMarginEnd(dp(4));
        r.addView(txt, tl);
        if (del != null) {
            r.addView(iconBtn("\u2715", sub, del), new LinearLayout.LayoutParams(dp(36), dp(44)));
        }
        return r;
    }

    private void note(String s) {
        TextView t = label(s, 13, sub, false);
        t.setPadding(dp(4), dp(10), dp(4), dp(4));
        box.addView(t);
    }

    private void heading(String s) {
        TextView t = label(s, 15, fg, true);
        t.setPadding(dp(4), dp(14), dp(4), dp(2));
        box.addView(t);
    }

    // ---------- الاشتراكات ----------
    private void renderSubs() {
        final List<String[]> subs = readSubs(prefs);
        subIds.clear();
        for (String[] c : subs) subIds.add(c[0]);
        heading("قنواتك (" + subs.size() + ")");
        if (!selMode) {
            box.addView(chip("\uFF0B إضافة قناة", true, v -> addSubDialog()),
                    new LinearLayout.LayoutParams(dp(150), dp(38)));
        }
        if (subs.isEmpty()) {
            note("لا توجد اشتراكات بعد. افتح قناة في يوتيوب ثم اضغط ☆ واختر «اشترك محليًا بهذه القناة». "
                    + "الاشتراك هنا محفوظ على جهازك فقط ولا يرتبط بحسابك في يوتيوب.");
            return;
        }
        if (!selMode) {
            LinearLayout hb = new LinearLayout(this);
            hb.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(dp(120), dp(38));
            b1.setMarginEnd(dp(8));
            b1.topMargin = dp(8);
            hb.addView(chip("تحديد", false, v -> {
                selMode = true;
                sel.clear();
                render();
            }), b1);
            LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(dp(120), dp(38));
            b2.topMargin = dp(8);
            hb.addView(chip("حذف الكل", false, v ->
                    new android.app.AlertDialog.Builder(this).setTitle("حذف الاشتراكات")
                            .setMessage("حذف كل القنوات (" + subs.size() + ")؟ السجل ومواضع التوقف المحفوظة لن يتأثرا.")
                            .setPositiveButton("حذف", (d, w) -> {
                                prefs.edit().remove("subs").apply();
                                invalidateFeed();
                                render();
                            }).setNegativeButton("إلغاء", null).show()), b2);
            box.addView(hb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        for (final String[] c : subs) {
            if (selMode) {   // وضع التحديد: مربع اختيار بدل أزرار التشغيل والحذف
                final String id = c[0];
                final TextView ck = check(sel.contains(id));
                final View.OnClickListener tgl = v -> {
                    if (!sel.remove(id)) sel.add(id);
                    setCheck(ck, sel.contains(id));
                    updateSelBar();
                };
                View r = row(c[1], "", tgl, null, null);
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(26), dp(26));
                cl.setMarginStart(dp(4));
                cl.setMarginEnd(dp(8));
                ((LinearLayout) r).addView(ck, 0, cl);
                r.setOnClickListener(tgl);
                box.addView(r, gap());
                continue;
            }
            box.addView(row(c[1], "اضغط ▶ لتشغيل كل فيديوهاتها في الخلفية",
                    v -> openUrl("https://m.youtube.com/channel/" + c[0]),
                    v -> playBg("https://www.youtube.com/channel/" + c[0]),
                    v -> {
                        List<String[]> l = readSubs(prefs);
                        for (int i = 0; i < l.size(); i++) {
                            if (l.get(i)[0].equals(c[0])) {
                                l.remove(i);
                                break;
                            }
                        }
                        writeSubs(prefs, l);
                        invalidateFeed();
                        render();
                    }), gap());
        }
        if (selMode) return;   // أثناء التحديد لا نعرض أحدث الفيديوهات
        heading("أحدث الفيديوهات");
        TextView refresh = chip("تحديث", false, v -> {
            feed = null;
            feedLoading = false;
            render();
        });
        box.addView(refresh, new LinearLayout.LayoutParams(dp(110), dp(38)));
        box.addView(chip("مسح مواضع التوقف", false, v ->
                new android.app.AlertDialog.Builder(this).setTitle("مواضع التوقف")
                        .setMessage("حذف مواضع التوقف المحفوظة لكل الفيديوهات؟ (السجل لن يتأثر)")
                        .setPositiveButton("حذف", (d, w) -> {
                            prefs.edit().remove("positions").apply();
                            render();
                        }).setNegativeButton("إلغاء", null).show()),
                new LinearLayout.LayoutParams(dp(170), dp(38)));
        if (feed == null && !feedLoading) startFeed(subs);
        if (feedLoading) {
            note("جارٍ التحميل…");
        } else if (feed != null && feed.isEmpty()) {
            note("تعذّر جلب الفيديوهات. تحقق من الاتصال ثم اضغط تحديث.");
        } else if (feed != null) {
            for (final String[] f : feed) {
                int rp = PlayerService.resumeFor(prefs, f[0]);
                String date = f[3].length() >= 10 ? f[3].substring(0, 10) : f[3];
                box.addView(videoRow(f[0], f[1], f[2], date,
                        rp >= 10 ? "توقفت عند " + mmss(rp) : "",
                        v -> openUrl("https://m.youtube.com/watch?v=" + f[0]),
                        v -> playBg("https://youtu.be/" + f[0]),
                        rp >= 10 ? (View.OnClickListener) v -> {
                            PlayerService.putPos(prefs, f[0], 0);
                            Toast.makeText(this, "حُذف موضع التوقف لهذا الفيديو", Toast.LENGTH_SHORT).show();
                            render();
                        } : null), gap());
            }
        }
    }

    /** يُبطل الخلاصة الحالية وأي تحميل جارٍ (حتى لا تعود فيديوهات قناة محذوفة). */
    private void invalidateFeed() {
        feed = null;
        feedLoading = false;
        feedGen++;
    }

    private void startFeed(final List<String[]> subs) {
        feedLoading = true;
        final int gen = ++feedGen;
        new Thread(() -> {
            List<Callable<List<String[]>>> tasks = new ArrayList<>();
            for (final String[] c : subs) tasks.add(() -> fetch(c[0], c[1]));
            List<String[]> all = new ArrayList<>();
            try {
                for (Future<List<String[]>> f : pool.invokeAll(tasks)) {
                    try {
                        all.addAll(f.get());
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
            Collections.sort(all, (a, b2) -> b2[3].compareTo(a[3])); // الأحدث أولًا (تاريخ ISO)
            List<String[]> cut = all.size() > 60 ? new ArrayList<>(all.subList(0, 60)) : all;
            final List<String[]> top = prefs.getBoolean("hide_shorts", true) ? dropShorts(cut) : cut;
            h.post(() -> {
                if (gen != feedGen || isFinishing()) return;
                feed = top;
                feedLoading = false;
                if (tab == 0) render();
            });
        }).start();
    }

    /** يحذف فيديوهات Shorts من الخلاصة. نتيجة الفحص تُخزَّن محليًا حتى لا يتكرر الطلب. */
    private List<String[]> dropShorts(List<String[]> items) {
        final Map<String, Boolean> cache = new LinkedHashMap<>();
        for (String e : prefs.getString("short_cache", "").split("\n")) {
            int k = e.indexOf('=');
            if (k == 11 && e.length() == 13) cache.put(e.substring(0, 11), e.charAt(12) == '1');
        }
        final List<String> need = new ArrayList<>();
        for (String[] f : items) {
            if ("1".equals(f[4])) cache.put(f[0], true);
            else if (!cache.containsKey(f[0]) && !need.contains(f[0])) need.add(f[0]);
        }
        if (!need.isEmpty()) {
            List<Callable<String[]>> tasks = new ArrayList<>();
            for (final String id : need) tasks.add(() -> checkShort(id));
            try {
                for (Future<String[]> fu : pool.invokeAll(tasks)) {
                    try {
                        String[] r = fu.get();
                        if (r != null) cache.put(r[0], "1".equals(r[1]));
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
            StringBuilder sb = new StringBuilder();
            int skip = Math.max(0, cache.size() - 800); // نحتفظ بآخر 800 نتيجة فقط
            int i = 0;
            for (Map.Entry<String, Boolean> en : cache.entrySet()) {
                if (i++ < skip) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(en.getKey()).append('=').append(en.getValue() ? '1' : '0');
            }
            prefs.edit().putString("short_cache", sb.toString()).apply();
        }
        List<String[]> out = new ArrayList<>();
        for (String[] f : items) {
            Boolean sh = cache.get(f[0]);
            if (sh == null || !sh) out.add(f);
        }
        return out;
    }

    /** رابط /shorts/ يُفتح مباشرة (200) للـShorts ويُحوَّل (3xx) لباقي الفيديوهات. أي فشل = ليس Short. */
    private String[] checkShort(String id) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://www.youtube.com/shorts/" + id).openConnection();
            c.setRequestMethod("HEAD");
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            int code = c.getResponseCode();
            if (code == 200) return new String[]{id, "1"};
            if (code >= 300 && code < 400) return new String[]{id, "0"};
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        return null;
    }

    /** خلاصة RSS العامة للقناة (HTTPS فقط، بدون تسجيل دخول). */
    static List<String[]> fetch(String channelId, String name) {
        List<String[]> out = new ArrayList<>();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://www.youtube.com/feeds/videos.xml?channel_id="
                    + channelId).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) return out;
            InputStream in = c.getInputStream();
            XmlPullParser p = XmlPullParserFactory.newInstance().newPullParser();
            p.setInput(in, null);
            boolean inEntry = false;
            String vid = null, ttl = null, pub = null;
            boolean shortLink = false;
            int ev;
            while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String n = p.getName();
                    if (n.equals("entry")) {
                        inEntry = true;
                        vid = null;
                        ttl = null;
                        pub = null;
                        shortLink = false;
                    } else if (inEntry) {
                        if (n.equals("link")) {
                            String href = p.getAttributeValue(null, "href");
                            if (href != null && href.contains("/shorts/")) shortLink = true;
                        } else if (n.equals("yt:videoId")) vid = p.nextText();
                        else if (n.equals("title") && ttl == null) ttl = p.nextText();
                        else if (n.equals("published")) pub = p.nextText();
                    }
                } else if (ev == XmlPullParser.END_TAG && p.getName().equals("entry")) {
                    inEntry = false;
                    if (vid != null && ttl != null
                            && PlayerService.parseVideoId("https://youtu.be/" + vid) != null
                            && out.size() < 8) {
                        out.add(new String[]{vid, ttl, name, pub == null ? "" : pub, shortLink ? "1" : "0"});
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        return out;
    }

    // ---------- السجل ----------
    

    /** يسجّل أي فيديو تم فتحه (الأحدث أولًا، بدون تكرار). */
    static void logHistory(SharedPreferences p, String id, String ttl) {
        String clean = (ttl == null ? "" : ttl).replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        if (clean.isEmpty()) {
            for (String e : p.getString("history", "").split("\n")) {
                String[] x = e.split("\t", 3);
                if (x.length == 3 && x[0].equals(id)) clean = x[2];
            }
        }
        if (clean.isEmpty()) clean = id;
        StringBuilder sb = new StringBuilder(id).append('\t')
                .append(System.currentTimeMillis()).append('\t').append(clean);
        int n = 1;
        int cap = Math.max(10, p.getInt("max_hist", 200));
        for (String e : p.getString("history", "").split("\n")) {
            if (e.isEmpty() || e.startsWith(id + "\t")) continue;
            if (n++ >= cap) break;
            sb.append('\n').append(e);
        }
        p.edit().putString("history", sb.toString()).apply();
    }

    private static String mmss(int sec) {
        int h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s) : String.format(Locale.US, "%d:%02d", m, s);
    }

    private void renderHistory() {
        final String raw = prefs.getString("history", "");
        List<String[]> items = new ArrayList<>();
        for (String e : raw.split("\n")) {
            String[] x = e.split("\t", 3);
            if (x.length == 3 && PlayerService.parseVideoId("https://youtu.be/" + x[0]) != null) items.add(x);
        }
        histIds.clear();
        for (String[] x : items) histIds.add(x[0]);
        heading("سجل التشغيل (" + items.size() + ")");
        if (items.isEmpty()) {
            note("لا يوجد سجل بعد. يُسجَّل هنا كل فيديو تفتحه (حتى لو لم تشغّله في الخلفية)، ويبقى على جهازك فقط.");
            return;
        }
        if (!selMode) {
            LinearLayout hb = new LinearLayout(this);
            hb.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(dp(120), dp(38));
            b1.setMarginEnd(dp(8));
            hb.addView(chip("تحديد", false, v -> {
                selMode = true;
                sel.clear();
                render();
            }), b1);
            hb.addView(chip("حذف الكل", false, v ->
                    new android.app.AlertDialog.Builder(this).setTitle("حذف السجل")
                            .setMessage("حذف كل السجل؟ (مواضع التوقف المحفوظة في الاشتراكات لن تتأثر)")
                            .setPositiveButton("حذف", (d, w) -> {
                                prefs.edit().remove("history").apply();
                                render();
                            }).setNegativeButton("إلغاء", null).show()),
                    new LinearLayout.LayoutParams(dp(120), dp(38)));
            box.addView(hb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        for (final String[] x : items) {
            String when = "";
            try {
                when = fmt.format(new Date(Long.parseLong(x[1])));
            } catch (Exception ignored) {
            }
            int rp = PlayerService.resumeFor(prefs, x[0]);
            if (selMode) {
                final String id = x[0];
                final TextView ck = check(sel.contains(id));
                final View.OnClickListener tgl = v -> {
                    if (!sel.remove(id)) sel.add(id);
                    setCheck(ck, sel.contains(id));
                    updateSelBar();
                };
                View r = videoRow(id, x[2], when, "", rp >= 10 ? "توقفت عند " + mmss(rp) : "", tgl, null, null);
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(26), dp(26));
                cl.setMarginStart(dp(4));
                cl.setMarginEnd(dp(8));
                ((LinearLayout) r).addView(ck, 0, cl);
                r.setOnClickListener(tgl);
                box.addView(r, gap());
                continue;
            }
            box.addView(videoRow(x[0], x[2], when, "", rp >= 10 ? "توقفت عند " + mmss(rp) : "",
                    v -> openUrl("https://m.youtube.com/watch?v=" + x[0]),
                    v -> playBg("https://youtu.be/" + x[0]),
                    v -> {
                        StringBuilder sb = new StringBuilder();
                        for (String e : prefs.getString("history", "").split("\n")) {
                            if (e.isEmpty() || e.startsWith(x[0] + "\t")) continue;
                            if (sb.length() > 0) sb.append('\n');
                            sb.append(e);
                        }
                        prefs.edit().putString("history", sb.toString()).apply();
                        render();
                    }), gap());
        }
    }

    // ---------- إضافة اشتراك يدويًا ----------
    private void addSubDialog() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setHint("رابط القناة أو @الاسم أو المعرّف UC…");
        et.setSingleLine(true);
        et.setTextColor(fg);
        et.setHintTextColor(sub);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(et, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle("إضافة اشتراك محلي")
                .setView(wrap)
                .setPositiveButton("إضافة", (d, w) -> resolveAndAdd(et.getText().toString()))
                .setNegativeButton("إلغاء", null)
                .setNeutralButton("لصق", null)
                .create();
        dlg.show();
        dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            try {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                    if (t != null) et.setText(t.toString().trim());
                }
            } catch (Exception ignored) {
            }
        });
    }

    private void resolveAndAdd(String raw) {
        final String in = raw == null ? "" : raw.trim();
        if (in.isEmpty() || in.length() > 300) return;
        Toast.makeText(this, "جارٍ البحث عن القناة…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final String[] r = resolveChannel(in);
            h.post(() -> {
                if (isFinishing()) return;
                if (r == null) {
                    Toast.makeText(this, "تعذّر تحديد القناة. جرّب رابط القناة أو @الاسم", Toast.LENGTH_LONG).show();
                    return;
                }
                int res = addSub(prefs, r[0], r[1]);
                Toast.makeText(this, res == 1 ? "تمت إضافة القناة إلى الاشتراكات"
                        : res == 0 ? "القناة مشتركة مسبقًا"
                        : res == -1 ? "قائمة الاشتراكات ممتلئة (" + MAX_SUBS + ")" : "تعذّر تحديد القناة",
                        Toast.LENGTH_SHORT).show();
                feed = null;
                feedLoading = false;
                render();
            });
        }).start();
    }

    /** يقبل: رابط /channel/UC…، رابط أو نص @اسم، أو المعرّف UC… مباشرة. */
    private String[] resolveChannel(String in) {
        String id = null, name = null;
        java.util.regex.Matcher m = Pattern.compile("UC[A-Za-z0-9_-]{22}").matcher(in);
        if (m.find()) id = m.group();
        if (id == null) {
            String handle = null;
            java.util.regex.Matcher hm = Pattern.compile("@([\\p{L}\\p{N}_.%-]{1,60})").matcher(in);
            if (hm.find()) handle = hm.group(1);
            else if (in.matches("[\\p{L}\\p{N}_.%-]{1,60}")) handle = in;
            if (handle == null) return null;
            String html = httpGet("https://www.youtube.com/@" + android.net.Uri.encode(handle, "%._-"), 1500000);
            if (html != null) {
                String[] pats = {"channel_id=(UC[A-Za-z0-9_-]{22})",
                        "\"(?:channelId|externalId)\":\"(UC[A-Za-z0-9_-]{22})\"",
                        "/channel/(UC[A-Za-z0-9_-]{22})"};
                for (String pt : pats) {
                    java.util.regex.Matcher cm = Pattern.compile(pt).matcher(html);
                    if (cm.find()) {
                        id = cm.group(1);
                        break;
                    }
                }
                java.util.regex.Matcher nm = Pattern.compile("<meta property=\"og:title\" content=\"([^\"]*)\"").matcher(html);
                if (nm.find()) name = android.text.Html.fromHtml(nm.group(1)).toString().trim();
            }
        }
        if (id == null) return null;
        if (name == null || name.isEmpty()) {
            String feedXml = httpGet("https://www.youtube.com/feeds/videos.xml?channel_id=" + id, 300000);
            if (feedXml != null) {
                java.util.regex.Matcher tm = Pattern.compile("<title>([^<]*)</title>").matcher(feedXml);
                if (tm.find()) name = android.text.Html.fromHtml(tm.group(1)).toString().trim();
            }
        }
        return new String[]{id, name == null ? "" : name};
    }

    /** طلب GET بـHTTPS لنطاق يوتيوب فقط، بحد أقصى للحجم. */
    private String httpGet(String u, int max) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(u).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36");
            c.setRequestProperty("Accept-Language", "ar,en;q=0.8");
            c.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI");
            if (c.getResponseCode() != 200) return null;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0 && bo.size() < max) bo.write(buf, 0, n);
            }
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---------- التحديد المتعدد ----------
    private TextView check(boolean on) {
        TextView c = label("", 14, Color.WHITE, true);
        c.setGravity(Gravity.CENTER);
        setCheck(c, on);
        return c;
    }

    private void setCheck(TextView c, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        if (on) {
            g.setColor(red);
            c.setText("\u2713");
        } else {
            g.setColor(Color.TRANSPARENT);
            g.setStroke(dp(2), sub);
            c.setText("");
        }
        c.setBackground(g);
    }

    private void updateSelBar() {
        selBar.removeAllViews();
        if (!selMode) {
            selBar.setVisibility(View.GONE);
            return;
        }
        final List<String> ids = tab == 0 ? subIds : histIds;
        selBar.setVisibility(View.VISIBLE);
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        TextView cnt = label("المحدد: " + sel.size() + " من " + ids.size(), 14, fg, true);
        r1.addView(cnt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        boolean all = !ids.isEmpty() && sel.size() == ids.size();
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(dp(110), dp(36));
        a.setMarginEnd(dp(6));
        r1.addView(chip(all ? "إلغاء التحديد" : "تحديد الكل", false, v -> {
            if (all) sel.clear(); else sel.addAll(ids);
            render();
        }), a);
        r1.addView(chip("إنهاء", false, v -> {
            selMode = false;
            sel.clear();
            render();
        }), new LinearLayout.LayoutParams(dp(80), dp(36)));
        selBar.addView(r1, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams d1 = new LinearLayout.LayoutParams(0, dp(40), 1f);
        d1.setMarginEnd(dp(6));
        r2.addView(chip("حذف المحدد", true, v -> confirmDelete(false)), d1);
        LinearLayout.LayoutParams d2 = new LinearLayout.LayoutParams(0, dp(40), 1f);
        d2.setMarginStart(dp(6));
        r2.addView(chip("حذف الكل عدا المحدد", true, v -> confirmDelete(true)), d2);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = dp(6);
        selBar.addView(r2, rl);
    }

    /** keep=false: يحذف المحدد. keep=true: يحذف كل شيء عدا المحدد. (السجل أو الاشتراكات حسب التبويب) */
    private void confirmDelete(final boolean keep) {
        if (sel.isEmpty()) {
            Toast.makeText(this, "حدّد عنصرًا واحدًا على الأقل", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean subsTab = tab == 0;
        final int total = subsTab ? subIds.size() : histIds.size();
        final int n = keep ? total - sel.size() : sel.size();
        if (n <= 0) {
            Toast.makeText(this, "لا توجد عناصر للحذف", Toast.LENGTH_SHORT).show();
            return;
        }
        final String what = subsTab ? "قناة" : "عنصر";
        new android.app.AlertDialog.Builder(this).setTitle(subsTab ? "حذف من الاشتراكات" : "حذف من السجل")
                .setMessage(keep ? "سيتم حذف " + n + " " + what + " والإبقاء على " + sel.size() + " محدد فقط. متابعة؟"
                        : "حذف " + n + " " + what + " محدد؟")
                .setPositiveButton("حذف", (d, w) -> {
                    if (subsTab) {
                        List<String[]> left = new ArrayList<>();
                        for (String[] c : readSubs(prefs)) {
                            // نُبقي: (غير محدد && !keep) أو (محدد && keep)
                            if (sel.contains(c[0]) == keep) left.add(c);
                        }
                        writeSubs(prefs, left);
                        invalidateFeed();
                    } else {
                        StringBuilder sb = new StringBuilder();
                        for (String e : prefs.getString("history", "").split("\n")) {
                            if (e.isEmpty()) continue;
                            int k = e.indexOf('\t');
                            boolean in = sel.contains(k > 0 ? e.substring(0, k) : e);
                            if (in != keep) continue; // نحذف: (محدد && !keep) أو (غير محدد && keep)
                            if (sb.length() > 0) sb.append('\n');
                            sb.append(e);
                        }
                        prefs.edit().putString("history", sb.toString()).apply();
                    }
                    sel.clear();
                    selMode = false;
                    render();
                }).setNegativeButton("إلغاء", null).show();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (selMode) {
            selMode = false;
            sel.clear();
            render();
        } else {
            super.onBackPressed();
        }
    }

    // ---------- إجراءات ----------
    private void openUrl(String u) {
        startActivity(new Intent(this, BrowserActivity.class).putExtra("url", u)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    private void playBg(String u) {
        Compat.startFg(this, new Intent(this, PlayerService.class)
                .setAction(PlayerService.A_PLAY)
                .putExtra(PlayerService.EXTRA_URL, u)
                .putExtra(PlayerService.EXTRA_START, -1));
        Toast.makeText(this, "بدأ التشغيل في الخلفية", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        feedGen++;
        h.removeCallbacksAndMessages(null);
        pool.shutdownNow();
        imgPool.shutdownNow();
        super.onDestroy();
    }
}
