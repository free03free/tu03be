package com.example.ytbg;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * ريموت الهاتف (مثل YouTube TV) عبر الشبكة المحلية، بأمان مشدّد:
 * - يستمع على عنوان الشبكة المحلية فقط (لا بيانات الجوال)، ويرفض أي عميل ليس من شبكة خاصة.
 * - رمز اقتران عشوائي من 10 رموز (50 بت) يتجدد عند كل تشغيل ولا يُرسَل عبر الشبكة أبدًا.
 * - كل أمر موقّع بـ HMAC-SHA256 بمفتاح مشتق من الرمز (20000 دورة تجزئة)، مع رقم تسلسلي متزايد يمنع الإعادة.
 * - 5 محاولات خاطئة تقفل الريموت 5 دقائق، ويتوقف الخادم وحده بعد 15 دقيقة بلا استخدام.
 * - قائمة أوامر ثابتة فقط، بلا فتح روابط ولا تنفيذ نصوص، وحدود صارمة لحجم الطلب والمهلة والاتصالات المتزامنة.
 */
final class RemoteServer {
    interface Handler { void onCmd(String cmd, String text); }

    static final int ITER = 20000;
    static final long IDLE_MS = 15L * 60 * 1000;
    static final long LOCK_MS = 5L * 60 * 1000;
    private static final String ALPHA = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final Set<String> CMDS = new HashSet<>(Arrays.asList(
            "ping", "up", "down", "left", "right", "ok", "back", "home", "play", "next", "prev", "fwd", "rew",
            "volup", "voldown", "speedup", "speeddown", "like", "dislike", "text", "enter"));

    private static volatile RemoteServer current;

    static RemoteServer current() {
        RemoteServer r = current;
        return r != null && !r.stopped ? r : null;
    }

    final String ip;
    final int port;
    private final String secret;
    private final String nonce;
    private final byte[] key;
    private final byte[] page;
    private final ServerSocket ss;
    private final Handler cb;
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 4, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(8), new ThreadPoolExecutor.AbortPolicy());
    private volatile boolean stopped = false;
    private long lastSeq = 0;
    private int fails = 0;
    private long lockUntil = 0;
    private boolean lockAlert = false;
    private volatile long lastOk = now();

    private static long now() { return System.nanoTime() / 1000000L; }

    private RemoteServer(InetAddress addr, byte[] page, Handler cb, int preferredPort) throws Exception {
        this.ip = addr.getHostAddress();
        this.page = page;
        this.cb = cb;
        SecureRandom rnd = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(ALPHA.charAt(rnd.nextInt(ALPHA.length())));
        this.secret = sb.toString();
        byte[] nb = new byte[8];
        rnd.nextBytes(nb);
        this.nonce = hex(nb);
        this.key = derive(secret);
        ServerSocket s;
        try {
            s = new ServerSocket(preferredPort, 8, addr);
        } catch (Exception e) {
            s = new ServerSocket(0, 8, addr);
        }
        this.ss = s;
        this.port = s.getLocalPort();
    }

    /** يبدأ الخادم على عنوان الشبكة المحلية. يرمي استثناء إن لم توجد شبكة. */
    static RemoteServer start(byte[] page, Handler cb) throws Exception {
        InetAddress a = lanAddress();
        if (a == null) throw new IllegalStateException("no LAN");
        return startOn(a, page, cb, 8765);
    }

    static RemoteServer startOn(InetAddress a, byte[] page, Handler cb, int preferredPort) throws Exception {
        RemoteServer old = current;
        if (old != null) old.stop();
        final RemoteServer r = new RemoteServer(a, page, cb, preferredPort);
        current = r;
        Thread t = new Thread(r::acceptLoop, "rc-accept");
        t.setDaemon(true);
        t.start();
        return r;
    }

    String url() { return "http://" + ip + ":" + port; }

    String code() { return secret.substring(0, 5) + "-" + secret.substring(5); }

    /** الرمز الخام (للاختبار فقط). */
    String rawSecretForTest() { return secret; }

    boolean isStopped() { return stopped; }

    synchronized boolean takeLockAlert() {
        boolean a = lockAlert;
        lockAlert = false;
        return a;
    }

    void stop() {
        stopped = true;
        try { ss.close(); } catch (Exception ignored) { }
        pool.shutdownNow();
        if (current == this) current = null;
    }

    // ------------------------------------------------------------------ شبكة

    static InetAddress lanAddress() {
        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            InetAddress best = null;
            while (en != null && en.hasMoreElements()) {
                NetworkInterface ni = en.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        if (ni.getName().startsWith("wlan")) return a;
                        if (best == null) best = a;
                    }
                }
            }
            return best;
        } catch (Exception e) {
            return null;
        }
    }

    private void acceptLoop() {
        try { ss.setSoTimeout(30000); } catch (Exception ignored) { }
        while (!stopped) {
            try {
                if (now() - lastOk > IDLE_MS) {
                    stop();
                    break;
                }
                final Socket s = ss.accept();
                try {
                    pool.execute(() -> handle(s));
                } catch (RejectedExecutionException re) {
                    try { s.close(); } catch (Exception ignored) { }
                }
            } catch (SocketTimeoutException ste) {
                // نعيد فحص مهلة الخمول
            } catch (Exception e) {
                if (stopped) break;
            }
        }
    }

    // ------------------------------------------------------------------ HTTP

    private void handle(Socket sock) {
        try (Socket s = sock) {
            s.setSoTimeout(3000);
            InetAddress ra = s.getInetAddress();
            if (!(ra.isSiteLocalAddress() || ra.isLinkLocalAddress() || ra.isLoopbackAddress())) return;
            InputStream in = new BufferedInputStream(s.getInputStream(), 4096);
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int st = 0;
            while (head.size() < 8192) {
                int b = in.read();
                if (b < 0) return;
                head.write(b);
                if ((st == 0 || st == 2) && b == '\r') st++;
                else if ((st == 1 || st == 3) && b == '\n') st++;
                else st = 0;
                if (st == 4) break;
            }
            if (st != 4) { write(s, 431, "Request Header Fields Too Large", "text/plain", new byte[0]); return; }
            String[] lines = new String(head.toByteArray(), StandardCharsets.ISO_8859_1).split("\r\n");
            String[] rl = lines[0].split(" ");
            if (rl.length < 2) { write(s, 400, "Bad Request", "text/plain", new byte[0]); return; }
            String method = rl[0], path = rl[1];
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            int clen = 0;
            for (int i = 1; i < lines.length; i++) {
                int c = lines[i].indexOf(':');
                if (c > 0 && lines[i].substring(0, c).trim().equalsIgnoreCase("content-length")) {
                    try { clen = Integer.parseInt(lines[i].substring(c + 1).trim()); } catch (Exception e) { clen = -1; }
                }
            }
            if ("GET".equals(method) && "/".equals(path)) {
                write(s, 200, "OK", "text/html; charset=utf-8", page);
            } else if ("GET".equals(method) && "/hello".equals(path)) {
                long l;
                synchronized (this) { l = lastSeq; }
                write(s, 200, "OK", "application/json", ("{\"n\":\"" + nonce + "\",\"l\":" + l + "}").getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && "/cmd".equals(path)) {
                if (clen < 0 || clen > 2048) { write(s, 413, "Payload Too Large", "text/plain", new byte[0]); return; }
                byte[] body = new byte[clen];
                int off = 0;
                while (off < clen) {
                    int r = in.read(body, off, clen - off);
                    if (r < 0) return;
                    off += r;
                }
                int code = command(new String(body, StandardCharsets.UTF_8));
                write(s, code, code == 200 ? "OK" : "Error", "application/json",
                        (code == 200 ? "{\"ok\":1}" : "{\"ok\":0}").getBytes(StandardCharsets.UTF_8));
            } else {
                write(s, 404, "Not Found", "text/plain", new byte[0]);
            }
        } catch (Exception ignored) {
        }
    }

    private static void write(Socket s, int code, String reason, String type, byte[] body) throws Exception {
        String h = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n"
                + "X-Content-Type-Options: nosniff\r\n"
                + "X-Frame-Options: DENY\r\n"
                + "Referrer-Policy: no-referrer\r\n"
                + "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; "
                + "connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n\r\n";
        OutputStream o = s.getOutputStream();
        o.write(h.getBytes(StandardCharsets.ISO_8859_1));
        o.write(body);
        o.flush();
    }

    // ------------------------------------------------------------------ الأوامر

    private synchronized void fail() {
        fails++;
        if (fails >= 5) {
            fails = 0;
            lockUntil = now() + LOCK_MS;
            lockAlert = true;
        }
    }

    /** يعيد رمز HTTP: 200 نجاح، 400 طلب سيئ، 401 توقيع خاطئ، 409 رقم تسلسلي قديم، 429 مقفل، 410 منتهي. */
    int command(String json) {
        if (stopped) return 410;
        synchronized (this) {
            if (now() < lockUntil) return 429;
        }
        if (now() - lastOk > IDLE_MS) {
            stop();
            return 410;
        }
        Map<String, Object> m = parseFlat(json);
        if (m == null) { fail(); return 400; }
        Object n = m.get("n"), s = m.get("s"), c = m.get("c"), t = m.get("t"), mac = m.get("m");
        if (!(n instanceof String) || !(s instanceof Long) || !(c instanceof String) || !(mac instanceof String)
                || (t != null && !(t instanceof String))) { fail(); return 400; }
        String cmd = (String) c, text = t == null ? "" : (String) t, hm = (String) mac;
        long seq = (Long) s;
        if (!nonce.equals(n) || !CMDS.contains(cmd) || text.length() > 100 || hm.length() != 64 || seq < 0) { fail(); return 400; }
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch < 0x20 || ch == 0x7f) { fail(); return 400; }
        }
        if (("text".equals(cmd)) != !text.isEmpty() && !"ping".equals(cmd)) {
            // text فقط مع أمر text؛ وغيره يجب أن يكون النص فيه فارغًا
            if (!"text".equals(cmd) || text.isEmpty()) { fail(); return 400; }
        }
        byte[] expected;
        try {
            Mac mc = Mac.getInstance("HmacSHA256");
            mc.init(new SecretKeySpec(key, "HmacSHA256"));
            expected = mc.doFinal((nonce + "|" + seq + "|" + cmd + "|" + text).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return 500;
        }
        byte[] given = unhex(hm);
        if (given == null || !MessageDigest.isEqual(expected, given)) { fail(); return 401; }
        synchronized (this) {
            if (seq <= lastSeq) { fail(); return 409; }
            lastSeq = seq;
            fails = 0;
        }
        lastOk = now();
        if (!"ping".equals(cmd)) {
            try { cb.onCmd(cmd, text); } catch (Throwable ignored) { }
        }
        return 200;
    }

    // ------------------------------------------------------------------ أدوات

    static byte[] derive(String secret) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] sb = secret.getBytes(StandardCharsets.UTF_8);
        md.update("ytbg1|".getBytes(StandardCharsets.UTF_8));
        md.update(sb);
        byte[] k = md.digest();
        for (int i = 0; i < ITER; i++) {
            md.update(k);
            md.update(sb);
            k = md.digest();
        }
        return k;
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static byte[] unhex(String s) {
        if (s.length() % 2 != 0) return null;
        byte[] o = new byte[s.length() / 2];
        for (int i = 0; i < o.length; i++) {
            int a = Character.digit(s.charAt(2 * i), 16), b = Character.digit(s.charAt(2 * i + 1), 16);
            if (a < 0 || b < 0) return null;
            o[i] = (byte) (a * 16 + b);
        }
        return o;
    }

    /** محلل JSON مسطّح صغير: كائن واحد قيمه نصوص أو أعداد صحيحة فقط. يعيد null عند أي خلل. */
    static Map<String, Object> parseFlat(String s) {
        if (s == null || s.length() > 2048) return null;
        int[] p = {0};
        Map<String, Object> out = new HashMap<>();
        try {
            ws(s, p);
            if (s.charAt(p[0]++) != '{') return null;
            ws(s, p);
            if (s.charAt(p[0]) == '}') return out;
            while (true) {
                ws(s, p);
                String k = str(s, p);
                ws(s, p);
                if (s.charAt(p[0]++) != ':') return null;
                ws(s, p);
                char c = s.charAt(p[0]);
                Object v;
                if (c == '"') {
                    v = str(s, p);
                } else {
                    int st = p[0];
                    while (p[0] < s.length() && (Character.isDigit(s.charAt(p[0])) || s.charAt(p[0]) == '-')) p[0]++;
                    if (st == p[0] || p[0] - st > 18) return null;
                    v = Long.parseLong(s.substring(st, p[0]));
                }
                if (out.containsKey(k) || out.size() > 12) return null;
                out.put(k, v);
                ws(s, p);
                char d = s.charAt(p[0]++);
                if (d == '}') break;
                if (d != ',') return null;
            }
            ws(s, p);
            return p[0] == s.length() ? out : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void ws(String s, int[] p) {
        while (p[0] < s.length() && " \t\r\n".indexOf(s.charAt(p[0])) >= 0) p[0]++;
    }

    private static String str(String s, int[] p) {
        if (s.charAt(p[0]++) != '"') throw new IllegalArgumentException();
        StringBuilder sb = new StringBuilder();
        while (true) {
            char c = s.charAt(p[0]++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                char e = s.charAt(p[0]++);
                switch (e) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        sb.append((char) Integer.parseInt(s.substring(p[0], p[0] + 4), 16));
                        p[0] += 4;
                        break;
                    default: throw new IllegalArgumentException();
                }
            } else {
                sb.append(c);
            }
        }
    }
}
