package com.example.ytbg;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * إطار على شكل تلفاز يُرسم حول النافذة العائمة المصغّرة (رسم برمجي بلا صور).
 * وسط الإطار شفاف ليظهر الفيديو، وهوامشه تُحسب من نفس الدوال التي تحدد حجم النافذة،
 * فيبقى الفيديو بنسبة 16:9 داخل الإطار مهما كان الشكل.
 */
public class TvFrame extends View {
    static final String[] NAMES = {
            "بدون إطار", "تلفاز عصري رفيع", "تلفاز قديم (خشبي)",
            "تلفاز بهوائي", "شاشة على حامل", "إطار نيون"};
    static final int COUNT = NAMES.length;
    static final int DEFAULT = 1;

    /** هوامش {يسار، أعلى، يمين، أسفل} كنسبة من عرض النافذة. */
    private static float[] fr(int s) {
        switch (s) {
            case 1: return new float[]{0.022f, 0.022f, 0.022f, 0.052f};
            case 2: return new float[]{0.070f, 0.070f, 0.200f, 0.070f};
            case 3: return new float[]{0.055f, 0.235f, 0.055f, 0.075f};
            case 4: return new float[]{0.018f, 0.018f, 0.018f, 0.125f};
            case 5: return new float[]{0.024f, 0.024f, 0.024f, 0.024f};
            default: return new float[]{0, 0, 0, 0};
        }
    }

    static int[] margins(int s, int w) {
        float[] a = fr(s);
        return new int[]{Math.round(a[0] * w), Math.round(a[1] * w), Math.round(a[2] * w), Math.round(a[3] * w)};
    }

    /** ارتفاع النافذة: منطقة الفيديو 16:9 + هوامش الإطار. */
    static int height(int s, int w) {
        int[] m = margins(s, w);
        int iw = Math.max(1, w - m[0] - m[2]);
        return iw * 9 / 16 + m[1] + m[3];
    }

    private int style = DEFAULT;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public TvFrame(Context c) {
        super(c);
    }

    void setStyle(int s) {
        int n = (s < 0 || s >= COUNT) ? DEFAULT : s;
        if (n != style) {
            style = n;
            invalidate();
        }
    }

    // ---------- أدوات الرسم ----------
    private void ring(Canvas c, RectF outer, float ro, RectF hole, float rh, int color) {
        Path path = new Path();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRoundRect(outer, ro, ro, Path.Direction.CW);
        path.addRoundRect(hole, rh, rh, Path.Direction.CW);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawPath(path, p);
    }

    private void edge(Canvas c, RectF r, float rad, int color, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(color);
        c.drawRoundRect(r, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void dot(Canvas c, float x, float y, float r, int color) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawCircle(x, y, r, p);
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2, int color, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(width);
        p.setColor(color);
        c.drawLine(x1, y1, x2, y2, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static RectF grow(RectF r, float d) {
        return new RectF(r.left - d, r.top - d, r.right + d, r.bottom + d);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (style <= 0 || style >= COUNT) return;
        float W = getWidth(), H = getHeight();
        if (W <= 0 || H <= 0) return;
        int[] m = margins(style, (int) W);
        RectF hole = new RectF(m[0], m[1], W - m[2], H - m[3]);
        switch (style) {
            case 1: modern(c, W, H, hole, m); break;
            case 2: wood(c, W, H, hole, m); break;
            case 3: antenna(c, W, H, hole, m); break;
            case 4: stand(c, W, H, hole, m); break;
            case 5: neon(c, W, H, hole); break;
            default: break;
        }
    }

    /** 1) تلفاز عصري: إطار أسود رفيع مع شريط سفلي وإضاءة تشغيل. */
    private void modern(Canvas c, float W, float H, RectF hole, int[] m) {
        RectF o = new RectF(0, 0, W, H);
        ring(c, o, 0.03f * W, hole, 0.006f * W, 0xFF121212);
        edge(c, grow(o, -0.002f * W), 0.03f * W, 0xFF3A3A3A, 0.004f * W);
        float cy = H - m[3] / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF555555);
        c.drawRoundRect(new RectF(W / 2f - 0.05f * W, cy - 0.004f * W, W / 2f + 0.05f * W, cy + 0.004f * W),
                0.004f * W, 0.004f * W, p);
        dot(c, W - 0.06f * W, cy, 0.007f * W, 0xFFFF3B30);
    }

    /** 2) تلفاز قديم خشبي بشاشة منحنية الزوايا، مع أزرار ومكبّر صوت على اليمين. */
    private void wood(Canvas c, float W, float H, RectF hole, int[] m) {
        RectF o = new RectF(0, 0, W, H);
        float rh = 0.055f * W;
        ring(c, o, 0.05f * W, hole, rh, 0xFF7A5230);
        edge(c, grow(o, -0.003f * W), 0.05f * W, 0xFF4A2F18, 0.006f * W);
        float e = 0.014f * W;
        ring(c, grow(hole, e), rh + e, hole, rh, 0xFF262626);
        float pc = W - m[2] / 2f, kr = m[2] * 0.26f;
        float[] ky = {H * 0.27f, H * 0.47f};
        for (float y : ky) {
            dot(c, pc, y, kr, 0xFFD9D9D9);
            edge(c, new RectF(pc - kr, y - kr, pc + kr, y + kr), kr, 0xFF555555, 0.004f * W);
            line(c, pc, y, pc, y - kr * 0.9f, 0xFF333333, 0.006f * W);
        }
        for (int i = 0; i < 4; i++) {
            float y = H * 0.64f + i * 0.035f * W;
            line(c, pc - m[2] * 0.30f, y, pc + m[2] * 0.30f, y, 0xFF3A2412, 0.006f * W);
        }
    }

    /** 3) تلفاز بهوائي: هيكل بيج وقضيبا هوائي من الأعلى. */
    private void antenna(Canvas c, float W, float H, RectF hole, int[] m) {
        float ay = 0.175f * W;
        RectF body = new RectF(0, ay, W, H);
        float rh = 0.045f * W;
        ring(c, body, 0.05f * W, hole, rh, 0xFFCDBA8E);
        edge(c, grow(body, -0.003f * W), 0.05f * W, 0xFF8C7A52, 0.005f * W);
        float e = 0.012f * W;
        ring(c, grow(hole, e), rh + e, hole, rh, 0xFF3B3B3B);
        float lx = 0.22f * W, rx = 0.78f * W, ty = 0.02f * W;
        line(c, W / 2f, ay, lx, ty, 0xFF2B2B2B, 0.008f * W);
        line(c, W / 2f, ay, rx, ty, 0xFF2B2B2B, 0.008f * W);
        dot(c, lx, ty, 0.011f * W, 0xFF2B2B2B);
        dot(c, rx, ty, 0.011f * W, 0xFF2B2B2B);
        dot(c, W / 2f, ay, 0.032f * W, 0xFF8C7A52);
        float cy = H - m[3] / 2f;
        dot(c, W - 0.07f * W, cy, 0.015f * W, 0xFF3B3B3B);
        dot(c, W - 0.125f * W, cy, 0.015f * W, 0xFF3B3B3B);
    }

    /** 4) شاشة مسطحة على حامل بعنق وقاعدة. */
    private void stand(Canvas c, float W, float H, RectF hole, int[] m) {
        float sh = 0.09f * W, bodyB = H - sh;
        RectF body = new RectF(0, 0, W, bodyB);
        ring(c, body, 0.02f * W, hole, 0.006f * W, 0xFF141414);
        edge(c, grow(body, -0.0015f * W), 0.02f * W, 0xFF3A3A3A, 0.003f * W);
        Path n = new Path();
        n.moveTo(W / 2f - 0.05f * W, bodyB - 0.002f * W);
        n.lineTo(W / 2f + 0.05f * W, bodyB - 0.002f * W);
        n.lineTo(W / 2f + 0.032f * W, H - 0.02f * W);
        n.lineTo(W / 2f - 0.032f * W, H - 0.02f * W);
        n.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF9A9A9A);
        c.drawPath(n, p);
        p.setColor(0xFFB5B5B5);
        c.drawRoundRect(new RectF(W / 2f - 0.16f * W, H - 0.026f * W, W / 2f + 0.16f * W, H),
                0.013f * W, 0.013f * W, p);
        dot(c, W / 2f, bodyB - (m[3] - sh) / 2f, 0.006f * W, 0xFFFF3B30);
    }

    /** 5) إطار نيون متوهج. */
    private void neon(Canvas c, float W, float H, RectF hole) {
        RectF o = new RectF(0, 0, W, H);
        ring(c, o, 0.035f * W, hole, 0.008f * W, 0xFF0A0A12);
        float[] wd = {0.022f, 0.012f, 0.005f};
        int[] al = {40, 110, 255};
        for (int k = 0; k < 3; k++) {
            edge(c, grow(o, -0.012f * W), 0.03f * W, (al[k] << 24) | 0x0000E5FF, wd[k] * W);
        }
        edge(c, grow(hole, 0.003f * W), 0.008f * W, 0xE6FF2BD6, 0.004f * W);
    }
}
