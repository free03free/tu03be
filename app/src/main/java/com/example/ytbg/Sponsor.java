package com.example.ytbg;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * SponsorBlock (فكرة من SmartTube): يجلب مقاطع الرعاة/الترويج لفيديو ما ليتخطاها التطبيق.
 * للخصوصية يُرسَل أول 4 رموز من بصمة SHA-256 للمعرّف وليس المعرّف نفسه.
 */
final class Sponsor {
    interface CB { void done(String vid, String segsJson); }

    static void fetch(final String vid, final boolean extra, final CB cb) {
        new Thread(() -> {
            String out = "[]";
            try {
                String cats = extra
                        ? "[\"sponsor\",\"selfpromo\",\"interaction\",\"intro\",\"outro\"]"
                        : "[\"sponsor\",\"selfpromo\",\"interaction\"]";
                String body = httpGet("https://sponsor.ajay.app/api/skipSegments/" + hashPrefix(vid)
                        + "?categories=" + URLEncoder.encode(cats, "UTF-8"), 2 * 1024 * 1024);
                if (body != null) {
                    JSONArray arr = new JSONArray(body);
                    StringBuilder sb = new StringBuilder("[");
                    for (int i = 0; i < arr.length() && sb.length() < 20000; i++) {
                        JSONObject o = arr.getJSONObject(i);
                        if (!vid.equals(o.optString("videoID"))) continue;
                        JSONArray segs = o.optJSONArray("segments");
                        if (segs == null) continue;
                        for (int j = 0; j < segs.length(); j++) {
                            JSONArray sg = segs.getJSONObject(j).getJSONArray("segment");
                            double st = sg.getDouble(0), en = sg.getDouble(1);
                            if (!(st >= 0) || !(en > st) || en > 86400) continue;   // قيم سليمة فقط
                            if (sb.length() > 1) sb.append(',');
                            sb.append('[').append(st).append(',').append(en).append(']');
                        }
                    }
                    out = sb.append(']').toString();
                }
            } catch (Throwable ignored) { }
            cb.done(vid, out);
        }, "sponsorblock").start();
    }

    private static final ExecutorService EX = Executors.newFixedThreadPool(3);
    private static final ConcurrentHashMap<String, String> DE_CACHE = new ConcurrentHashMap<>();

    private static String httpGet(String url, int max) throws Exception {
        HttpURLConnection c = null;
        try {
            URL uu = new URL(url);
            if (!"https".equals(uu.getProtocol())) return null;     // HTTPS فقط
            c = (HttpURLConnection) uu.openConnection();
            c.setInstanceFollowRedirects(false);                      // لا نتبع التحويلات
            c.setUseCaches(false);
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > max) return null;
                }
                return bo.toString("UTF-8");
            }
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String hashPrefix(String vid) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(vid.getBytes("UTF-8"));
        StringBuilder hex = new StringBuilder();
        for (byte b : d) hex.append(String.format("%02x", b));
        return hex.substring(0, 4);
    }

    private static String fmt(long n) {
        if (n >= 1000000000L) return trim(String.format(Locale.US, "%.1f", n / 1e9)) + "B";
        if (n >= 1000000L) return trim(String.format(Locale.US, "%.1f", n / 1e6)) + "M";
        if (n >= 1000L) return trim(String.format(Locale.US, "%.1f", n / 1e3)) + "K";
        return String.valueOf(n);
    }

    private static String trim(String x) {
        return x.endsWith(".0") ? x.substring(0, x.length() - 2) : x;
    }

    /** عدد عدم الإعجاب (Return YouTube Dislike). النتيجة نص مثل 1.2K أو "" عند الفشل. */
    static void dislikes(final String vid, final CB cb) {
        EX.execute(() -> {
            String out = "";
            try {
                String b = httpGet("https://returnyoutubedislikeapi.com/votes?videoId=" + vid, 200000);
                if (b != null) {
                    long d = new JSONObject(b).optLong("dislikes", -1);
                    if (d >= 0) out = fmt(d);
                }
            } catch (Throwable ignored) { }
            cb.done(vid, out);
        });
    }

    /** DeArrow: أفضل عنوان (و/أو لقطة مصغّرة) من المجتمع. النتيجة JSON مثل {"t":"...","ts":12.3} أو {}. */
    static void branding(final String vid, final boolean thumbs, final CB cb) {
        final String ck = vid + (thumbs ? "1" : "0");
        String hit = DE_CACHE.get(ck);
        if (hit != null) {
            cb.done(vid, hit);
            return;
        }
        EX.execute(() -> {
            String out = "{}";
            try {
                String b = httpGet("https://sponsor.ajay.app/api/branding/" + hashPrefix(vid), 3 * 1024 * 1024);
                if (b != null) {
                    JSONObject v = new JSONObject(b).optJSONObject(vid);
                    if (v != null) {
                        JSONObject r = new JSONObject();
                        JSONArray ts = v.optJSONArray("titles");
                        if (ts != null) {
                            for (int i = 0; i < ts.length(); i++) {
                                JSONObject o = ts.getJSONObject(i);
                                if (o.optBoolean("original")) continue;
                                if (o.optBoolean("locked") || o.optInt("votes", 0) >= 0) {
                                    String t = o.optString("title", "").replaceAll("(^|\\s)>(?=\\S)", "$1").trim();
                                    if (!t.isEmpty()) {
                                        r.put("t", t);
                                        break;
                                    }
                                }
                            }
                        }
                        if (thumbs) {
                            JSONArray th = v.optJSONArray("thumbnails");
                            if (th != null) {
                                for (int i = 0; i < th.length(); i++) {
                                    JSONObject o = th.getJSONObject(i);
                                    if (o.optBoolean("original") || o.isNull("timestamp")) continue;
                                    if (o.optBoolean("locked") || o.optInt("votes", 0) >= 0) {
                                        r.put("ts", o.getDouble("timestamp"));
                                        break;
                                    }
                                }
                            }
                        }
                        out = r.toString();
                    }
                    DE_CACHE.put(ck, out);
                }
            } catch (Throwable ignored) { }
            cb.done(vid, out);
        });
    }
}
