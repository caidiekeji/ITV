import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.itv.ui.SvgPathParser;

/**
 * Host-side SVG-subset rasterizer (Java2D) used by gen_icons.py to turn design/icons/app/*.svg
 * into Android multi-density PNG launcher icons. It reuses the same path parser as the APK
 * (SvgPathParser), so launcher PNGs and in-app Path icons share one geometry source.
 *
 * Spec file (UTF-8, tab separated), produced by gen_icons.py:
 *   ICON   <viewBox> <sizePx> <outPath>
 *   FILL   <tx> <ty> <#RRGGBB> <d>
 *   STROKE <tx> <ty> <#RRGGBB> <width> <d>
 * Elements before an ICON line are drawn into that icon (fills first, then strokes).
 */
public final class SvgRaster {

    private static final class Elem {
        boolean fill;
        float tx, ty;
        int color;
        float width;
        String d;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("usage: SvgRaster <spec.tsv>");
            System.exit(2);
        }
        List<Elem> pending = new ArrayList<Elem>();
        int written = 0;
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(args[0]), StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isEmpty()) {
                continue;
            }
            String[] p = line.split("\t");
            if ("FILL".equals(p[0])) {
                Elem e = new Elem();
                e.fill = true;
                e.tx = Float.parseFloat(p[1]);
                e.ty = Float.parseFloat(p[2]);
                e.color = Integer.parseInt(p[3].substring(1), 16);
                e.d = p[4];
                pending.add(e);
            } else if ("STROKE".equals(p[0])) {
                Elem e = new Elem();
                e.fill = false;
                e.tx = Float.parseFloat(p[1]);
                e.ty = Float.parseFloat(p[2]);
                e.color = Integer.parseInt(p[3].substring(1), 16);
                e.width = Float.parseFloat(p[4]);
                e.d = p[5];
                pending.add(e);
            } else if ("ICON".equals(p[0])) {
                float viewBox = Float.parseFloat(p[1]);
                int size = Integer.parseInt(p[2]);
                File out = new File(p[3]);
                render(pending, viewBox, size, out);
                pending.clear();
                written++;
            } else {
                throw new IllegalArgumentException("bad spec line: " + line);
            }
        }
        r.close();
        System.out.println("rasterized " + written + " icons");
    }

    private static void render(List<Elem> elems, float viewBox, int size, File out) throws Exception {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.translate(0, 0);
        float scale = size / viewBox;
        for (int pass = 0; pass < 2; pass++) {
            for (Elem e : elems) {
                if (e.fill != (pass == 0)) {
                    continue;
                }
                g.setColor(new Color(e.color));
                AffineTransform before = g.getTransform();
                g.scale(scale, scale);
                g.translate(e.tx, e.ty);
                Path2D.Double path = toPath(e.d);
                if (e.fill) {
                    g.fill(path);
                } else {
                    g.setStroke(new BasicStroke(e.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(path);
                }
                g.setTransform(before);
            }
        }
        g.dispose();
        File dir = out.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IllegalStateException("cannot create " + dir);
        }
        if (!ImageIO.write(img, "png", out)) {
            throw new IllegalStateException("no PNG writer available");
        }
    }

    private static Path2D.Double toPath(String d) {
        final Path2D.Double p = new Path2D.Double(Path2D.WIND_NON_ZERO);
        SvgPathParser.parse(d, new SvgPathParser.Sink() {
            @Override
            public void moveTo(float x, float y) {
                p.moveTo(x, y);
            }

            @Override
            public void lineTo(float x, float y) {
                p.lineTo(x, y);
            }

            @Override
            public void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3) {
                p.curveTo(x1, y1, x2, y2, x3, y3);
            }

            @Override
            public void close() {
                p.closePath();
            }
        });
        return p;
    }
}
