package com.example.ytbg;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * قوالب صوتية: تسجّل صوتك لكل أمر ثم تقارن ما يُسمع بها (ميزات Mel + مواءمة DTW).
 * تعمل بجانب القاموس النصي، ولا تحتاج أن تكون الكلمة ضمن نموذج Vosk.
 */
final class VoiceTemplates {
    static final int RATE = 16000, FRAME = 400, HOP = 160, NFFT = 512, MELS = 24, MAX_TPL = 5;
    private static float[][] fb;
    private static float[] win;

    private static synchronized void init() {
        if (fb != null) return;
        float[] w = new float[FRAME];
        for (int i = 0; i < FRAME; i++) w[i] = (float) (0.54 - 0.46 * Math.cos(2 * Math.PI * i / (FRAME - 1)));
        int bins = NFFT / 2 + 1;
        double m0 = mel(80), m1 = mel(7600);
        int[] bin = new int[MELS + 2];
        for (int i = 0; i < MELS + 2; i++) {
            double hz = 700 * (Math.pow(10, (m0 + (m1 - m0) * i / (MELS + 1)) / 2595.0) - 1);
            bin[i] = (int) Math.floor((NFFT + 1) * hz / RATE);
        }
        float[][] f = new float[MELS][bins];
        for (int m = 1; m <= MELS; m++) {
            int l = bin[m - 1], c = bin[m], r = bin[m + 1];
            for (int k = l; k < c && k < bins; k++) f[m - 1][k] = (float) (k - l) / Math.max(1, c - l);
            for (int k = c; k <= r && k < bins; k++) f[m - 1][k] = (float) (r - k) / Math.max(1, r - c);
        }
        win = w;
        fb = f;
    }

    private static double mel(double hz) { return 2595 * Math.log10(1 + hz / 700); }

    private static void fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            float wr = (float) Math.cos(ang), wi = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = i + k + len / 2;
                    float xr = re[b] * cr - im[b] * ci, xi = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - xr; im[b] = im[a] - xi;
                    re[a] += xr; im[a] += xi;
                    float nr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = nr;
                }
            }
        }
    }

    /** ميزات (إطارات × MELS) مع تطبيع المتوسط والتباين؛ null إن كان المقطع قصيرًا جدًا. */
    static float[][] features(short[] pcm, int n) {
        init();
        int nf = (n - FRAME) / HOP + 1;
        if (nf < 12) return null;
        if (nf > 300) nf = 300;
        float[][] out = new float[nf][MELS];
        float[] re = new float[NFFT], im = new float[NFFT];
        int bins = NFFT / 2 + 1;
        float[] pw = new float[bins];
        for (int f = 0; f < nf; f++) {
            int s = f * HOP;
            Arrays.fill(re, 0);
            Arrays.fill(im, 0);
            for (int i = 0; i < FRAME; i++) {
                float prev = (s + i) > 0 ? pcm[s + i - 1] : 0;
                re[i] = (pcm[s + i] - 0.97f * prev) * win[i];
            }
            fft(re, im);
            for (int k = 0; k < bins; k++) pw[k] = re[k] * re[k] + im[k] * im[k];
            for (int m = 0; m < MELS; m++) {
                double e = 0;
                float[] row = fb[m];
                for (int k = 0; k < bins; k++) e += row[k] * pw[k];
                out[f][m] = (float) Math.log(e + 1.0);
            }
        }
        for (int m = 0; m < MELS; m++) {
            double mean = 0, var = 0;
            for (int f = 0; f < nf; f++) mean += out[f][m];
            mean /= nf;
            for (int f = 0; f < nf; f++) var += (out[f][m] - mean) * (out[f][m] - mean);
            double sd = Math.sqrt(var / nf) + 1e-3;
            for (int f = 0; f < nf; f++) out[f][m] = (float) ((out[f][m] - mean) / sd);
        }
        return out;
    }

    /** مسافة DTW مطبّعة (كلما قلّت زاد التشابه). */
    static double dtw(float[][] a, float[][] b) {
        int n = a.length, m = b.length;
        if (n > 2 * m || m > 2 * n) return 99;
        double inf = 1e18, norm = Math.sqrt(MELS);
        double[] prev = new double[m + 1], cur = new double[m + 1];
        Arrays.fill(prev, inf);
        prev[0] = 0;
        for (int i = 1; i <= n; i++) {
            cur[0] = inf;
            for (int j = 1; j <= m; j++) {
                double d = 0;
                for (int k = 0; k < MELS; k++) {
                    double x = a[i - 1][k] - b[j - 1][k];
                    d += x * x;
                }
                d = Math.sqrt(d) / norm;
                cur[j] = d + Math.min(prev[j], Math.min(prev[j - 1], cur[j - 1]));
            }
            double[] t = prev; prev = cur; cur = t;
        }
        return prev[m] / (n + m);
    }

    // ---------- التخزين ----------
    private static File dir(Context c) {
        File d = new File(c.getApplicationContext().getFilesDir(), "vtpl");
        d.mkdirs();
        return d;
    }

    private static File file(Context c, int cmd, int i) { return new File(dir(c), cmd + "_" + i + ".bin"); }

    static int count(Context c, int cmd) {
        int n = 0;
        for (int i = 0; i < MAX_TPL; i++) if (file(c, cmd, i).exists()) n++;
        return n;
    }

    static String signature(Context c) {
        long s = 0;
        File[] fs = dir(c).listFiles();
        if (fs != null) for (File f : fs) s += f.lastModified() + f.length();
        return String.valueOf(s);
    }

    static List<float[][]> load(Context c, int cmd) {
        List<float[][]> out = new ArrayList<>();
        for (int i = 0; i < MAX_TPL; i++) {
            File f = file(c, cmd, i);
            if (!f.exists()) continue;
            try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(f)))) {
                int nf = in.readInt();
                float[][] t = new float[nf][MELS];
                for (int a = 0; a < nf; a++) for (int b = 0; b < MELS; b++) t[a][b] = in.readFloat();
                out.add(t);
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    static boolean save(Context c, int cmd, float[][] t) {
        for (int i = 0; i < MAX_TPL; i++) {
            File f = file(c, cmd, i);
            if (f.exists()) continue;
            try (DataOutputStream o = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(f)))) {
                o.writeInt(t.length);
                for (float[] r : t) for (float v : r) o.writeFloat(v);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }

    static void clear(Context c, int cmd) {
        for (int i = 0; i < MAX_TPL; i++) file(c, cmd, i).delete();
    }

    // ---------- التسجيل ----------
    /** يسجّل جملة واحدة (حتى 4 ثوانٍ) ويقتطع الكلام فقط. يُستدعى من خيط خلفي. null = لم يُسمع كلام. */
    static short[] recordUtterance() {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord r = null;
        try {
            r = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE * 2));
            if (r.getState() != AudioRecord.STATE_INITIALIZED) return null;
            r.startRecording();
            short[] all = new short[RATE * 4];
            int len = 0;
            short[] buf = new short[320];
            double noise = 0;
            int noiseFrames = 0, firstLoud = -1, lastLoud = -1, quiet = 0;
            while (len + 320 <= all.length) {
                int n = r.read(buf, 0, 320);
                if (n <= 0) break;
                System.arraycopy(buf, 0, all, len, n);
                double e = 0;
                for (int i = 0; i < n; i++) e += (double) buf[i] * buf[i];
                double rms = Math.sqrt(e / n);
                int fr = len / 320;
                len += n;
                if (fr < 10) {   // أول 200ms للتقدير الصامت
                    noise = (noise * noiseFrames + rms) / (noiseFrames + 1);
                    noiseFrames++;
                    continue;
                }
                double thr = Math.max(noise * 3.5, 400);
                if (rms > thr) {
                    if (firstLoud < 0) firstLoud = fr;
                    lastLoud = fr;
                    quiet = 0;
                } else if (firstLoud >= 0) {
                    if (++quiet >= 20) break;   // 400ms صمت بعد الكلام
                }
            }
            if (firstLoud < 0 || lastLoud - firstLoud < 8) return null;
            int s = Math.max(0, (firstLoud - 8) * 320), e2 = Math.min(len, (lastLoud + 8) * 320);
            return Arrays.copyOfRange(all, s, e2);
        } catch (Throwable t) {
            return null;
        } finally {
            if (r != null) {
                try { r.stop(); } catch (Throwable ignored) { }
                r.release();
            }
        }
    }

    // ---------- المطابقة ----------
    static final class Matcher {
        private final List<Integer> cmds = new ArrayList<>();
        private final List<List<float[][]>> tpls = new ArrayList<>();
        private final List<Double> intra = new ArrayList<>();

        Matcher(Context c) {
            for (int cmd : VoiceControl.DICT_CMDS) {
                List<float[][]> t = load(c, cmd);
                if (t.isEmpty()) continue;
                double mx = -1;
                for (int i = 0; i < t.size(); i++)
                    for (int j = i + 1; j < t.size(); j++) mx = Math.max(mx, dtw(t.get(i), t.get(j)));
                cmds.add(cmd);
                tpls.add(t);
                intra.add(mx);
            }
        }

        boolean isEmpty() { return cmds.isEmpty(); }

        /** يعيد رقم الأمر أو 0. sens: 0 صارم، 1 متوسط، 2 متساهل. */
        int match(short[] pcm, int n, int sens, StringBuilder dbg) {
            float[][] f = features(pcm, n);
            if (f == null) return 0;
            double[] best = new double[cmds.size()];
            for (int i = 0; i < best.length; i++) {
                double b = 1e18;
                for (float[][] t : tpls.get(i)) b = Math.min(b, dtw(f, t));
                best[i] = b;
            }
            int bi = 0;
            for (int i = 1; i < best.length; i++) if (best[i] < best[bi]) bi = i;
            double second = 1e18;
            for (int i = 0; i < best.length; i++) if (i != bi) second = Math.min(second, best[i]);
            double[] mult = {1.15, 1.4, 1.8};
            double base = intra.get(bi) > 0 ? intra.get(bi) : 0.8;
            double thr = Math.min(1.4, Math.max(0.5, base * mult[Math.max(0, Math.min(2, sens))]));
            boolean ok = best[bi] < thr && (second > 1e17 || best[bi] < second * 0.85);
            if (dbg != null) {
                dbg.append("قالب: ").append(VoiceControl.labelOf(cmds.get(bi))).append(String.format(java.util.Locale.US,
                        "  مسافة %.2f / حد %.2f", best[bi], thr));
                if (second < 1e17) dbg.append(String.format(java.util.Locale.US, " / الثاني %.2f", second));
                dbg.append(ok ? "  ← مطابق" : "  ← مرفوض");
            }
            return ok ? cmds.get(bi) : 0;
        }
    }
}
