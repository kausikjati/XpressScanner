package com.xpressscanner.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

public final class BarcodeOverlayView extends View {
    private final float density = getResources().getDisplayMetrics().density;
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint beam = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mask = new Path();
    private final Path brackets = new Path();
    private final RectF guide = new RectF();
    private final RectF outline = new RectF();
    private final Rect target = new Rect();

    public BarcodeOverlayView(Context context) {
        super(context);
        shade.setColor(0x60040913);
        frame.setColor(AppColors.MINT);
        frame.setStyle(Paint.Style.STROKE);
        frame.setStrokeCap(Paint.Cap.ROUND);
        frame.setStrokeWidth(3 * density);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(density);
        edge.setColor(AppColors.LINE);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        float width = Math.min(w * 0.80f, 410 * density);
        float height = Math.max(0, Math.min(width * 0.78f, h - 146 * density));
        float cy = h / 2f - 6 * density;
        guide.set((w - width) / 2, cy - height / 2, (w + width) / 2, cy + height / 2);
        float arm = Math.min(36 * density, height * 0.32f);
        float radius = Math.min(18 * density, arm);
        mask.reset();
        mask.setFillType(Path.FillType.EVEN_ODD);
        mask.addRect(0, 0, w, h, Path.Direction.CW);
        mask.addRoundRect(guide, radius, radius, Path.Direction.CW);
        outline.set(0, 0, w, h);
        brackets.reset();
        for (int x : new int[]{-1, 1}) {
            for (int y : new int[]{-1, 1}) {
                float px = x == 1 ? guide.left : guide.right;
                float py = y == 1 ? guide.top : guide.bottom;
                brackets.moveTo(px + x * arm, py);
                brackets.lineTo(px + x * radius, py);
                brackets.quadTo(px, py, px, py + y * radius);
                brackets.lineTo(px, py + y * arm);
            }
        }
        beam.setShader(new LinearGradient(guide.left, cy, guide.right, cy,
                new int[]{0x0063F3CB, 0xDB63F3CB, 0x0063F3CB}, null, Shader.TileMode.CLAMP));
        target.setEmpty();
    }

    /** MlKitAnalyzer already applies sensor rotation and PreviewView's center crop. */
    public void showTarget(Rect bounds) {
        if (bounds == null) {
            if (target.isEmpty()) return;
            target.setEmpty();
        } else {
            if (target.equals(bounds)) return;
            target.set(bounds);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawPath(mask, shade);
        canvas.drawRoundRect(outline, 26 * density, 26 * density, edge);
        if (target.isEmpty() && !guide.isEmpty()) {
            canvas.drawPath(brackets, frame);
            float cy = guide.centerY();
            canvas.drawRect(guide.left, cy - density, guide.right, cy + density, beam);
        } else if (!target.isEmpty()) {
            canvas.drawRoundRect(target.left, target.top, target.right, target.bottom,
                    8 * density, 8 * density, frame);
        }
    }
}
