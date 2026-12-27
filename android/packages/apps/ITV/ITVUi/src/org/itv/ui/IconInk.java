package org.itv.ui;

import android.graphics.Path;
import android.graphics.PathMeasure;

/**
 * Optical ink-centring for 24-grid glyphs (PRD §9 visual balance).
 *
 * <p>Most icons are authored on a 24x24 grid with symmetric ink, but several are not: the gear
 * ink is ~20.4 tall (y 1.4..21.8), the chevron sits right of centre, the bag is taller than wide.
 * Drawing such a glyph inside a centred square box leaves the visible strokes off the box centre.
 * {@link #shiftFor} flattens the parsed path with PathMeasure, takes the stroked ink bounds
 * (stroke width + round caps), and returns the quarter-grid shift that moves the ink centre onto
 * the box centre.
 *
 * <p>The same algorithm is replicated on the host by android/tools/design/IconInkBox.java and
 * baked into design/preview/pages.html (see scripts/render_preview.py ICON_INK), so the HTML
 * replica and the APK agree.
 */
final class IconInk {
    /** Shift quantum on the 24-grid: 0.25 unit = 0.5px at 48dp / 1.5x (sub-pixel once scaled). */
    private static final float QUANTUM = 0.25f;

    private IconInk() {
    }

    /**
     * @return {dx, dy} in 24-grid units to add to the drawn glyph so its stroked ink sits on the
     * centre of the icon's square box. {0, 0} for a symmetric glyph or a null/empty path.
     */
    static float[] shiftFor(Path path, float strokeWidth) {
        if (path == null) {
            return new float[]{0f, 0f};
        }
        float[] b = inkBounds(path, strokeWidth);
        if (b == null) {
            return new float[]{0f, 0f};
        }
        float cx = (b[0] + b[2]) / 2f;
        float cy = (b[1] + b[3]) / 2f;
        return new float[]{snap(PathIcons.VIEWBOX / 2f - cx), snap(PathIcons.VIEWBOX / 2f - cy)};
    }

    private static float snap(float v) {
        return Math.round(v / QUANTUM) * QUANTUM;
    }

    /**
     * Stroked ink bounds on the 24-grid: {minX, minY, maxX, maxY}. May exceed 0..24 on purpose.
     */
    static float[] inkBounds(Path path, float strokeWidth) {
        float h = strokeWidth / 2f;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        boolean any = false;
        int guard = 0;
        try {
            PathMeasure pm = new PathMeasure(path, false);
            float[] pos = new float[2];
            float len = pm.getLength();
            if (len <= 0f) {
                return null;
            }
            float step = Math.max(0.05f, len / 512f);
            do {
                float l = pm.getLength();
                if (l <= 0f) {
                    continue;
                }
                for (float d = 0f; d <= l; d += step) {
                    if (pm.getPosTan(Math.min(d, l), pos, null)) {
                        any = true;
                        minX = Math.min(minX, pos[0]);
                        maxX = Math.max(maxX, pos[0]);
                        minY = Math.min(minY, pos[1]);
                        maxY = Math.max(maxY, pos[1]);
                    }
                }
                if (pm.getPosTan(l, pos, null)) {
                    any = true;
                    minX = Math.min(minX, pos[0]);
                    maxX = Math.max(maxX, pos[0]);
                    minY = Math.min(minY, pos[1]);
                    maxY = Math.max(maxY, pos[1]);
                }
                guard++;
            } while (guard < 64 && pm.nextContour());
        } catch (Throwable t) {
            return null; // never let measurement break icon drawing
        }
        if (!any) {
            return null;
        }
        return new float[]{minX - h, minY - h, maxX + h, maxY + h};
    }
}
