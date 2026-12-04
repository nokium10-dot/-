package com.matrixwall;

import android.graphics.*;
import android.hardware.*;
import java.util.Random;

/** Новые сцены (стили 16+), датчик наклона и эффекты поверх обоев. */
final class Fx implements SensorEventListener {
    static final int FIRST = 16;
    private static final String CH = "01ABCDEF$#%&*<>+=";
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fx = new Paint();
    private final Random rnd = new Random();
    private final float[] s = new float[1200];
    private final float[] drop = new float[600];        // x,y,vx,vy
    private final float[] tapX = new float[8], tapY = new float[8], tapT = new float[8];
    private int nextTap;
    private float rawX, rawY = 0.6f, tx, ty = 0.6f, spin, time;
    private float w, h;
    private int main = Color.GREEN, hi = Color.WHITE;
    private SensorManager sm;

    Fx() {
        for (int i = 0; i < s.length; i++) s[i] = rnd.nextFloat();
        for (int i = 0; i < drop.length; i += 4) { drop[i] = rnd.nextFloat(); drop[i + 1] = rnd.nextFloat(); }
        for (int i = 0; i < tapT.length; i++) tapT[i] = -10;
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
    }

    void start(SensorManager m) {
        stop();
        sm = m;
        if (m == null) return;
        Sensor g = m.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (g == null) g = m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (g != null) m.registerListener(this, g, SensorManager.SENSOR_DELAY_GAME);
        Sensor gy = m.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (gy != null) m.registerListener(this, gy, SensorManager.SENSOR_DELAY_GAME);
    }

    void stop() {
        if (sm != null) sm.unregisterListener(this);
        sm = null;
    }

    @Override public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            spin = Math.max(-6f, Math.min(6f, spin + e.values[1] * 0.08f));
        } else {
            rawX = Math.max(-1f, Math.min(1f, -e.values[0] / 9.81f));
            rawY = Math.max(-1f, Math.min(1f, e.values[1] / 9.81f));
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    void tap(float x, float y) {
        tapX[nextTap] = x; tapY[nextTap] = y; tapT[nextTap] = time;
        nextTap = (nextTap + 1) % tapT.length;
    }

    void update(float dt) {
        time += dt;
        float k = Math.min(1f, dt * 6f);
        tx += (rawX - tx) * k;
        ty += (rawY - ty) * k;
        spin *= Math.max(0f, 1f - dt * 0.8f);
    }

    private void glyph(Canvas c, int i, float x, float y, float size, int alpha, boolean bright) {
        p.setColor(bright ? hi : main);
        p.setAlpha(Math.max(0, Math.min(255, alpha)));
        p.setTextSize(size);
        c.drawText(CH, i % CH.length(), i % CH.length() + 1, x, y, p);
    }

    void draw(Canvas c, int style, int w, int h, int main, int hi, float dt, float speed) {
        this.w = w; this.h = h; this.main = main; this.hi = hi;
        float base = Math.min(w, h), unit = base / 36f, mx = w / 2f, my = h * 0.46f;
        switch (style - FIRST) {
            case 0: // гиро-параллакс: три слоя глубины
                for (int i = 0; i < 270; i++) {
                    float d = 0.25f + (i % 3) * 0.37f;
                    float x = mod(s[i] * w + tx * w * 0.35f * d, w);
                    float y = mod(s[i + 300] * h + time * 90 * d * speed + (ty - 0.6f) * h * 0.2f * d, h);
                    glyph(c, i, x, y, unit * (0.5f + d), (int) (60 + 195 * d), d > 0.9f);
                }
                break;
            case 1: // гиро-сфера
                float yaw = time * 0.4f * speed + tx * 2.5f + spin * 0.3f, pit = (ty - 0.6f) * 1.8f;
                for (int i = 0; i < 280; i++) {
                    float v = 1 - 2 * (i + 0.5f) / 280f, r = (float) Math.sqrt(1 - v * v);
                    float a = i * 2.39996f + yaw;
                    float x = r * (float) Math.cos(a), z = r * (float) Math.sin(a);
                    float y = v * (float) Math.cos(pit) - z * (float) Math.sin(pit);
                    float z2 = v * (float) Math.sin(pit) + z * (float) Math.cos(pit);
                    float near = (1 - z2) / 2;
                    glyph(c, i, mx + x * base * 0.38f, my + y * base * 0.38f,
                            unit * (0.5f + near), (int) (45 + 210 * near), near > 0.9f);
                }
                break;
            case 2: // гиро-гравитация: символы текут туда, куда наклонён телефон
                for (int i = 0; i < drop.length; i += 4) {
                    drop[i + 2] = (drop[i + 2] + (tx * 2.2f + (s[i] - 0.5f) * 0.4f) * dt) * 0.99f;
                    drop[i + 3] = (drop[i + 3] + (ty * 2.2f + (s[i + 1] - 0.5f) * 0.4f) * dt) * 0.99f;
                    drop[i] += drop[i + 2] * dt;
                    drop[i + 1] += drop[i + 3] * dt * w / h;
                    for (int a = 0; a < 2; a++) {
                        if (drop[i + a] < 0 || drop[i + a] > 1) {
                            drop[i + a] = Math.max(0, Math.min(1, drop[i + a]));
                            drop[i + 2 + a] *= -0.5f;
                        }
                    }
                    glyph(c, i / 4, drop[i] * w, drop[i + 1] * h, unit * 1.1f, 230, i % 36 == 0);
                }
                break;
            case 3: // ДНК
                for (int i = 0; i < 46; i++) {
                    float y = h * 0.08f + i * h * 0.84f / 46f;
                    float a = i * 0.32f + time * 1.4f * speed + tx * 3;
                    float x1 = mx + (float) Math.sin(a) * base * 0.28f, x2 = 2 * mx - x1;
                    float n = ((float) Math.cos(a) + 1) / 2;
                    if (i % 3 == 0) for (int k = 1; k < 7; k++)
                        glyph(c, i + k, x1 + (x2 - x1) * k / 7f, y, unit * 0.65f, 80, false);
                    glyph(c, i, x1, y, unit * (0.8f + n), (int) (80 + 175 * n), n > 0.9f);
                    glyph(c, i + 5, x2, y, unit * (1.8f - n), (int) (255 - 175 * n), n < 0.1f);
                }
                break;
            case 4: // фейерверк
                for (int b = 0; b < 5; b++) {
                    float q = time * 0.45f * speed + b * 0.2f;
                    float life = q - (float) Math.floor(q);
                    int n = ((int) q * 17 + b * 41) % 500;
                    float cx = (0.15f + 0.7f * s[n]) * w, cy = (0.15f + 0.5f * s[n + 500]) * h;
                    for (int i = 0; i < 54; i++) {
                        float a = i * 2.39996f;
                        float r = base * 0.34f * (1 - (1 - life) * (1 - life)) * (0.4f + 0.6f * s[i]);
                        glyph(c, i, cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r + life * life * base * 0.15f,
                                unit * (1.3f - life), (int) (255 * (1 - life)), life < 0.25f);
                    }
                }
                break;
            default: // часы
                java.util.Calendar now = java.util.Calendar.getInstance();
                for (int i = 0; i < 60; i++) {
                    double a = i * Math.PI / 30 - Math.PI / 2;
                    boolean on = i <= now.get(java.util.Calendar.SECOND);
                    glyph(c, i + (int) time, mx + (float) Math.cos(a) * base * 0.42f + tx * unit,
                            my + (float) Math.sin(a) * base * 0.42f, unit, on ? 255 : 55, on && i % 5 == 0);
                }
                p.setColor(hi);
                p.setTextSize(base * 0.17f);
                p.setShadowLayer(unit, 0, 0, main);
                c.drawText(String.format(java.util.Locale.US, "%02d:%02d",
                        now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE)),
                        mx, my + base * 0.06f, p);
                p.clearShadowLayer();
        }
    }

    private static float mod(float a, float m) { return ((a % m) + m) % m; }

    /** Эффекты поверх любой сцены. */
    void overlay(Canvas c, int w, int h, int main, int hi, boolean touch, boolean scan) {
        this.main = main; this.hi = hi;
        float base = Math.min(w, h);
        if (touch) for (int j = 0; j < tapT.length; j++) {
            float life = (time - tapT[j]) / 1.1f;
            if (life < 0 || life >= 1) continue;
            float r = base * 0.3f * (1 - (1 - life) * (1 - life));
            for (int i = 0; i < 24; i++) {
                float a = i * 0.2618f + life;
                glyph(c, i + j, tapX[j] + (float) Math.cos(a) * r, tapY[j] + (float) Math.sin(a) * r,
                        base / 30f, (int) (255 * (1 - life)), i % 4 == 0);
            }
        }
        if (scan) {
            fx.setColor(Color.argb(70, 0, 0, 0));
            for (int y = 0; y < h; y += 6) c.drawRect(0, y, w, y + 2, fx);
            float y = (time * h * 0.22f) % h;
            fx.setColor(main);
            for (int k = 0; k < 8; k++) {
                fx.setAlpha(4 + k * 4);
                c.drawRect(0, y + k * 8, w, y + k * 8 + 8, fx);
            }
        }
    }
}
