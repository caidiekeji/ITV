import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.itv.ui.SvgPathParser;

/**
 * Host-side replica of IconView / IconInk's ink measurement for 24-grid glyphs.
 *
 * <p>Flattens every PathIcons glyph through the shared SvgPathParser, takes the point extremes of
 * each contour, grows them by half the 1.75 stroke (round caps) and reports the quarter-grid
 * shift that moves the ink centre onto the 24-grid centre (12,12). The resulting table is baked
 * into design/preview/pages.html (ICON_INK) so the HTML replica matches what Android draws:
 *   java IconInkBox PathIcons.java out.tsv
 */
public final class IconInkBox {
    private static final float VIEWBOX = 24f;
    private static final float STROKE = 1.75f;
    private static final float QUANTUM = 0.25f;

    private IconInkBox() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: java IconInkBox <PathIcons.java> <out.tsv>");
            System.exit(2);
        }
        String src = new String(Files.readAllBytes(new File(args[0]).toPath()), StandardCharsets.UTF_8);
        int ni = src.indexOf("NAMES = {");
        int di = src.indexOf("DATA = {");
        Matcher nm = Pattern.compile("\"([a-z0-9-]+)\"").matcher(src.substring(ni, di));
        List<String> names = new ArrayList<String>();
        while (nm.find()) {
            names.add(nm.group(1));
        }
        Matcher dm = Pattern.compile("^\\s+\"([^\"]+)\",\\s*$", Pattern.MULTILINE).matcher(src.substring(di));
        List<String> data = new ArrayList<String>();
        while (dm.find()) {
            data.add(dm.group(1));
        }
        if (names.size() != data.size()) {
            throw new IllegalStateException("names/data mismatch " + names.size() + " vs " + data.size());
        }
        BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(args[1]), StandardCharsets.UTF_8));
        w.write("# name\tminX\tminY\tmaxX\tmaxY\tdx\tdy\n");
        for (int i = 0; i < names.size(); i++) {
            final Path2D.Double fp = new Path2D.Double();
            SvgPathParser.parse(data.get(i), new SvgPathParser.Sink() {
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
                    fp.curveTo(x1, y1, x2, y2, x3, y3);
                }

                @Override
                public void close() {
                    fp.closePath();
                }
            });
            float[] b = inkBounds(fp);
            float cx = (b[0] + b[2]) / 2f;
            float cy = (b[1] + b[3]) / 2f;
            float dx = snap(VIEWBOX / 2f - cx);
            float dy = snap(VIEWBOX / 2f - cy);
            w.write(String.format(Locale.US, "%s\t%.4f\t%.4f\t%.4f\t%.4f\t%.2f\t%.2f\n",
                    names.get(i), b[0], b[1], b[2], b[3], dx, dy));
            System.out.println(String.format(Locale.US,
                    "%-14s ink (%.2f,%.2f)-(%.2f,%.2f) size %.2fx%.2f  shift (%+.2f, %+.2f)",
                    names.get(i), b[0], b[1], b[2], b[3], b[2] - b[0], b[3] - b[1], dx, dy));
        }
        w.close();
        System.out.println("measured " + names.size() + " icons -> " + args[1]);
    }

    private static float snap(float v) {
        return Math.round(v / QUANTUM) * QUANTUM;
    }

    private static float[] inkBounds(Path2D.Double path) {
        float h = STROKE / 2f;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        double[] co = new double[6];
        for (PathIterator it = path.getPathIterator(null, 0.02); !it.isDone(); it.next()) {
            int type = it.currentSegment(co);
            if (type == PathIterator.SEG_CLOSE) {
                continue;
            }
            minX = Math.min(minX, co[0]);
            maxX = Math.max(maxX, co[0]);
            minY = Math.min(minY, co[1]);
            maxY = Math.max(maxY, co[1]);
        }
        return new float[]{(float) (minX - h), (float) (minY - h), (float) (maxX + h), (float) (maxY + h)};
    }
}
