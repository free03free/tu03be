package com.example.ytbg;

import android.webkit.CookieManager;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * يستخرج رابط ملف الفيديو المباشر (mp4) للفيديو الذي شاركه المستخدم بالضبط من صفحة فيسبوك،
 * فيُشغَّل في صفحة مشغّل نظيفة بدل عرض صفحة فيسبوك كاملة. يرجع null إن لم يُعثر عليه.
 * كل قفزة تحويل تُفحص مقابل نطاقات فيسبوك فقط.
 */
final class FbResolver {
    private FbResolver() { }

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final int MAX_BYTES = 6 * 1024 * 1024;

    private static final Pattern URL_KEY = Pattern.compile(
            "\"(browser_native_hd_url|playable_url_quality_hd|hd_src_no_ratelimit|hd_src|"
                    + "browser_native_sd_url|playable_url|sd_src_no_ratelimit|sd_src)\"\\s*:\\s*\"(https:[^\"]+)\"");
    private static final Pattern ID_IN_URL = Pattern.compile("(?:reel|videos?)/([0-9]{6,})|[?&]v=([0-9]{6,})");
    private static final Pattern TITLE = Pattern.compile("<meta[^>]+property=\"og:title\"[^>]+content=\"([^\"]*)\"");

    private static boolean fbHost(String h) {
        if (h == null) return false;
        h = h.toLowerCase(Locale.US);
        return h.equals("fb.watch") || h.equals("facebook.com") || h.endsWith(".facebook.com");
    }

    /** سبب آخر فشل (للتشخيص الظاهر للمستخدم). */
    static volatile String lastWhy = "";

    /** رابط الدقة العادية إذا كان الرابط المُعاد عالي الدقة، وإلا null. */
    static volatile String lastSd;
    private static final java.util.Set<String> hdUrls = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static final java.util.Set<String> sdUrls = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private static final String CRAWLER_UA = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)";
    private static final String MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    private static final Pattern OG_VIDEO = Pattern.compile(
            "<meta[^>]+property=\"og:video(?::secure_url|:url)?\"[^>]+content=\"(https:[^\"]+)\"");

    /** يعيد {رابط mp4, العنوان أو ""} أو null. يُستدعى من خيط خلفي فقط. */
    static String[] resolve(String startUrl, String playUa) {
        StringBuilder why = new StringBuilder();
        lastSd = null;
        String[][] attempts = {
                {DESKTOP_UA, "1"},   // صفحة الويب العادية مع جلسة الدخول
                {MOBILE_UA, "1"},    // نسخة الجوال
                {CRAWLER_UA, "0"}    // صفحة المعاينة العامة (og:video) بلا كوكيز
        };
        for (int i = 0; i < attempts.length; i++) {
            String[] r = attempt(startUrl, attempts[i][0], "1".equals(attempts[i][1]), i == 1, why, playUa);
            if (r != null) { lastWhy = ""; return r; }
        }
        lastWhy = why.toString();
        return null;
    }

    private static String[] attempt(String startUrl, String ua, boolean withCookies, boolean mobileHost, StringBuilder why, String playUa) {
        try {
            String cur = startUrl;
            if (mobileHost) {
                URL su = new URL(cur);
                if ("www.facebook.com".equalsIgnoreCase(su.getHost()) || "facebook.com".equalsIgnoreCase(su.getHost())) {
                    cur = cur.replaceFirst("://(www\\.)?facebook\\.com", "://m.facebook.com");
                }
            }
            String html = null;
            for (int hop = 0; hop < 7; hop++) {
                URL u = new URL(cur);
                if (!"https".equalsIgnoreCase(u.getProtocol()) || !fbHost(u.getHost())) { why.append("[تحويل لنطاق غير فيسبوك] "); return null; }
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(8000);
                c.setReadTimeout(12000);
                c.setRequestProperty("User-Agent", ua);
                c.setRequestProperty("Accept", "text/html,application/xhtml+xml");
                c.setRequestProperty("Accept-Language", "ar,en;q=0.8");
                if (withCookies) {
                    String ck = null;
                    try { ck = CookieManager.getInstance().getCookie(cur); } catch (Exception ignored) { }
                    if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
                }
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null) { why.append("[تحويل بلا وجهة] "); return null; }
                    cur = new URL(u, loc).toString();
                    if (cur.contains("/login")) { why.append("[يطلب تسجيل دخول] "); return null; }
                    continue;
                }
                if (code != 200) { c.disconnect(); why.append("[HTTP ").append(code).append("] "); return null; }
                InputStream in = c.getInputStream();
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0 && bo.size() < MAX_BYTES) bo.write(buf, 0, n);
                in.close();
                c.disconnect();
                html = bo.toString("UTF-8");
                break;
            }
            if (html == null) { why.append("[تحويلات كثيرة] "); return null; }
            java.util.ArrayList<String> cands = candidates(html, cur);
            Matcher om = OG_VIDEO.matcher(html);
            while (om.find()) cands.add(android.text.Html.fromHtml(om.group(1)).toString());
            if (cands.isEmpty()) { why.append("[لا رابط فيديو في الصفحة] "); return null; }
            String mp4 = null;
            for (String cand : cands) {
                String bad = probe(cand, playUa);
                if (bad == null) { mp4 = cand; break; }
                why.append(bad).append(' ');
            }
            if (mp4 == null) return null;
            lastSd = null;
            if (hdUrls.contains(mp4)) {
                for (String cand : cands) {
                    if (sdUrls.contains(cand) && !hdUrls.contains(cand) && probe(cand, playUa) == null) {
                        lastSd = cand;
                        break;
                    }
                }
            }
            String title = "";
            Matcher tm = TITLE.matcher(html);
            if (tm.find()) {
                title = android.text.Html.fromHtml(tm.group(1)).toString().trim();
                if (title.length() > 200) title = title.substring(0, 200);
            }
            return new String[]{mp4, title};
        } catch (Exception e) {
            why.append("[خطأ شبكة] ");
            return null;
        }
    }

    private static int rank(String key) {
        return key.contains("hd") ? 2 : 1;
    }

    /** كل روابط الفيديو القريبة من الفيديو المطلوب، مرتبة من الأعلى جودة. */
    private static java.util.ArrayList<String> candidates(String html, String finalUrl) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        Matcher im = ID_IN_URL.matcher(finalUrl);
        String id = null;
        if (im.find()) id = im.group(1) != null ? im.group(1) : im.group(2);
        int anchor = -1;
        if (id != null) {
            String[] keys = {"\"video_id\":\"" + id + "\"", "\"videoId\":\"" + id + "\"", "\"id\":\"" + id + "\""};
            for (String k : keys) {
                int p = html.indexOf(k);
                if (p >= 0 && (anchor < 0 || p < anchor)) anchor = p;
            }
        }
        Matcher m = URL_KEY.matcher(html);
        java.util.ArrayList<int[]> pos = new java.util.ArrayList<>();
        java.util.ArrayList<String[]> val = new java.util.ArrayList<>();
        int bestPos = -1, bestDist = Integer.MAX_VALUE, firstPos = -1;
        while (m.find()) {
            pos.add(new int[]{m.start()});
            val.add(new String[]{m.group(1), m.group(2)});
            if (firstPos < 0) firstPos = m.start();
            if (anchor >= 0) {
                int d = Math.abs(m.start() - anchor);
                if (d < bestDist) { bestDist = d; bestPos = m.start(); }
            }
        }
        if (pos.isEmpty()) return out;
        int center = (anchor >= 0 && bestDist <= 12000) ? bestPos : firstPos;
        for (int want = 2; want >= 1; want--) {
            for (int i = 0; i < pos.size(); i++) {
                if (Math.abs(pos.get(i)[0] - center) > 2500) continue;
                if (rank(val.get(i)[0]) != want) continue;
                try {
                    String u = String.valueOf(new org.json.JSONTokener("\"" + val.get(i)[1] + "\"").nextValue());
                    if (u.startsWith("https://") && !out.contains(u)) out.add(u);
                    (want == 2 ? hdUrls : sdUrls).add(u);
                } catch (Exception ignored) { }
            }
        }
        return out;
    }

    private static boolean mediaHost(String h) {
        if (h == null) return false;
        h = h.toLowerCase(Locale.US);
        return h.endsWith("fbcdn.net") || h.endsWith("fbsbx.com") || h.endsWith("facebook.com") || h.endsWith("facebook.net");
    }

    /** يتحقق أن الرابط يعطي ملف فيديو فعلاً بنفس User-Agent الذي سيستعمله المشغّل. يعيد null إن صلح وإلا سبب الرفض. */
    private static String probe(String mp4, String playUa) {
        try {
            String cur = mp4;
            for (int hop = 0; hop < 4; hop++) {
                URL u = new URL(cur);
                if (!"https".equalsIgnoreCase(u.getProtocol()) || !mediaHost(u.getHost())) return "[ملف خارج نطاقات فيسبوك]";
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(8000);
                c.setReadTimeout(10000);
                if (playUa != null) c.setRequestProperty("User-Agent", playUa);
                c.setRequestProperty("Range", "bytes=0-2047");
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null) return "[تحويل بلا وجهة]";
                    cur = new URL(u, loc).toString();
                    continue;
                }
                if (code != 200 && code != 206) { c.disconnect(); return "[ملف: HTTP " + code + "]"; }
                InputStream in = c.getInputStream();
                byte[] b = new byte[64];
                int n = 0, r;
                while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
                in.close();
                c.disconnect();
                String head = new String(b, 0, n, "ISO-8859-1");
                return head.indexOf("ftyp") >= 0 || head.indexOf("moov") >= 0 ? null : "[الرابط ليس ملف فيديو]";
            }
            return "[تحويلات كثيرة للملف]";
        } catch (Exception e) {
            return "[خطأ فحص الملف]";
        }
    }
}
