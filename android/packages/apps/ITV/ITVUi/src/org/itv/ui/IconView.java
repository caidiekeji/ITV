package org.itv.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * Path-drawn vector icon (PRD §9: PNG multi-density or Path self-drawing; VectorDrawable is
 * banned for Android 4.x compatibility). Geometry comes from design/icons/ui/*.svg through
 * the generated {@link PathIcons} table; colour is tinted at runtime with currentColor semantics.
 */
public final class IconView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String name;
    private Path path;
    private int sizePx;

    public IconView(Context c, String iconName, float sizeDp, int color) {
        super(c);
        sizePx = Math.max(1, Itv.dp(c, sizeDp));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(PathIcons.STROKE_WIDTH);
        setColor(color);
        setIcon(iconName);
    }

    public void setColor(int color) {
        paint.setColor(color);
        invalidate();
    }

    public void setIcon(String iconName) {
        this.name = iconName;
        String d = PathIcons.data(iconName);
        if (d == null) {
            path = null;
        } else {
            Path p = new Path();
            final Path fp = p;
            SvgPathParser.parse(d, new SvgPathParser.Sink() {
                @Override
                public void moveTo(float x, float y) {
                    fp.moveTo(x, y);
                }

                @Override
                public void lineTo(float x, float y) {
                    fp.lineTo(x, y);
                }

                @Override
                public void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3) {
                    fp.cubicTo(x1, y1, x2, y2, x3, y3);
                }

                @Override
                public void close() {
                    fp.close();
                }
            });
            path = p;
        }
        invalidate();
    }

    public String iconName() {
        return name;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(sizePx, sizePx);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (path == null) {
            return;
        }
        float scale = sizePx / (float) PathIcons.VIEWBOX;
        canvas.save();
        canvas.translate((sizePx - PathIcons.VIEWBOX * scale) / 2f, (sizePx - PathIcons.VIEWBOX * scale) / 2f);
        canvas.scale(scale, scale);
        canvas.drawPath(path, paint);
        canvas.restore();
    }
}