package com.matrixwall;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import java.util.Random;

/** Плавная заставка: дождь символов, "matrix wall", снизу "pirtech", полоса загрузки. */
final class SplashView extends View {
    static final long DURATION = 3200;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final long start = SystemClock.uptimeMillis();
    private final float[] seed = new float[64];
    private Runnable done;

    SplashView(Context c, Runnable onDone) {
        super(c);
        done = onDone;
        for (int i = 0; i < seed.length; i++) seed[i] = rnd.nextFloat();
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        setClickable(true);
    }

    private static float ease(float x) {
        x = Math.max(0f, Math.min(1f, x));
        return x * x * (3f - 2f * x);
    }

    @Override protected void onDraw(Canvas c) {
        long ms = SystemClock.uptimeMillis() - start;
        float t = ms / 1000f, w = getWidth(), h = getHeight();
        c.drawColor(Color.BLACK);
        float cell = w / 24f;
        p.setTextSize(cell * 0.8f);
        for (int i = 0; i < 24; i++) {
            float head = (seed[i] * h + t * h * (0.25f + seed[i + 24] * 0.45f)) % (h * 1.4f);
            for (int k = 0; k < 14; k++) {
                p.setColor(Color.argb((int) (90 * (1 - k / 14f) * ease(t * 2)), 0, 255, 65));
                char ch = (char) ('0' + (i * 7 + k * 3 + (int) (t * 8)) % 42);
                c.drawText(String.valueOf(ch), i * cell + cell / 2, head - k * cell, p);
            }
        }
        // надпись печатается по буквам, незагаданные буквы "расшифровываются"
        String title = "matrix wall";
        float size = w / 9f;
        p.setTextSize(size);
        float step = p.measureText("m");
        float x = w / 2 - step * (title.length() - 1) / 2f;
        for (int i = 0; i < title.length(); i++) {
            float a = ease((t - 0.2f - i * 0.08f) / 0.45f);
            if (a <= 0 || title.charAt(i) == ' ') continue;
            char ch = a < 0.85f ? (char) ('!' + rnd.nextInt(60)) : title.charAt(i);
            p.setColor(Color.argb((int) (255 * a), 190, 255, 200));
            p.setShadowLayer(size * 0.45f, 0, 0, Color.rgb(0, 255, 65));
            c.drawText(String.valueOf(ch), x + i * step, h * 0.45f + (1 - a) * size, p);
        }
        float sub = ease((t - 1.35f) / 0.7f);
        p.setTextSize(size * 0.5f);
        p.setColor(Color.argb((int) (255 * sub), 0, 255, 65));
        p.setLetterSpacing(0.35f);
        c.drawText("pirtech", w / 2, h * 0.45f + size + (1 - sub) * size * 0.5f, p);
        p.setLetterSpacing(0f);
        p.clearShadowLayer();

        float prog = ease(t / (DURATION / 1000f - 0.3f));
        float bw = w * 0.55f, bx = (w - bw) / 2, by = h * 0.72f, bh = Math.max(4f, w / 160f);
        p.setColor(Color.argb(60, 0, 255, 65));
        c.drawRoundRect(bx, by, bx + bw, by + bh, bh, bh, p);
        p.setColor(Color.rgb(0, 255, 65));
        c.drawRoundRect(bx, by, bx + bw * prog, by + bh, bh, bh, p);
        p.setTextSize(w / 28f);
        c.drawText((int) (prog * 100) + "%", w / 2, by + w / 14f, p);

        if (ms < DURATION) postInvalidateOnAnimation();
        else if (done != null) { post(done); done = null; }
    }
}
