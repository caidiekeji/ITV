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
 *
 * <p>The view is always a square of {@code sizeDp}. {@link #drawCentered} draws the glyph so its
 * stroked ink (not the 24x24 viewBox) is centred on a given point: several icons have ink that is
 * taller/wider than the grid (gear 20.4, network 12.35 tall, chevron right of centre) and a plain
 * centred box left them visibly off-centre inside cards.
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
        Itv.noFocusHighlight(this);
    }

    /** 24-grid optical shift that puts the stroked ink centre on the square box centre. */
    float[] inkShift() {
        return IconInk.shiftFor(path, PathIcons.STROKE_WIDTH);
    }

    /** Size in pixels of the square box this icon is measured/drawn in. */
    int sizePx() {
        return sizePx;
    }

    /**
     * Draws the glyph with its stroked ink centred on ({@code centerX}, {@code centerY}) in the
     * canvas' current coordinate space: the glyph is shifted by {@link IconInk} and scaled so the
     * 24-grid square is {@code 24 * scale} pixels. The view's own layout position is ignored, so
     * cards can centre glyphs on their artwork rectangle (e.g. AppIconView's optical 54%/50%).
     */
    void drawCentered(Canvas canvas, float centerX, float centerY, float scale) {
        if (path == null) {
            return;
        }
        float[] shift = inkShift();
        float s = PathIcons.VIEWBOX * scale;
        canvas.save();
        canvas.translate(centerX - s / 2f, centerY - s / 2f);
        canvas.scale(scale, scale);
        canvas.translate(shift[0], shift[1]);
        canvas.drawPath(path, paint);
        canvas.restore();
    }

    /** Default scale for a square box of {@code boxPx} pixels. */
    float defaultScale() {
        return sizePx / (float) PathIcons.VIEWBOX;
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
        drawCentered(canvas, sizePx / 2f, sizePx / 2f, defaultScale());
    }
}
