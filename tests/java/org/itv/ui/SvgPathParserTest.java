package org.itv.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/** Host-JVM tests for the SVG path parser shared by IconView (Android) and SvgRaster (Java2D). */
public class SvgPathParserTest {

    private static final class Rec implements SvgPathParser.Sink {
        final List<String> ops = new ArrayList<String>();
        final List<float[]> points = new ArrayList<float[]>();

        @Override
        public void moveTo(float x, float y) {
            ops.add("M");
            points.add(new float[]{x, y});
        }

        @Override
        public void lineTo(float x, float y) {
            ops.add("L");
            points.add(new float[]{x, y});
        }

        @Override
        public void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            ops.add("C");
            points.add(new float[]{x3, y3});
        }

        @Override
        public void close() {
            ops.add("Z");
        }
    }

    @Test
    public void absoluteAndRelativeMoves() {
        Rec r = new Rec();
        SvgPathParser.parse("M4 6h9M18.5 6H20", r);
        assertEquals("M L M L", join(r.ops));
        assertEquals(4f, r.points.get(0)[0], 1e-4);
        assertEquals(13f, r.points.get(1)[0], 1e-4);
        assertEquals(6f, r.points.get(1)[1], 1e-4);
        assertEquals(20f, r.points.get(3)[0], 1e-4);

        Rec rel = new Rec();
        SvgPathParser.parse("m2 3l4 0v-2z", rel);
        assertEquals("M L L Z", join(rel.ops));
        assertEquals(2f, rel.points.get(0)[0], 1e-4);
        assertEquals(3f, rel.points.get(0)[1], 1e-4);
        assertEquals(6f, rel.points.get(1)[0], 1e-4);
        assertEquals(1f, rel.points.get(2)[1], 1e-4);
    }

    @Test
    public void implicitLinetoAfterMove() {
        Rec r = new Rec();
        SvgPathParser.parse("M1 1 2 2 3 3", r);
        assertEquals(3, r.ops.size());
        assertEquals("M L L", join(r.ops));
        assertEquals(3f, r.points.get(2)[0], 1e-4);
        assertEquals(3f, r.points.get(2)[1], 1e-4);
    }

    @Test
    public void cubicSmoothAndQuadratic() {
        Rec r = new Rec();
        SvgPathParser.parse("M0 0C0 1 1 1 1 0S2 -1 2 0", r);
        assertEquals("M C C", join(r.ops));
        // reflected first control point of S: (2*1-1, 2*0-1) = (1,-1)
        Rec q = new Rec();
        SvgPathParser.parse("M0 0Q1 1 2 0", q);
        assertEquals("M C", join(q.ops));
        assertEquals(2f, q.points.get(1)[0], 1e-4);
        assertEquals(0f, q.points.get(1)[1], 1e-4);
        Rec t = new Rec();
        SvgPathParser.parse("M0 0Q1 1 2 0T4 0", t);
        assertEquals("M C C", join(t.ops));
        assertEquals(4f, t.points.get(2)[0], 1e-4);
    }

    @Test
    public void arcsBecomeCubicsAndEndOnTarget() {
        // full circle of radius 5 around (10,10): two half-arcs
        Rec r = new Rec();
        SvgPathParser.parse("M5 10A5 5 0 1 0 15 10A5 5 0 1 0 5 10Z", r);
        assertEquals("MZ", join(r.ops).replace("C", "").replace(" ", ""));
        int cubics = 0;
        for (String op : r.ops) {
            if ("C".equals(op)) {
                cubics++;
            }
        }
        assertEquals(4, cubics); // each half circle is split into two 90-degree cubics
        float[] last = r.points.get(r.points.size() - 1);
        assertEquals(5f, last[0], 0.05f);
        assertEquals(10f, last[1], 0.05f);
        // arc midpoint must lie near the circle: evaluate one cubic's end after first 90 degrees
        float[] quarter = r.points.get(1); // first cubic end (M is index 0)
        assertEquals(10f, quarter[0], 0.05f);
        assertTrue("first quarter must end 5 units from centre", Math.abs(quarter[1] - 10f) > 4.9f);
    }

    @Test
    public void zeroRadiusArcFallsBackToLine() {
        Rec r = new Rec();
        SvgPathParser.parse("M0 0A0 5 0 0 1 10 10", r);
        assertEquals("M L", join(r.ops));
    }

    @Test
    public void rejectsGarbage() {
        try {
            SvgPathParser.parse("X1 2", new Rec());
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            SvgPathParser.parse("M1", new Rec());
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void everyGeneratedIconPathParses() throws Exception {
        String root = System.getProperty("itv.root", ".");
        File f = new File(root,
                "android/packages/apps/ITV/ITVUi/src/org/itv/ui/PathIcons.java");
        assertTrue("PathIcons.java missing: " + f, f.isFile());
        String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        int idx = src.indexOf("private static final String[] DATA");
        assertTrue(idx > 0);
        Matcher m = Pattern.compile("\"([^\"]*)\"").matcher(src.substring(idx));
        int count = 0;
        while (m.find()) {
            String d = m.group(1);
            Rec r = new Rec();
            SvgPathParser.parse(d, r);
            assertFalse("empty path in PathIcons", r.ops.isEmpty());
            for (String op : r.ops) {
                assertTrue("unexpected op " + op, "MLCZ".contains(op));
            }
            count++;
        }
        assertTrue("expected generated icon paths, got " + count, count >= 20);
    }

    private static String join(List<String> ops) {
        StringBuilder sb = new StringBuilder();
        for (String o : ops) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(o);
        }
        return sb.toString();
    }
}
