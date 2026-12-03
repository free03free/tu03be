package com.example.ytbg;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * تحديث التطبيق من GitHub بلا مكتبات خارجية.
 * - يقرأ update.json من آخر إصدار (releases/latest/download/update.json) أو أي رابط .json على GitHub.
 * - HTTPS فقط، ونطاقات GitHub فقط، والتحويلات تُتبَّع يدويًا مع فحص كل نطاق.
 * - قبل التثبيت: يتأكد أن الملف لنفس الحزمة وموقَّع بنفس مفتاح التطبيق المثبَّت، ويطابق SHA-256 إن وُجد.
 * - لا اتصال إلا عند ضغط المستخدم على الزر.
 */
final class AppUpdater {
    /** نفس صيغة رابط مشروع IPTV، ومستودع هذا المشروع: tu03be (يمكن تغييره من الإعدادات ← تحديث التطبيق). */
    static final String DEFAULT_URL = "https://github.com/free03free/tu03be/releases/latest/download/update.json";
    static final String CANCELLED = "__cancelled__";

    private static final long MAX_APK = 500L * 1024 * 1024;
    private static final Set<String> HOSTS = new HashSet<>(Arrays.asList(
            "github.com", "api.github.com", "objects.githubusercontent.com",
            "release-assets.githubusercontent.com", "github-releases.githubusercontent.com",
            "raw.githubusercontent.com"));
    private static final Handler UI = new Handler(Looper.getMainLooper());

    static final class Release {
        String name = "";
        long code;
        String apk = "";
        String sha256 = "";
        String changes = "";
        boolean newer;
    }

    interface Result { void done(Release r, String error); }
    interface Progress { void update(long done, long total); }
    interface Done { void done(String error); }

    private AppUpdater() { }

    // ---------- الروابط ----------

    private static boolean allowed(String host) {
        return host != null && HOSTS.contains(host.toLowerCase(Locale.ROOT));
    }

    /** يحوّل ما كتبه المستخدم إلى رابط update.json، أو null إن لم يكن صالحًا. */
    static String metaUrl(String input) {
        if (input == null) return null;
        String s = input.trim();
        if (s.isEmpty() || s.contains("/.../")) return null;
        Uri u = Uri.parse(s);
        if (!"https".equals(u.getScheme()) || !allowed(u.getHost())) return null;
        String p = u.getPath() == null ? "" : u.getPath();
        if (p.endsWith(".json")) return s;
        List<String> seg = u.getPathSegments();
        if ("github.com".equalsIgnoreCase(u.getHost()) && seg.size() >= 2) {
            String repo = seg.get(1).replaceAll("\\.git$", "");
            return "https://github.com/" + seg.get(0) + "/" + repo + "/releases/latest/download/update.json";
        }
        return null;
    }

    private static String repoPrefix(String url) {
        try {
            URL u = new URL(url);
            if (!"github.com".equalsIgnoreCase(u.getHost())) return null;
            String[] p = u.getPath().split("/");
            return p.length >= 3 ? "/" + p[1] + "/" + p[2] + "/" : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        String cur = url;
        for (int i = 0; i < 6; i++) {
            URL u = new URL(cur);
            if (!"https".equals(u.getProtocol()) || !allowed(u.getHost())) {
                throw new IOException("رابط غير مسموح: " + u.getHost());
            }
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "YTBG-Updater");
            c.setRequestProperty("Accept", "*/*");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("تحويل بلا وجهة");
                cur = new URL(u, loc).toString();
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new IOException(code == 404 ? "لا يوجد إصدار منشور بعد (404)" : "رد الخادم " + code);
            }
            return c;
        }
        throw new IOException("تحويلات كثيرة");
    }

    // ---------- الفحص ----------

    static long installedCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    static String installedName(Context ctx) {
        try {
            String v = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            return v == null ? "" : v;
        } catch (Exception e) {
            return "";
        }
    }

    static void check(final Context ctx, final String input, final Result cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            Release rel = null;
            String err = null;
            try {
                String meta = metaUrl(input);
                if (meta == null) throw new IOException("رابط التحديث غير صالح (github.com فقط)");
                String body;
                HttpURLConnection c = open(meta);
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bo.write(buf, 0, n);
                        if (bo.size() > 256 * 1024) throw new IOException("ملف التحديث كبير بلا مبرر");
                    }
                    body = bo.toString("UTF-8");
                } finally {
                    c.disconnect();
                }
                rel = parse(app, new JSONObject(body), meta);
            } catch (Throwable e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                rel = null;
            }
            final Release fr = rel;
            final String fe = err;
            UI.post(() -> cb.done(fr, fe));
        }, "app-update-check").start();
    }

    private static Release parse(Context ctx, JSONObject o, String meta) throws IOException {
        Release r = new Release();
        r.name = o.optString("version", "");
        r.code = o.optLong("versionCode", 0);
        r.sha256 = o.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
        String apk = o.optString("apk", "");
        JSONObject apks = o.optJSONObject("apks");
        if (apks != null && Build.SUPPORTED_ABIS != null) {
            for (String abi : Build.SUPPORTED_ABIS) {
                String a = apks.optString(abi, "");
                if (!a.isEmpty()) { apk = a; break; }
            }
            if (apk.isEmpty()) apk = apks.optString("universal", "");
        }
        if (apk.isEmpty()) throw new IOException("ملف التحديث لا يحوي رابط APK");
        URL au = new URL(apk);
        if (!"https".equals(au.getProtocol()) || !allowed(au.getHost())) {
            throw new IOException("رابط APK خارج نطاقات GitHub المسموحة");
        }
        String mp = repoPrefix(meta), ap = repoPrefix(apk);
        if (mp != null && ap != null && !mp.equalsIgnoreCase(ap)) {
            throw new IOException("رابط APK من مستودع مختلف عن مستودع التحديث");
        }
        r.apk = apk;
        JSONArray ch = o.optJSONArray("changes");
        if (ch != null) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < ch.length() && sb.length() < 1200; i++) {
                String line = ch.optString(i, "").trim();
                if (!line.isEmpty()) sb.append("\u2022 ").append(line).append('\n');
            }
            r.changes = sb.toString().trim();
        }
        long cur = installedCode(ctx);
        if (r.code > 0) {
            r.newer = r.code > cur;
            // versionCode ثابت بين بناءات nightly، فعند التساوي نقارن رقم nightly-N في الاسم
            if (!r.newer && r.code == cur) {
                int rn = nightlyNo(r.name), ln = nightlyNo(installedName(ctx));
                r.newer = rn >= 0 && ln >= 0 && rn > ln;
            }
        } else {
            r.newer = newerName(r.name, installedName(ctx));
        }
        return r;
    }

    private static int[] parts(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+(\\.\\d+)*").matcher(s == null ? "" : s);
        if (!m.find()) return null;
        String[] p = m.group().split("\\.");
        int[] out = new int[p.length];
        try {
            for (int i = 0; i < p.length; i++) out[i] = Integer.parseInt(p[i]);
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    private static int nightlyNo(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("nightly-(\\d+)").matcher(s == null ? "" : s);
        if (!m.find()) return -1;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean newerName(String remote, String local) {
        int[] a = parts(remote), b = parts(local);
        if (a == null || b == null) return !remote.isEmpty() && !remote.equals(local);
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = i < a.length ? a[i] : 0, y = i < b.length ? b[i] : 0;
            if (x != y) return x > y;
        }
        // الأرقام متطابقة (مثل 7.6): نقارن رقم nightly-N
        int rn = nightlyNo(remote), ln = nightlyNo(local);
        return rn >= 0 && ln >= 0 && rn > ln;
    }

    // ---------- التنزيل والتحقق ----------

    static File apkFile(Context ctx) {
        return new File(ctx.getCacheDir(), "updates/update.apk");
    }

    /** حجم الملفات المنزَّلة في مجلد التحديثات (0 إن لم يوجد شيء). */
    static long downloadedBytes(Context ctx) {
        File[] fs = apkFile(ctx).getParentFile().listFiles();
        long n = 0;
        if (fs != null) for (File f : fs) if (f.isFile()) n += f.length();
        return n;
    }

    /** يحذف كل ما نُزِّل للتحديث. يعيد true إن لم يبقَ شيء. */
    static boolean deleteDownloaded(Context ctx) {
        File[] fs = apkFile(ctx).getParentFile().listFiles();
        boolean ok = true;
        if (fs != null) for (File f : fs) if (!f.delete()) ok = false;
        return ok;
    }

    static void download(final Context ctx, final Release rel, final AtomicBoolean cancel,
                         final Progress pg, final Done cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String err = null;
            File out = apkFile(app);
            try {
                File dir = out.getParentFile();
                if (dir != null) {
                    dir.mkdirs();
                    File[] old = dir.listFiles();
                    if (old != null) for (File f : old) f.delete();
                }
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                HttpURLConnection c = open(rel.apk);
                try (InputStream in = c.getInputStream(); FileOutputStream os = new FileOutputStream(out)) {
                    long total = c.getContentLengthLong(), done = 0, last = 0;
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancel.get()) throw new IOException(CANCELLED);
                        os.write(buf, 0, n);
                        md.update(buf, 0, n);
                        done += n;
                        if (done > MAX_APK) throw new IOException("حجم الملف أكبر من المسموح");
                        long now = System.currentTimeMillis();
                        if (now - last > 250) {
                            last = now;
                            final long d = done, t = total;
                            UI.post(() -> pg.update(d, t));
                        }
                    }
                } finally {
                    c.disconnect();
                }
                if (!rel.sha256.isEmpty()) {
                    String got = hex(md.digest());
                    if (!got.equals(rel.sha256)) throw new IOException("بصمة SHA-256 لا تطابق ما في update.json، أُلغي التثبيت");
                }
                String bad = verifyApk(app, out);
                if (bad != null) throw new IOException(bad);
            } catch (Throwable e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                out.delete();
            }
            final String fe = err;
            UI.post(() -> cb.done(fe));
        }, "app-update-download").start();
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
        return sb.toString();
    }

    private static Signature[] signers(PackageInfo pi) {
        if (pi == null) return null;
        if (Build.VERSION.SDK_INT >= 28) {
            return pi.signingInfo == null ? null : pi.signingInfo.getApkContentsSigners();
        }
        return pi.signatures;
    }

    private static Set<String> digests(Signature[] s) throws Exception {
        Set<String> out = new HashSet<>();
        for (Signature x : s) out.add(hex(MessageDigest.getInstance("SHA-256").digest(x.toByteArray())));
        return out;
    }

    /** null = سليم، وإلا نص يشرح السبب. */
    private static String verifyApk(Context ctx, File f) {
        try {
            PackageManager pm = ctx.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            PackageInfo ar = pm.getPackageArchiveInfo(f.getAbsolutePath(), flags);
            if (ar == null) return "الملف المنزَّل ليس APK سليمًا";
            if (!ctx.getPackageName().equals(ar.packageName)) {
                return "الملف تطبيق مختلف (" + ar.packageName + ") فلا يمكنه تحديث هذا التطبيق";
            }
            long code = Build.VERSION.SDK_INT >= 28 ? ar.getLongVersionCode() : ar.versionCode;
            if (code <= installedCode(ctx)) return "الملف المنزَّل ليس أحدث من الإصدار المثبَّت";
            Signature[] a = signers(ar);
            Signature[] b = signers(pm.getPackageInfo(ctx.getPackageName(), flags));
            if (a != null && b != null && a.length > 0 && b.length > 0 && !digests(a).equals(digests(b))) {
                return "توقيع الملف يختلف عن توقيع التطبيق المثبَّت فلن يقبله أندرويد. ابنِ كل الإصدارات بمفتاح التوقيع نفسه.";
            }
            return null;
        } catch (Exception e) {
            return "تعذّر فحص الملف: " + e.getMessage();
        }
    }

    // ---------- التثبيت ----------

    static void install(Activity a) {
        File f = apkFile(a);
        if (!f.isFile()) {
            Toast.makeText(a, "لا يوجد ملف منزَّل. اضغط «التحقق من تحديث» أولًا", Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(a, "اسمح لهذا التطبيق بتثبيت التطبيقات ثم ارجع واضغط «تثبيت آخر ملف منزَّل»", Toast.LENGTH_LONG).show();
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName())));
            } catch (Exception ignored) { }
            return;
        }
        Uri uri = new Uri.Builder().scheme("content")
                .authority(a.getPackageName() + ".updates").path("/update.apk").build();
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "تعذّر فتح المثبّت: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
