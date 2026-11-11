package com.example.ytbg;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * تحكم صوتي دون إنترنت عبر Vosk. يستمع لكلمات أوامر قليلة فقط (قواعد محدودة) لرفع الدقة.
 * النموذج يوضع في: getExternalFilesDir(null)/vosk-model (مجلد مفكوك) أو ملف zip واحد داخل getExternalFilesDir(null).
 */
final class VoiceControl {
    static final int CARDS = 1, NEXT = 2, BACK = 3, PLAY = 4, CANCEL = 5, OPEN = 6, CLOSE = 7, MIC_OFF = 8, VOL_UP = 9, VOL_DOWN = 10, MUTE = 11, UNMUTE = 12, STOP = 13, RESUME = 14, SEARCH = 15, SUBSCRIBE = 16, LIKE = 17, LATER = 18, AGAIN = 19, WAKE = 200;
    /** أوامر اختيار رقم نتيجة البحث: NUM_BASE + الرقم (1..10). */
    static final int NUM_BASE = 100;
    private static final String[][] NUM_WORDS = {{"واحد"}, {"اثنين", "اتنين", "اثنان"}, {"ثلاثة", "ثلاثه"}, {"اربعة", "أربعة"}, {"خمسة"}, {"ستة"}, {"سبعة"}, {"ثمانية"}, {"تسعة"}, {"عشرة"}};

    interface OnCommand { void run(int cmd); }
    interface OnMessage { void run(String msg); }

    /** الأوامر القابلة للتعديل في الإعدادات: المفتاح، العنوان، الكلمات الافتراضية (تُفصل بفاصلة، وكل عبارة قد تكون عدة كلمات). */
    static final int[] DICT_CMDS = {OPEN, CLOSE, NEXT, BACK, PLAY, CANCEL, MIC_OFF, VOL_UP, VOL_DOWN, MUTE, UNMUTE, STOP, RESUME, SEARCH, SUBSCRIBE, LIKE, LATER, AGAIN};
    static final String[] DICT_LABELS = {"فتح البطاقات", "إغلاق البطاقات", "التالي (تبديل الفيديو)", "رجوع (السابق)", "تشغيل البطاقة المعروضة",
            "إلغاء", "إغلاق الميكروفون", "زيادة الصوت", "إنقاص الصوت", "كتم الصوت", "إلغاء الكتم", "إيقاف الفيديو", "تشغيل الفيديو", "بحث صوتي (فيديو/قناة/قائمة)", "اشتراك بالقناة", "إعجاب بالفيديو", "حفظ للمشاهدة لاحقًا", "إعادة آخر بحث"};
    private static final String[] DICT_DEFAULTS = {
            "تشغيل البطاقة، تشغيل البطاقات، شغل البطاقة، شغل البطاقات، فتح البطاقات، افتح البطاقات",
            "اغلاق البطاقة، اغلاق البطاقات، اغلاق، غلق، اقفل البطاقات",
            "التالي، بدل، جديد",
            "رجوع، السابق",
            "تشغيل، شغل",
            "الغاء، إلغاء",
            "اغلاق الميكروفون، اغلاق الميكرفون، اغلاق المايك",
            "زيادة الصوت، ارفع الصوت، رفع الصوت",
            "انقاص الصوت، خفض الصوت، اخفض الصوت",
            "كتم الصوت، اكتم الصوت، كتم، صامت",
            "الغاء الكتم، الغاء كتم الصوت، فتح الصوت، رجاع الصوت",
            "ايقاف الفيديو، وقف الفيديو، ايقاف مؤقت، اوقف الفيديو، قف الفيديو، بوز",
            "تشغيل الفيديو، شغل الفيديو، استئناف، استئناف الفيديو، كمل الفيديو، كمل",
            "بحث، ابحث، بحث صوتي، ابحث عن",
            "اشترك، اشتراك، اشترك بالقناة، اشترك في القناة",
            "اعجبني، اعجاب، لايك، اعجبني الفيديو",
            "المشاهده لاحقا، اضف للمشاهده لاحقا، احفظ، احفظ الفيديو، احفظ للمشاهده لاحقا",
            "ابحث مره اخرى، بحث مره اخرى، اعد البحث، كرر البحث"};

    static String dictKey(int idx) { return "vd_" + DICT_CMDS[idx]; }

    static String dictDefault(int idx) { return DICT_DEFAULTS[idx]; }

    static String dictGet(Context c, int idx) {
        String v = c.getApplicationContext().getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE).getString(dictKey(idx), null);
        return (v == null || v.trim().isEmpty()) ? DICT_DEFAULTS[idx] : v;
    }

    private static String[] splitPhrases(String raw) {
        return raw.split("[,،;\\n]+");
    }

    /** يبني قائمة (عبارة مطبَّعة → رقم الأمر) مرتبة بالأطول أولاً حتى تغلب «اغلاق الميكروفون» على «اغلاق». */
    private java.util.List<Object[]> buildPhrases() {
        java.util.List<Object[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < DICT_CMDS.length; i++) {
            for (String ph : splitPhrases(dictGet(ctx, i))) {
                String n = norm(ph).replaceAll("\\s+", " ");
                if (!n.isEmpty()) out.add(new Object[]{n, DICT_CMDS[i]});
            }
        }
        String wk = wakeNorm();
        if (!wk.isEmpty()) out.add(new Object[]{wk, WAKE});   // كي تدخل كلمات التنبيه في القواعد
        String[] pre = {"رقم ", "الرقم ", "افتح رقم ", "شغل رقم "};   // اختيار نتيجة بحث بالرقم
        for (int n = 0; n < NUM_WORDS.length; n++)
            for (String w : NUM_WORDS[n])
                for (String pf : pre) out.add(new Object[]{norm(pf + w).replaceAll("\\s+", " "), NUM_BASE + n + 1});
        java.util.Collections.sort(out, (a, b) -> ((String) b[0]).split(" ").length - ((String) a[0]).split(" ").length);
        return out;
    }

    private String buildGrammar() {
        java.util.LinkedHashSet<String> words = new java.util.LinkedHashSet<>();
        for (Object[] o : buildPhrases()) for (String w : ((String) o[0]).split(" ")) words.add(w);
        StringBuilder sb = new StringBuilder("[");
        for (String w : words) sb.append('"').append(w.replace("\\", "").replace("\"", "")).append("\",");
        sb.append("\"[unk]\"]");
        return sb.toString();
    }

    private static Model model;          // يُحمَّل مرة واحدة ويُعاد استخدامه
    private final Context ctx;
    private final OnCommand onCmd;
    private final OnMessage onMsg;
    private final Handler main = new Handler(Looper.getMainLooper());

    private static final class Session { volatile boolean on = true; }

    private Session sess;
    private Thread loop;
    private boolean want = false, loading = false;
    private String curKey = "";
    private long retryAt = 0;
    private volatile long lastCmdAt = 0;

    // ---- كلمة التنبيه (اختيارية): تُشترط قبل الأوامر في وضع «منذ فتح التطبيق» خارج ملء الشاشة ----
    private volatile java.util.function.BooleanSupplier gate;
    private volatile long armedUntil = 0;

    void setGate(java.util.function.BooleanSupplier g) { gate = g; }

    boolean isListening() { return sess != null && sess.on; }

    private android.content.SharedPreferences prefs() {
        return ctx.getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE);
    }

    private String wakeNorm() {
        if (!prefs().getBoolean("wake_on", false)) return "";
        return norm(prefs().getString("wake_phrase", "يا يوتيوب")).replaceAll("\\s+", " ");
    }

    private long wakeWinMs() {
        int i = prefs().getInt("wake_win", 0);
        return (i == 1 ? 6000L : i == 2 ? 15000L : 10000L);
    }

    private boolean gateOn() {
        java.util.function.BooleanSupplier g = gate;
        return g != null && g.getAsBoolean() && !wakeNorm().isEmpty();
    }

    VoiceControl(Context c, OnCommand cmd, OnMessage msg) {
        ctx = c.getApplicationContext();
        onCmd = cmd;
        onMsg = msg;
    }

    static File baseDir(Context c) {
        File d = c.getExternalFilesDir(null);
        return d != null ? d : c.getFilesDir();
    }

    static String labelOf(int cmd) {
        for (int i = 0; i < DICT_CMDS.length; i++) if (DICT_CMDS[i] == cmd) return DICT_LABELS[i];
        return String.valueOf(cmd);
    }

    private String stateKey() {
        return buildGrammar() + "|" + VoiceTemplates.signature(ctx);
    }

    void start() {
        want = true;
        if (sess != null && !stateKey().equals(curKey)) {   // تغيّر القاموس أو القوالب: أعد البناء
            stop();
            want = true;
        }
        if (sess != null || loading) return;
        if (System.currentTimeMillis() < retryAt) return;
        loading = true;
        new Thread(() -> {
            String err = null;
            VoiceTemplates.Matcher m = null;
            try {
                if (model == null) {
                    File dir = findModel(ctx);
                    if (dir == null) err = "لا يوجد نموذج صوت: لم يُضمَّن عند البناء (فشل التنزيل). ضعه يدويًا في: " + baseDir(ctx).getAbsolutePath();
                    else model = new Model(dir.getAbsolutePath());
                }
                m = new VoiceTemplates.Matcher(ctx);
            } catch (Throwable t) {
                err = "تعذر تحميل نموذج الصوت: " + t.getMessage();
            }
            final String fe = err;
            final VoiceTemplates.Matcher fm = m;
            main.post(() -> {
                loading = false;
                if (fe != null) {
                    fail(fe);
                    return;
                }
                if (!want || sess != null) return;
                try {
                    curKey = stateKey();
                    Recognizer r = new Recognizer(model, 16000.0f, buildGrammar());
                    int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    AudioRecord ar = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 32000));
                    if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                        ar.release();
                        r.close();
                        throw new IllegalStateException("تعذر فتح الميكروفون");
                    }
                    ar.startRecording();
                    final Session se = new Session();
                    sess = se;
                    loop = new Thread(() -> listen(se, ar, r, fm));
                    loop.start();
                } catch (Throwable t) {
                    sess = null;
                    fail("تعذر بدء الاستماع: " + t.getMessage());
                }
            });
        }).start();
    }

    void stop() {
        want = false;
        if (sess != null) sess.on = false;
        sess = null;
    }

    void release() {
        stop();
        Thread t = loop;
        loop = null;
        if (t != null) {
            try {
                t.join(800);
            } catch (InterruptedException ignored) {
            }
        }
        if (model != null) {
            try {
                model.close();
            } catch (Throwable ignored) {
            }
            model = null;
        }
    }

    private void fail(String msg) {
        main.post(() -> {
            retryAt = System.currentTimeMillis() + 20000;
            stop();
            onMsg.run(msg);
        });
    }

    private void say(String s) {
        main.post(() -> onMsg.run(s));
    }

    private boolean debug() {
        return ctx.getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE).getBoolean("voice_debug", false);
    }

    /** حلقة الاستماع: الصوت نفسه يغذّي Vosk (الكلمات) ومطابقة القوالب (بصمة صوتك). */
    private void listen(Session se, AudioRecord ar, Recognizer rc, VoiceTemplates.Matcher tm) {
        short[] buf = new short[1280];
        short[] seg = new short[16000 * 3];
        short[] pre = new short[3200];
        int segLen = 0, hang = 0, hot = 0;
        boolean inSp = false, over = false;
        double nf = 150;
        boolean useTpl = tm != null && !tm.isEmpty();
        try {
            while (se.on) {
                int n = ar.read(buf, 0, buf.length);
                if (n < 0) throw new java.io.IOException("read " + n);
                if (n == 0) continue;
                if (rc.acceptWaveForm(buf, n)) handle(rc.getResult());
                if (!useTpl) continue;
                for (int f = 0; f + 320 <= n; f += 320) {
                    double e = 0;
                    for (int i = 0; i < 320; i++) e += (double) buf[f + i] * buf[f + i];
                    double rms = Math.sqrt(e / 320);
                    boolean loud = rms > Math.max(nf * 3.5, 400);
                    if (!inSp) {
                        System.arraycopy(pre, 320, pre, 0, pre.length - 320);
                        System.arraycopy(buf, f, pre, pre.length - 320, 320);
                        nf = nf * 0.97 + rms * 0.03;
                        hot = loud ? hot + 1 : 0;
                        if (hot >= 2) {
                            inSp = true;
                            hang = 0;
                            over = false;
                            System.arraycopy(pre, 0, seg, 0, pre.length);
                            segLen = pre.length;
                            hot = 0;
                        }
                    } else {
                        if (segLen + 320 <= seg.length) {
                            System.arraycopy(buf, f, seg, segLen, 320);
                            segLen += 320;
                        } else {
                            over = true;
                        }
                        hang = loud ? 0 : hang + 1;
                        if (over || hang >= 18) {   // انتهى المقطع (360ms صمت) أو طال كثيرًا (كلام متصل: يُهمل)
                            if (!over && segLen >= 4800 && segLen <= 38400) {
                                int len = segLen - Math.max(0, hang - 6) * 320;
                                matchTemplate(tm, seg, len);
                            }
                            inSp = false;
                            segLen = 0;
                            hot = 0;
                            over = false;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            if (se.on) fail("خطأ في الاستماع: " + t.getMessage());
        } finally {
            try { ar.stop(); } catch (Throwable ignored) { }
            try { ar.release(); } catch (Throwable ignored) { }
            try { rc.close(); } catch (Throwable ignored) { }
        }
    }

    private void matchTemplate(VoiceTemplates.Matcher tm, short[] seg, int len) {
        StringBuilder dbg = debug() ? new StringBuilder() : null;
        int sens = ctx.getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE).getInt("vt_sens", 1);
        int cmd = tm.match(seg, len, sens, dbg);
        if (dbg != null) say(dbg.toString());
        if (cmd != 0) {
            if (gateOn()) {
                long nw = System.currentTimeMillis();
                if (nw >= armedUntil) return;   // لم تُقل كلمة التنبيه
                armedUntil = nw + wakeWinMs();
            }
            dispatch(cmd);
        }
    }

    private void dispatch(int cmd) {
        long now = System.currentTimeMillis();
        if (now - lastCmdAt < 1200) return;   // يمنع تكرار الأمر نفسه
        lastCmdAt = now;
        main.post(() -> onCmd.run(cmd));
    }

    private static String norm(String s) {
        return s.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه')
                .replace('ى', 'ي').replaceAll("[\\u064B-\\u0652\\u0670\\u0640]", "").trim();
    }

    private void handle(String json) {
        try {
            String t = norm(new JSONObject(json).optString("text", ""));
            if (t.isEmpty()) return;
            int cmd = 0;
            String padded = " " + t.replaceAll("\\s+", " ") + " ";
            boolean g = gateOn();
            if (g) {
                String w = wakeNorm();
                long nw = System.currentTimeMillis();
                if (padded.contains(" " + w + " ")) {
                    armedUntil = nw + wakeWinMs();
                    padded = padded.replaceFirst(java.util.regex.Pattern.quote(" " + w + " "), " ");
                    if (padded.trim().isEmpty()) {
                        say("\uD83C\uDF99 أسمعك…");
                        return;
                    }
                } else if (nw >= armedUntil) {
                    if (debug()) say("سمعت: " + t + "  ← قل كلمة التنبيه أولًا");
                    return;
                }
            }
            for (Object[] o : buildPhrases()) {   // الأطول أولاً
                if ((Integer) o[1] == WAKE) continue;
                if (padded.contains(" " + o[0] + " ")) {
                    cmd = (Integer) o[1];
                    break;
                }
            }
            if (debug()) say("سمعت: " + t + (cmd == 0 ? "  ← لا يطابق أي أمر" : "  ← أمر مطابق"));
            if (cmd != 0) {
                if (g) armedUntil = System.currentTimeMillis() + wakeWinMs();   // تمديد نافذة التنبيه
                dispatch(cmd);
            }
        } catch (Exception ignored) {
        }
    }

    // ---- العثور على النموذج (مجلد مفكوك) أو فكّه من zip ----
    private static boolean isModel(File d) {
        return d.isDirectory() && (new File(d, "am").isDirectory() || new File(d, "conf").isDirectory());
    }

    private static File findIn(File base, int depth) {
        if (isModel(base)) return base;
        if (depth == 0) return null;
        File[] kids = base.listFiles();
        if (kids == null) return null;
        for (File k : kids) {
            if (k.isDirectory()) {
                File r = findIn(k, depth - 1);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static File findModel(Context c) throws Exception {
        // 1) النموذج المضمَّن في التطبيق عند البناء (يُفكّ مرة واحدة إلى التخزين الداخلي)
        File internal = new File(c.getFilesDir(), "vosk-model");
        File f = findIn(internal, 3);
        if (f != null) return f;
        InputStream in = null;
        try {
            in = c.getAssets().open("vosk-model.zip");
        } catch (java.io.IOException ignored) {
        }
        if (in != null) {
            File tmp = new File(c.getFilesDir(), "vosk-model.tmp");
            deleteRec(tmp);
            try (InputStream i2 = in) {
                unzip(i2, tmp);
            }
            deleteRec(internal);
            if (tmp.renameTo(internal)) {
                f = findIn(internal, 3);
                if (f != null) return f;
            }
        }
        // 2) احتياطي يدوي: مجلد مفكوك أو ملف zip في مجلد ملفات التطبيق الخارجي
        File base = baseDir(c);
        f = findIn(base, 3);
        if (f != null) return f;
        File[] kids = base.listFiles();
        if (kids == null) return null;
        for (File k : kids) {
            if (k.isFile() && k.getName().toLowerCase().endsWith(".zip")) {
                File out = new File(base, "vosk-model");
                try (InputStream zi = new FileInputStream(k)) {
                    unzip(zi, out);
                }
                f = findIn(out, 3);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static void deleteRec(File f) {
        if (!f.exists()) return;
        File[] k = f.listFiles();
        if (k != null) for (File x : k) deleteRec(x);
        f.delete();
    }

    private static void unzip(InputStream src, File outDir) throws Exception {
        String root = outDir.getCanonicalPath() + File.separator;
        outDir.mkdirs();
        try (ZipInputStream z = new ZipInputStream(src)) {
            ZipEntry e;
            byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                File o = new File(outDir, e.getName());
                if (!o.getCanonicalPath().startsWith(root)) continue;   // حماية من مسارات خبيثة
                if (e.isDirectory()) {
                    o.mkdirs();
                    continue;
                }
                o.getParentFile().mkdirs();
                try (OutputStream os = new FileOutputStream(o)) {
                    int n;
                    while ((n = z.read(buf)) > 0) os.write(buf, 0, n);
                }
            }
        }
    }
}
