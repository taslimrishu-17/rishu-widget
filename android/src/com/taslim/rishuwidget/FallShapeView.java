package com.taslim.rishuwidget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

/**
 * One falling study item drawn as a pretty translucent shape — leaf,
 * bubble, petal or blob — with short study text centred inside it.
 * Not a block: the shape itself is the card.
 */
public class FallShapeView extends View {

    private final String shape;
    private final String fallSize;
    private final String main;
    private final String sub;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint detailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint mainPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint subPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    public FallShapeView(Context ctx, String shape, String fallSize,
            String main, String sub) {
        super(ctx);
        this.shape = shape;
        this.fallSize = fallSize == null ? "small" : fallSize;
        this.main = main == null ? "" : main;
        this.sub = sub == null ? "" : sub;

        int fillTop, fillBottom, edge;
        if ("leaf".equals(shape)) {
            fillTop = 0x993FA98A; fillBottom = 0x991E6B57; edge = 0xCC8FE8C8;
        } else if ("petal".equals(shape)) {
            fillTop = 0x99D98AA0; fillBottom = 0x99A34E68; edge = 0xCCF6C3D2;
        } else if ("blob".equals(shape)) {
            fillTop = 0x998A7BE0; fillBottom = 0x99544FA8; edge = 0xCCC4B8F7;
        } else { // bubble
            fillTop = 0x995EAAD6; fillBottom = 0x993A7CA5; edge = 0xCC9AD4F7;
        }
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(fillBottom);
        // Gradient set in onDraw once size is known; stash colours.
        fillPaint.setShader(null);
        setTag(new int[]{fillTop, fillBottom});
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setColor(edge);
        edgePaint.setStrokeWidth(dp(1.4f));
        detailPaint.setStyle(Paint.Style.STROKE);
        detailPaint.setColor(0x88FFFFFF);
        detailPaint.setStrokeWidth(dp(1.1f));
        detailPaint.setStrokeCap(Paint.Cap.ROUND);

        mainPaint.setColor(0xFFFFFFFF);
        mainPaint.setTypeface(Typeface.DEFAULT_BOLD);
        mainPaint.setShadowLayer(dp(2), 0, dp(1), 0xAA000000);
        subPaint.setColor(0xFFEAF6FF);
        subPaint.setShadowLayer(dp(2), 0, dp(1), 0xAA000000);
    }

    /**
     * Suggested size in dp for a shape at a fallSize setting.
     * small (default) is much smaller than before; medium is the old
     * small; tiny is ~80dp wide.
     */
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
        return medium ? new int[]{170, 146} : new int[]{114, 98}; // blob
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

    private Path shapePath(float w, float h) {
        Path p = new Path();
        float i = dp(2); // inset so the edge stroke is not clipped
        if ("leaf".equals(shape)) {
            // Pointed oval leaf, tip at top, stem end at bottom.
            p.moveTo(w * 0.50f, i);
            p.cubicTo(w * 0.92f, h * 0.22f, w * 0.96f, h * 0.62f,
                    w * 0.50f, h - i);
            p.cubicTo(w * 0.04f, h * 0.62f, w * 0.08f, h * 0.22f,
                    w * 0.50f, i);
            p.close();
        } else if ("petal".equals(shape)) {
            // Teardrop petal: point at top, round belly below.
            p.moveTo(w * 0.50f, i);
            p.cubicTo(w * 0.98f, h * 0.42f, w * 0.94f, h * 0.88f,
                    w * 0.50f, h - i);
            p.cubicTo(w * 0.06f, h * 0.88f, w * 0.02f, h * 0.42f,
                    w * 0.50f, i);
            p.close();
        } else if ("blob".equals(shape)) {
            // Soft organic blob.
            p.moveTo(w * 0.52f, i);
            p.cubicTo(w * 0.86f, h * 0.02f, w - i, h * 0.30f,
                    w * 0.94f, h * 0.58f);
            p.cubicTo(w * 0.88f, h * 0.90f, w * 0.62f, h - i,
                    w * 0.40f, h * 0.95f);
            p.cubicTo(w * 0.12f, h * 0.90f, i, h * 0.66f,
                    w * 0.08f, h * 0.40f);
            p.cubicTo(w * 0.14f, h * 0.14f, w * 0.28f, h * 0.04f,
                    w * 0.52f, i);
            p.close();
        } else { // bubble: circle
            float r = Math.min(w, h) / 2f - i;
            p.addCircle(w / 2f, h / 2f, r, Path.Direction.CW);
        }
        return p;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        int[] colours = (int[]) getTag();
        fillPaint.setShader(new LinearGradient(0, 0, w * 0.4f, h,
                colours[0], colours[1], Shader.TileMode.CLAMP));
        Path path = shapePath(w, h);
        canvas.drawPath(path, fillPaint);
        canvas.drawPath(path, edgePaint);

        if ("leaf".equals(shape)) {
            // Centre vein + a few side veins.
            Path vein = new Path();
            vein.moveTo(w * 0.50f, h * 0.06f);
            vein.quadTo(w * 0.54f, h * 0.50f, w * 0.50f, h * 0.94f);
            canvas.drawPath(vein, detailPaint);
            for (int k = 0; k < 3; k++) {
                float y = h * (0.32f + k * 0.18f);
                canvas.drawLine(w * 0.52f, y, w * 0.74f, y - h * 0.07f,
                        detailPaint);
                canvas.drawLine(w * 0.49f, y, w * 0.27f, y - h * 0.07f,
                        detailPaint);
            }
        } else if ("bubble".equals(shape)) {
            // Glass highlight.
            Paint hi = new Paint(Paint.ANTI_ALIAS_FLAG);
            hi.setColor(0x55FFFFFF);
            canvas.save();
            canvas.rotate(-24f, w * 0.34f, h * 0.28f);
            canvas.drawOval(w * 0.20f, h * 0.20f, w * 0.48f, h * 0.36f, hi);
            canvas.restore();
        } else if ("petal".equals(shape)) {
            Path vein = new Path();
            vein.moveTo(w * 0.50f, h * 0.10f);
            vein.quadTo(w * 0.46f, h * 0.55f, w * 0.50f, h * 0.90f);
            canvas.drawPath(vein, detailPaint);
        }

        drawText(canvas, w, h);
    }

    /** Centred main+sub text, auto-shrunk until it fits the shape. */
    private void drawText(Canvas canvas, float w, float h) {
        float textW = w * ("bubble".equals(shape) ? 0.72f
                : "blob".equals(shape) ? 0.70f : 0.64f);
        float maxH = h * 0.62f;
        float mainSp = mainTextSp(fallSize);
        StaticLayout mainLayout = null;
        StaticLayout subLayout = null;
        while (mainSp >= minMainTextSp(fallSize)) {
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
                + ("petal".equals(shape) ? h * 0.05f : 0f);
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
