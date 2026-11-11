package com.example.ytbg;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** لوحة نمط 3×3 بنفس طريقة قفل الهاتف: اسحب الإصبع على النقاط دون رفعه. */
final class PatternView extends View {
    interface Listener {
        /** يُستدعى عند رفع الإصبع، والنمط نص أرقام النقاط (مثل "0124"). */
        void onPattern(String pattern);
    }

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] order = new int[9];
    private final boolean[] used = new boolean[9];
    private int count = 0;
    private float fx, fy;
    private boolean drawing = false;
    private boolean error = false;
    private boolean errorHold = false;
    private boolean inputOn = true;
    private int colNormal = 0xFF9BA3B1, colActive = 0xFFE5384D, colError = 0xFFFF3B30;
    private float cell, ox, oy;
    private Listener listener;

    private final Runnable afterError = new Runnable() {
        @Override
        public void run() {
            errorHold = false;
            clear();
        }
    };

    PatternView(Context c) {
        super(c);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        setContentDescription("لوحة رسم النمط");
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setColors(int normal, int active, int err) {
        colNormal = normal;
        colActive = active;
        colError = err;
        invalidate();
    }

    /** يمنع/يسمح بالرسم (مثلًا أثناء حظر المحاولات). */
    void setInputEnabled(boolean on) {
        inputOn = on;
        if (!on) clear();
    }

    /** يمسح النمط المرسوم. */
    void clear() {
        removeCallbacks(afterError);
        errorHold = false;
        error = false;
        drawing = false;
        count = 0;
        for (int i = 0; i < 9; i++) used[i] = false;
        invalidate();
    }

    /** يُظهر النمط بالأحمر لحظة ثم يمسحه. */
    void showError() {
        drawing = false;
        error = true;
        errorHold = true;
        invalidate();
        removeCallbacks(afterError);
        postDelayed(afterError, 700);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(afterError);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        cell = Math.min(w, h) / 3f;
        ox = (w - 3 * cell) / 2f;
        oy = (h - 3 * cell) / 2f;
    }

    private float cx(int i) {
        return ox + cell * (i % 3 + 0.5f);
    }

    private float cy(int i) {
        return oy + cell * (i / 3 + 0.5f);
    }

    private void add(int i) {
        used[i] = true;
        order[count++] = i;
        try {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        } catch (Throwable ignored) { }
    }

    private void hit(float x, float y) {
        if (count >= 9) return;
        float r = cell * 0.32f;
        for (int i = 0; i < 9; i++) {
            if (used[i]) continue;
            float dx = x - cx(i), dy = y - cy(i);
            if (dx * dx + dy * dy > r * r) continue;
            if (count > 0) {
                int mid = PatternMath.between(order[count - 1], i);
                if (mid >= 0 && !used[mid]) add(mid);   // الخط يمرّ بنقطة لم تُحدَّد: تُحدَّد تلقائيًا كما في النظام
            }
            add(i);
            return;
        }
    }

    private String encode() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) sb.append((char) ('0' + order[i]));
        return sb.toString();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!inputOn || errorHold) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                clear();
                drawing = true;
                fx = e.getX();
                fy = e.getY();
                hit(fx, fy);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!drawing) return true;
                for (int i = 0; i < e.getHistorySize(); i++) hit(e.getHistoricalX(i), e.getHistoricalY(i));
                fx = e.getX();
                fy = e.getY();
                hit(fx, fy);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (!drawing) return true;
                drawing = false;
                invalidate();
                if (count > 0 && listener != null) listener.onPattern(encode());
                return true;
            case MotionEvent.ACTION_CANCEL:
                clear();
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int lineCol = error ? colError : colActive;
        linePaint.setColor(lineCol);
        linePaint.setAlpha(170);
        linePaint.setStrokeWidth(cell * 0.07f);
        for (int i = 0; i + 1 < count; i++) {
            c.drawLine(cx(order[i]), cy(order[i]), cx(order[i + 1]), cy(order[i + 1]), linePaint);
        }
        if (drawing && count > 0 && !error) {
            c.drawLine(cx(order[count - 1]), cy(order[count - 1]), fx, fy, linePaint);
        }
        for (int i = 0; i < 9; i++) {
            if (used[i]) {
                dotPaint.setColor(lineCol);
                dotPaint.setAlpha(60);
                c.drawCircle(cx(i), cy(i), cell * 0.26f, dotPaint);
                dotPaint.setColor(lineCol);
                dotPaint.setAlpha(255);
                c.drawCircle(cx(i), cy(i), cell * 0.11f, dotPaint);
            } else {
                dotPaint.setColor(colNormal);
                dotPaint.setAlpha(255);
                c.drawCircle(cx(i), cy(i), cell * 0.08f, dotPaint);
            }
        }
    }
}
