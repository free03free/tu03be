package com.example.ytbg;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

/** تصدير/استيراد كل إعدادات التطبيق (وقوائمه) كملف JSON واحد. */
final class Backup {
    /** قوائم وبيانات شخصية: لا تُصدَّر إلا بطلب صريح. */
    private static final Set<String> DATA_KEYS = new HashSet<>(java.util.Arrays.asList(
            "history", "positions", "queue", "subs", "seen_sub"));
    /** مفاتيح الأمان: لا تُصدَّر ولا تُستورد حتى لا يُضعف ملف مستورد حمايتك. */
    private static final Set<String> SECURITY_KEYS = new HashSet<>(java.util.Arrays.asList(
            "app_lock", "secure_flag", "strict_net", "rc_on", "lock_ptn", "lock_salt", "lock_fail", "lock_until"));
    private static final java.util.regex.Pattern KEY_OK = java.util.regex.Pattern.compile("[A-Za-z0-9_.-]{1,64}");
    private static final java.util.regex.Pattern SECRET_LIKE = java.util.regex.Pattern.compile(
            "(?i)token|cookie|pass|secret|pin|voiceprint|template|auth");

    private static boolean keyAllowed(String k, boolean withData) {
        if (k == null || !KEY_OK.matcher(k).matches()) return false;
        if (SECURITY_KEYS.contains(k) || SECRET_LIKE.matcher(k).find()) return false;
        return withData || !DATA_KEYS.contains(k);
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PlayerService.PREFS, Context.MODE_PRIVATE);
    }

    /** null عند النجاح أو نص الخطأ. */
    static String export(Context c, Uri uri, boolean withData) {
        try {
            JSONObject ps = new JSONObject();
            for (Map.Entry<String, ?> e : sp(c).getAll().entrySet()) {
                if (!keyAllowed(e.getKey(), withData)) continue;
                Object v = e.getValue();
                JSONObject o = new JSONObject();
                if (v instanceof Boolean) { o.put("t", "b"); o.put("v", ((Boolean) v).booleanValue()); }
                else if (v instanceof Integer) { o.put("t", "i"); o.put("v", ((Integer) v).intValue()); }
                else if (v instanceof Long) { o.put("t", "l"); o.put("v", ((Long) v).longValue()); }
                else if (v instanceof Float) { o.put("t", "f"); o.put("v", ((Float) v).doubleValue()); }
                else if (v instanceof String) { o.put("t", "s"); o.put("v", (String) v); }
                else if (v instanceof Set) {
                    JSONArray a = new JSONArray();
                    for (Object x : (Set<?>) v) a.put(String.valueOf(x));
                    o.put("t", "ss");
                    o.put("v", a);
                } else continue;
                ps.put(e.getKey(), o);
            }
            JSONObject root = new JSONObject();
            root.put("app", "ytbg");
            root.put("version", 1);
            root.put("withData", withData);
            root.put("prefs", ps);
            try (OutputStream out = c.getContentResolver().openOutputStream(uri)) {
                if (out == null) return "تعذّر فتح الملف";
                out.write(root.toString(1).getBytes("UTF-8"));
            }
            return null;
        } catch (Throwable e) {
            return "تعذّر التصدير";
        }
    }

    static String importFrom(Context c, Uri uri) {
        String text;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) return "تعذّر فتح الملف";
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 8 * 1024 * 1024) return "الملف كبير جدًا";
            }
            text = bo.toString("UTF-8");
        } catch (Throwable e) {
            return "تعذّر قراءة الملف";
        }
        try {
            JSONObject root = new JSONObject(text);
            if (!"ytbg".equals(root.optString("app"))) return "ليس ملف إعدادات لهذا التطبيق";
            JSONObject ps = root.getJSONObject("prefs");
            SharedPreferences.Editor ed = sp(c).edit();
            Iterator<String> it = ps.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (!keyAllowed(k, root.optBoolean("withData", false))) continue;
                JSONObject o = ps.getJSONObject(k);
                switch (o.optString("t")) {
                    case "b": ed.putBoolean(k, o.getBoolean("v")); break;
                    case "i": ed.putInt(k, o.getInt("v")); break;
                    case "l": ed.putLong(k, o.getLong("v")); break;
                    case "f": ed.putFloat(k, (float) o.getDouble("v")); break;
                    case "s": {
                        String sv = o.getString("v");
                        if (sv.length() <= 2 * 1024 * 1024) ed.putString(k, sv);
                        break;
                    }
                    case "ss": {
                        JSONArray a = o.getJSONArray("v");
                        Set<String> set = new HashSet<>();
                        for (int i = 0; i < a.length() && i < 5000; i++) set.add(a.getString(i));
                        ed.putStringSet(k, set);
                        break;
                    }
                    default: break;
                }
            }
            ed.apply();
            return null;
        } catch (Throwable e) {
            return "الملف غير صالح";
        }
    }
}
