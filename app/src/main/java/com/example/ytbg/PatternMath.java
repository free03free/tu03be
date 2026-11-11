package com.example.ytbg;

import java.security.MessageDigest;
import java.security.SecureRandom;

/** منطق قفل النمط الخالص (بلا واجهة أندرويد). النقاط مرقّمة 0..8 (الصف×3 + العمود). */
final class PatternMath {
    static final int MIN_DOTS = 4;
    private static final int ROUNDS = 10000;

    private PatternMath() { }

    /** النقطة التي يمرّ بها الخط المستقيم بين a وb (مثل 0→2 تمرّ بـ 1)، أو -1 إن لم تكن. */
    static int between(int a, int b) {
        int ra = a / 3, ca = a % 3, rb = b / 3, cb = b % 3;
        int dr = rb - ra, dc = cb - ca;
        if (dr == 0 && dc == 0) return -1;
        if (dr % 2 != 0 || dc % 2 != 0) return -1;
        return ((ra + rb) / 2) * 3 + (ca + cb) / 2;
    }

    /** نص النمط صالح: من 4 إلى 9 أرقام 0..8 بلا تكرار. */
    static boolean valid(String p) {
        if (p == null || p.length() < MIN_DOTS || p.length() > 9) return false;
        boolean[] seen = new boolean[9];
        for (int i = 0; i < p.length(); i++) {
            int d = p.charAt(i) - '0';
            if (d < 0 || d > 8 || seen[d]) return false;
            seen[d] = true;
        }
        return true;
    }

    static byte[] newSalt() {
        byte[] s = new byte[16];
        new SecureRandom().nextBytes(s);
        return s;
    }

    /** SHA-256 مكرر مع ملح عشوائي (النمط فضاؤه صغير، فالحماية الأساسية هي حظر المحاولات). */
    static byte[] hash(byte[] salt, String pattern) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] pat = pattern.getBytes("UTF-8");
            md.update(salt);
            md.update(pat);
            byte[] d = md.digest();
            for (int i = 0; i < ROUNDS; i++) {
                md.reset();
                md.update(d);
                md.update(salt);
                md.update(pat);
                d = md.digest();
            }
            return d;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean matches(byte[] salt, byte[] expected, String pattern) {
        if (salt == null || expected == null || !valid(pattern)) return false;
        return MessageDigest.isEqual(expected, hash(salt, pattern));
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return sb.toString();
    }

    static byte[] unhex(String s) {
        if (s == null || s.length() % 2 != 0) return null;
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            int h = Character.digit(s.charAt(2 * i), 16), l = Character.digit(s.charAt(2 * i + 1), 16);
            if (h < 0 || l < 0) return null;
            b[i] = (byte) (h * 16 + l);
        }
        return b;
    }

    /** مدة الحظر بالمللي ثانية بعد عدد المحاولات الخاطئة المتتالية: 5→30ث، 6→دقيقة، 7→دقيقتان، 8→5د، 9+→15د. */
    static long lockoutMs(int fails) {
        if (fails < 5) return 0;
        switch (fails) {
            case 5: return 30_000L;
            case 6: return 60_000L;
            case 7: return 120_000L;
            case 8: return 300_000L;
            default: return 900_000L;
        }
    }
}
