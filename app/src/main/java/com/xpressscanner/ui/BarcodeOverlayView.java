package com.xpressscanner.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

public final class BarcodeOverlayView extends View {
    private static final float CORNER_RADIUS = 60f;
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mask = new Path();
    private final RectF guide = new RectF();
    private final Rect target = new Rect();

    public BarcodeOverlayView(Context context) {
        super(context);
        shade.setColor(Color.parseColor("#800B0F1A"));
        frame.setColor(AppColors.color("cardStroke"));
        frame.setStyle(Paint.Style.STROKE);
        frame.setStrokeWidth(6f);
        box.setColor(AppColors.color("accentGreen"));
        box.setStyle(Paint.Style.STROKE);
        box.setStrokeWidth(8f);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        float size = Math.min(w, h) * 0.98f - 5 * getResources().getDisplayMetrics().density;
        guide.set((w - size) / 2, (h - size) / 2, (w + size) / 2, (h + size) / 2);
        mask.reset();
        mask.setFillType(Path.FillType.EVEN_ODD);
        mask.addRect(0, 0, w, h, Path.Direction.CW);
        mask.addRoundRect(guide, CORNER_RADIUS, CORNER_RADIUS, Path.Direction.CW);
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
        canvas.drawRoundRect(guide, CORNER_RADIUS, CORNER_RADIUS, frame);
        if (!target.isEmpty()) {
            canvas.drawRoundRect(target.left, target.top, target.right, target.bottom, 16f, 16f, box);
        }
    }
}
