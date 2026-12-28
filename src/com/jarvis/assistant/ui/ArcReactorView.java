package com.jarvis.assistant.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

public class ArcReactorView extends View {
    public enum State { IDLE, VERIFYING, LISTENING, THINKING, VERIFIED, DENIED }

    private State state = State.IDLE;
    private float audioLevel = 0f;
    private float angle = 0f;
    private float pulse = 0f;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public ArcReactorView(Context ctx) {
        super(ctx);
        ringPaint.setStyle(Paint.Style.STROKE);
        fillPaint.setStyle(Paint.Style.FILL);
    }

    public void setState(State s) { this.state = s; invalidate(); }
    public void setAudioLevel(float lvl) { this.audioLevel = Math.max(0f, Math.min(1f, lvl)); invalidate(); }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float baseR = Math.min(getWidth(), getHeight()) * 0.41f;

        float speed = state == State.IDLE ? 0.55f : state == State.THINKING ? 3.0f : state == State.DENIED ? 0.25f : 2.1f;
        angle = (angle + speed) % 360f;
        pulse += state == State.IDLE ? 0.04f : 0.14f;

        int color;
        switch (state) {
            case VERIFYING: color = Color.parseColor("#2979FF"); break;
            case THINKING: color = Color.parseColor("#FFB300"); break;
            case VERIFIED: color = Color.parseColor("#00E676"); break;
            case DENIED: color = Color.parseColor("#FF1744"); break;
            default: color = Color.parseColor("#00E5FF");
        }
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        float breath = (float) (Math.sin(pulse) * 0.5 + 0.5);
        float boost = audioLevel * baseR * 0.18f;

        fillPaint.setShader(new RadialGradient(cx, cy, baseR * 1.15f + boost,
            new int[]{Color.argb(Math.min(190, 75 + (int) (audioLevel * 110)), r, g, b), Color.argb(18, r, g, b), Color.TRANSPARENT},
            new float[]{0.2f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, baseR * 1.15f + boost, fillPaint);
        fillPaint.setShader(null);

        ringPaint.setStrokeWidth(baseR * 0.045f);
        ringPaint.setColor(Color.argb(195, r, g, b));
        float outerR = baseR * 0.94f + boost * 0.35f;
        rect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR);
        for (int i = 0; i < 6; i++) canvas.drawArc(rect, angle + i * 60f, 36f, false, ringPaint);

        float midR = baseR * 0.77f + boost * 0.2f;
        ringPaint.setStrokeWidth(baseR * 0.025f);
        ringPaint.setColor(Color.argb(145, r, g, b));
        rect.set(cx - midR, cy - midR, cx + midR, cy + midR);
        for (int i = 0; i < 12; i++) canvas.drawArc(rect, -angle * 1.3f + i * 30f, 14f, false, ringPaint);

        int ticks = 36;
        ringPaint.setStrokeWidth(baseR * 0.022f);
        ringPaint.setColor(Color.argb(210, r, g, b));
        for (int i = 0; i < ticks; i++) {
            double rad = Math.toRadians(i * (360.0 / ticks) + angle * 0.3);
            float wave = (state == State.LISTENING || state == State.VERIFYING)
                ? 0.05f + audioLevel * 0.22f * (0.4f + 0.6f * Math.abs((float) Math.sin(pulse * 2 + i * 0.8)))
                : 0.03f + breath * 0.025f;
            float inR = baseR * 0.56f, outR = inR + baseR * wave;
            canvas.drawLine(cx + (float) Math.cos(rad) * inR, cy + (float) Math.sin(rad) * inR,
                cx + (float) Math.cos(rad) * outR, cy + (float) Math.sin(rad) * outR, ringPaint);
        }

        float coreR = baseR * (0.36f + breath * 0.035f) + boost * 0.28f;
        fillPaint.setShader(new RadialGradient(cx, cy, coreR,
            new int[]{Color.WHITE, Color.argb(235, r, g, b), Color.argb(60, r, g, b)},
            new float[]{0.05f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, coreR, fillPaint);
        fillPaint.setShader(null);

        ringPaint.setStrokeWidth(baseR * 0.03f);
        ringPaint.setColor(Color.WHITE);
        canvas.drawCircle(cx, cy, coreR * 0.68f, ringPaint);

        postInvalidateOnAnimation();
    }
}
