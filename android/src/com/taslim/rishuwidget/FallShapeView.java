package com.taslim.rishuwidget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

/**
 * One falling study item drawn as a pretty translucent shape — a real
 * leaf, a glossy soap bubble, a rose petal or a small flower — with
 * short study text centred inside it. Not a block: the shape itself
 * is the card. ("blob" is accepted as a legacy alias for flower.)
 */
public class FallShapeView extends View {

    private final String shape;
    private final String fallSize;
    private final String main;
    private final String sub;
    private final float textScale;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint detailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint mainPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint subPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    public FallShapeView(Context ctx, String shape, String fallSize,
            String main, String sub) {
        this(ctx, shape, fallSize, main, sub, 1f);
    }

    public FallShapeView(Context ctx, String shape, String fallSize,
            String main, String sub, float textScale) {
        super(ctx);
        this.shape = "blob".equals(shape) ? "flower" : shape;
        this.fallSize = fallSize == null ? "small" : fallSize;
        this.main = main == null ? "" : main;
        this.sub = sub == null ? "" : sub;
        this.textScale = textScale <= 0f ? 1f : textScale;

        fillPaint.setStyle(Paint.Style.FILL);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(dp(1.3f));
        edgePaint.setStrokeCap(Paint.Cap.ROUND);
        detailPaint.setStyle(Paint.Style.STROKE);
        detailPaint.setStrokeCap(Paint.Cap.ROUND);

        mainPaint.setColor(0xFFFFFFFF);
        mainPaint.setTypeface(Typeface.DEFAULT_BOLD);
        mainPaint.setShadowLayer(dp(2), 0, dp(1), 0xAA000000);
        subPaint.setColor(0xFFEAF6FF);
        subPaint.setShadowLayer(dp(2), 0, dp(1), 0xAA000000);
    }

    /** Suggested size in dp for a shape at a fallSize setting. */
    public static int[] sizeDp(String shape, String fallSize) {
        boolean tiny = "tiny".equals(fallSize);
        boolean medium = "medium".equals(fallSize);
        if ("leaf".equals(shape) || "petal".equals(shape)) {
            if (tiny) return new int[]{80, 100};
            return medium ? new int[]{148, 182} : new int[]{98, 122};
        }
        if ("bubble".equals(shape)) {
            if (tiny) return new int[]{84, 84};
            return medium ? new int[]{164, 164} : new int[]{108, 108};
        }
        if (tiny) return new int[]{88, 76};
        return medium ? new int[]{170, 146} : new int[]{114, 98}; // flower
    }

    /** Main-text start size in sp for a fallSize (auto-shrinks to fit). */
    public static float mainTextSp(String fallSize) {
        if ("tiny".equals(fallSize)) return 11.5f;
        return "medium".equals(fallSize) ? 15f : 13f;
    }

    /** Smallest main-text size in sp the auto-shrink may reach. */
    public static float minMainTextSp(String fallSize) {
        if ("tiny".equals(fallSize)) return 8.5f;
        return "medium".equals(fallSize) ? 10.5f : 9.5f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        if ("leaf".equals(shape)) drawLeaf(canvas, w, h);
        else if ("petal".equals(shape)) drawPetal(canvas, w, h);
        else if ("flower".equals(shape)) drawFlower(canvas, w, h);
        else drawBubble(canvas, w, h);
        drawText(canvas, w, h);
    }

    // ---- Leaf: asymmetric, tip top-right, stem bottom-left --------
    private Path leafPath(float w, float h) {
        Path p = new Path();
        p.moveTo(w * 0.80f, h * 0.03f);                    // pointed tip
        // Right edge sweeping down to the rounded base.
        p.cubicTo(w * 0.98f, h * 0.30f, w * 0.88f, h * 0.68f,
                w * 0.42f, h * 0.87f);
        // Left edge bulging out, back up to the tip.
        p.cubicTo(w * 0.10f, h * 0.80f, w * 0.02f, h * 0.42f,
                w * 0.30f, h * 0.18f);
        p.cubicTo(w * 0.48f, h * 0.05f, w * 0.66f, h * 0.02f,
                w * 0.80f, h * 0.03f);
        p.close();
        return p;
    }

    private void drawLeaf(Canvas canvas, float w, float h) {
        Path leaf = leafPath(w, h);
        fillPaint.setShader(new LinearGradient(w * 0.85f, 0, w * 0.15f, h,
                0xB87ED492, 0xB8125C46, Shader.TileMode.CLAMP));
        canvas.drawPath(leaf, fillPaint);

        // Soft light wash on the upper-left of the blade.
        canvas.save();
        canvas.clipPath(leaf);
        Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
        wash.setColor(0x30FFFFFF);
        canvas.save();
        canvas.rotate(-28f, w * 0.34f, h * 0.30f);
        canvas.drawOval(w * 0.02f, h * 0.12f, w * 0.62f, h * 0.44f, wash);
        canvas.restore();
        canvas.restore();

        edgePaint.setColor(0xD9B9F2CE);
        canvas.drawPath(leaf, edgePaint);

        // Curved centre vein, base to tip.
        detailPaint.setColor(0xBFEAFFF2);
        detailPaint.setStrokeWidth(dp(1.6f));
        Path vein = new Path();
        vein.moveTo(w * 0.42f, h * 0.87f);
        vein.cubicTo(w * 0.50f, h * 0.58f, w * 0.62f, h * 0.30f,
                w * 0.79f, h * 0.05f);
        canvas.drawPath(vein, detailPaint);

        // Delicate curved side veins branching off the centre vein.
        detailPaint.setStrokeWidth(dp(0.9f));
        for (int k = 0; k < 6; k++) {
            float t = 0.16f + k * 0.13f;             // along the vein
            float vx = w * (0.42f + 0.37f * t * t + 0.06f * t);
            float vy = h * (0.87f - 0.82f * t);
            float len = w * 0.30f * (1f - Math.abs(t - 0.45f));
            int alpha = 0x8C - k * 0x0A;
            detailPaint.setColor((alpha << 24) | 0xEAFFF2);
            Path right = new Path();
            right.moveTo(vx, vy);
            right.quadTo(vx + len * 0.55f, vy - h * 0.015f,
                    vx + len, vy - h * 0.075f);
            canvas.drawPath(right, detailPaint);
            Path left = new Path();
            left.moveTo(vx, vy);
            left.quadTo(vx - len * 0.60f, vy + h * 0.01f,
                    vx - len * 1.05f, vy - h * 0.045f);
            canvas.drawPath(left, detailPaint);
        }

        // Little stem curving out of the base.
        detailPaint.setColor(0xCC2E7D5B);
        detailPaint.setStrokeWidth(dp(2.4f));
        Path stem = new Path();
        stem.moveTo(w * 0.42f, h * 0.87f);
        stem.quadTo(w * 0.34f, h * 0.95f, w * 0.26f, h * 0.99f);
        canvas.drawPath(stem, detailPaint);
    }

    // ---- Petal: rounded notched top, narrowing base ---------------
    private Path petalPath(float w, float h, float inset) {
        float cx = w / 2f;
        float top = h * 0.05f + inset;
        float base = h * 0.96f - inset;
        float half = w * 0.44f - inset;
        Path p = new Path();
        p.moveTo(cx, base);                                   // base point
        p.cubicTo(cx - half * 1.05f, h * 0.72f, cx - half, h * 0.34f,
                cx - half * 0.62f, top + h * 0.06f);          // left side
        p.cubicTo(cx - half * 0.34f, top - h * 0.02f,
                cx - half * 0.12f, top + h * 0.045f,
                cx, top + h * 0.075f);                        // notch dip
        p.cubicTo(cx + half * 0.12f, top + h * 0.045f,
                cx + half * 0.34f, top - h * 0.02f,
                cx + half * 0.62f, top + h * 0.06f);          // right top
        p.cubicTo(cx + half, h * 0.34f, cx + half * 1.05f, h * 0.72f,
                cx, base);                                    // right side
        p.close();
        return p;
    }

    private void drawPetal(Canvas canvas, float w, float h) {
        Path petal = petalPath(w, h, 0f);
        fillPaint.setShader(new LinearGradient(0, 0, 0, h,
                0xC8F9CFDD, 0xB8C94F73, Shader.TileMode.CLAMP));
        canvas.drawPath(petal, fillPaint);

        // Inner petal layer, lighter, for depth.
        Path inner = petalPath(w, h, dp(9));
        fillPaint.setShader(new LinearGradient(0, h * 0.1f, 0, h,
                0x66FFF0F5, 0x33E88CA8, Shader.TileMode.CLAMP));
        canvas.drawPath(inner, fillPaint);

        edgePaint.setColor(0xE6FFD9E4);
        canvas.drawPath(petal, edgePaint);

        // Faint centre crease.
        detailPaint.setColor(0x73FFFFFF);
        detailPaint.setStrokeWidth(dp(1.1f));
        Path crease = new Path();
        crease.moveTo(w * 0.50f, h * 0.16f);
        crease.cubicTo(w * 0.47f, h * 0.45f, w * 0.47f, h * 0.72f,
                w * 0.50f, h * 0.92f);
        canvas.drawPath(crease, detailPaint);
        // Two whisper veins fanning from the base.
        detailPaint.setColor(0x40FFFFFF);
        detailPaint.setStrokeWidth(dp(0.8f));
        for (int s = -1; s <= 1; s += 2) {
            Path fan = new Path();
            fan.moveTo(w * 0.50f, h * 0.92f);
            fan.quadTo(w * (0.50f + s * 0.20f), h * 0.60f,
                    w * (0.50f + s * 0.30f), h * 0.30f);
            canvas.drawPath(fan, detailPaint);
        }
    }

    // ---- Bubble: glossy soap bubble -------------------------------
    private void drawBubble(Canvas canvas, float w, float h) {
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) / 2f - dp(2);
        fillPaint.setShader(new RadialGradient(cx - r * 0.35f, cy - r * 0.4f,
                r * 1.55f,
                new int[]{0x59EAF8FF, 0x4D8FCBF2, 0x663A7CA5},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, r, fillPaint);

        // Rainbow-ish rim: sky arc + gold arc.
        RectF rim = new RectF(cx - r, cy - r, cx + r, cy + r);
        edgePaint.setStrokeWidth(dp(1.6f));
        edgePaint.setColor(0xCCBEE9FF);
        canvas.drawArc(rim, 140f, 190f, false, edgePaint);
        edgePaint.setColor(0xB3F2C98A);
        canvas.drawArc(rim, -40f, 150f, false, edgePaint);
        edgePaint.setStrokeWidth(dp(1.3f));

        // Big soft highlight.
        Paint hi = new Paint(Paint.ANTI_ALIAS_FLAG);
        hi.setColor(0x66FFFFFF);
        canvas.save();
        canvas.rotate(-26f, cx - r * 0.42f, cy - r * 0.48f);
        canvas.drawOval(cx - r * 0.72f, cy - r * 0.66f,
                cx - r * 0.14f, cy - r * 0.34f, hi);
        canvas.restore();
        hi.setColor(0x99FFFFFF);
        canvas.drawCircle(cx - r * 0.52f, cy - r * 0.58f, r * 0.07f, hi);

        // Small four-point sparkle, lower right.
        float sx = cx + r * 0.52f, sy = cy + r * 0.42f, s = r * 0.16f;
        Path spark = new Path();
        spark.moveTo(sx, sy - s);
        spark.quadTo(sx, sy, sx + s, sy);
        spark.quadTo(sx, sy, sx, sy + s);
        spark.quadTo(sx, sy, sx - s, sy);
        spark.quadTo(sx, sy, sx, sy - s);
        spark.close();
        hi.setColor(0xCCFFFFFF);
        canvas.drawPath(spark, hi);
    }

    // ---- Flower: five petals around a gold centre -----------------
    private void drawFlower(Canvas canvas, float w, float h) {
        float cx = w / 2f, cy = h / 2f;
        float len = Math.min(w, h) * 0.47f;
        int[] petalCols = {0xB8F2A7C3, 0xB8C4A7F2, 0xB8F7C8A7,
                0xB8A7D8F2, 0xB8F2A7C3};
        for (int k = 0; k < 5; k++) {
            canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate(k * 72f - 90f);
            Path petal = new Path();
            petal.moveTo(0, 0);
            petal.cubicTo(len * 0.42f, -len * 0.30f, len * 0.95f,
                    -len * 0.34f, len, 0);
            petal.cubicTo(len * 0.95f, len * 0.34f, len * 0.42f,
                    len * 0.30f, 0, 0);
            petal.close();
            fillPaint.setShader(new LinearGradient(0, 0, len, 0,
                    0xCCFFF3F8, petalCols[k], Shader.TileMode.CLAMP));
            canvas.drawPath(petal, fillPaint);
            edgePaint.setColor(0x99FFFFFF);
            edgePaint.setStrokeWidth(dp(0.9f));
            canvas.drawPath(petal, edgePaint);
            detailPaint.setColor(0x59FFFFFF);
            detailPaint.setStrokeWidth(dp(0.8f));
            canvas.drawLine(len * 0.12f, 0, len * 0.86f, 0, detailPaint);
            canvas.restore();
        }
        edgePaint.setStrokeWidth(dp(1.3f));
        // Soft dark disc behind the text, then gold centre ring.
        Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        disc.setColor(0x59402A4D);
        canvas.drawCircle(cx, cy, len * 0.62f, disc);
        fillPaint.setShader(new RadialGradient(cx, cy, len * 0.30f,
                0xE6FFE3A3, 0xCCF2B84B, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, len * 0.27f, fillPaint);
        disc.setColor(0x8CB97A1E);
        for (int k = 0; k < 7; k++) {
            double a = k * Math.PI * 2 / 7;
            canvas.drawCircle(cx + (float) Math.cos(a) * len * 0.15f,
                    cy + (float) Math.sin(a) * len * 0.15f,
                    dp(1.3f), disc);
        }
    }

    /** Centred main+sub text, auto-shrunk until it fits the shape. */
    private void drawText(Canvas canvas, float w, float h) {
        float textW = w * ("bubble".equals(shape) ? 0.72f
                : "flower".equals(shape) ? 0.66f : 0.62f);
        float maxH = h * 0.62f;
        float mainSp = mainTextSp(fallSize) * textScale;
        StaticLayout mainLayout = null;
        StaticLayout subLayout = null;
        while (mainSp >= minMainTextSp(fallSize) * textScale) {
            mainPaint.setTextSize(sp(mainSp));
            subPaint.setTextSize(sp(mainSp - 2f));
            mainLayout = layout(main, mainPaint, (int) textW);
            subLayout = sub.trim().isEmpty() ? null
                    : layout(sub, subPaint, (int) textW);
            int total = mainLayout.getHeight()
                    + (subLayout == null ? 0 : subLayout.getHeight() + dp(3));
            if (total <= maxH) break;
            mainSp -= 0.5f;
        }
        int total = mainLayout.getHeight()
                + (subLayout == null ? 0 : subLayout.getHeight() + dp(3));
        float y = (h - total) / 2f
                + ("petal".equals(shape) ? h * 0.04f : 0f);
        canvas.save();
        canvas.translate((w - textW) / 2f, y);
        mainLayout.draw(canvas);
        if (subLayout != null) {
            canvas.translate(0, mainLayout.getHeight() + dp(3));
            subLayout.draw(canvas);
        }
        canvas.restore();
    }

    private StaticLayout layout(String text, TextPaint paint, int width) {
        return StaticLayout.Builder
                .obtain(text, 0, text.length(), paint, Math.max(10, width))
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.2f)
                .setIncludePad(true)
                .build();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }
}
