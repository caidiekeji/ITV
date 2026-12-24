package org.itv.ui;

/**
 * SVG path-data parser (path "d" attribute) that emits primitives into a sink, so the same
 * icon source works on Android Canvas (Path) and on the host JVM (java.awt Path2D) without
 * depending on android.graphics — PRD §9 allows Path self-drawing but bans VectorDrawable.
 * Supports M m L l H h V v C c S s Q q T t A a Z z. Pure Java, no Android imports.
 */
public final class SvgPathParser {

    public interface Sink {
        void moveTo(float x, float y);

        void lineTo(float x, float y);

        void cubicTo(float x1, float y1, float x2, float y2, float x3, float y3);

        void close();
    }

    private static final double PI = Math.PI;

    private SvgPathParser() {
    }

    public static void parse(String d, Sink sink) {
        if (d == null || d.isEmpty()) {
            return;
        }
        int n = d.length();
        int i = 0;
        float cx = 0, cy = 0;       // current point
        float sx = 0, sy = 0;       // subpath start
        float lastCtrlX = 0, lastCtrlY = 0;
        char prevCmd = ' ';
        char cmd = 0;
        while (i < n) {
            char ch = d.charAt(i);
            if (isSeparator(ch)) {
                i++;
                continue;
            }
            if (isCommand(ch)) {
                cmd = ch;
                i++;
                if (cmd == 'Z' || cmd == 'z') {
                    sink.close();
                    cx = sx;
                    cy = sy;
                    prevCmd = cmd;
                    cmd = 0;
                    continue;
                }
            } else if (cmd == 0) {
                throw new IllegalArgumentException("path data must start with a command: " + d);
            }
            float[] v = new float[7];
            int need;
            switch (cmd) {
                case 'M': case 'm': case 'L': case 'l': case 'T': case 't':
                    need = 2; break;
                case 'H': case 'h': case 'V': case 'v':
                    need = 1; break;
                case 'S': case 's': case 'Q': case 'q':
                    need = 4; break;
                case 'C': case 'c':
                    need = 6; break;
                case 'A': case 'a':
                    need = 7; break;
                default:
                    throw new IllegalArgumentException("unsupported path command '" + cmd + "'");
            }
            i = readNumbers(d, i, need, v);
            switch (cmd) {
                case 'M': case 'm': {
                    float nx = cmd == 'm' ? cx + v[0] : v[0];
                    float ny = cmd == 'm' ? cy + v[1] : v[1];
                    sink.moveTo(nx, ny);
                    cx = sx = nx;
                    cy = sy = ny;
                    // subsequent coordinate pairs are implicit lineto
                    cmd = cmd == 'm' ? 'l' : 'L';
                    break;
                }
                case 'L': case 'l': {
                    float nx = cmd == 'l' ? cx + v[0] : v[0];
                    float ny = cmd == 'l' ? cy + v[1] : v[1];
                    sink.lineTo(nx, ny);
                    cx = nx;
                    cy = ny;
                    break;
                }
                case 'H': case 'h': {
                    float nx = cmd == 'h' ? cx + v[0] : v[0];
                    sink.lineTo(nx, cy);
                    cx = nx;
                    break;
                }
                case 'V': case 'v': {
                    float ny = cmd == 'v' ? cy + v[0] : v[0];
                    sink.lineTo(cx, ny);
                    cy = ny;
                    break;
                }
                case 'C': case 'c': {
                    float x1 = cmd == 'c' ? cx + v[0] : v[0];
                    float y1 = cmd == 'c' ? cy + v[1] : v[1];
                    float x2 = cmd == 'c' ? cx + v[2] : v[2];
                    float y2 = cmd == 'c' ? cy + v[3] : v[3];
                    float x = cmd == 'c' ? cx + v[4] : v[4];
                    float y = cmd == 'c' ? cy + v[5] : v[5];
                    sink.cubicTo(x1, y1, x2, y2, x, y);
                    lastCtrlX = x2;
                    lastCtrlY = y2;
                    cx = x;
                    cy = y;
                    break;
                }
                case 'S': case 's': {
                    boolean rel = cmd == 's';
                    float x2 = rel ? cx + v[0] : v[0];
                    float y2 = rel ? cy + v[1] : v[1];
                    float x = rel ? cx + v[2] : v[2];
                    float y = rel ? cy + v[3] : v[3];
                    float x1 = cx;
                    float y1 = cy;
                    if (prevCmd == 'C' || prevCmd == 'c' || prevCmd == 'S' || prevCmd == 's') {
                        x1 = 2 * cx - lastCtrlX;
                        y1 = 2 * cy - lastCtrlY;
                    }
                    sink.cubicTo(x1, y1, x2, y2, x, y);
                    lastCtrlX = x2;
                    lastCtrlY = y2;
                    cx = x;
                    cy = y;
                    break;
                }
                case 'Q': case 'q': {
                    boolean rel = cmd == 'q';
                    float qx = rel ? cx + v[0] : v[0];
                    float qy = rel ? cy + v[1] : v[1];
                    float x = rel ? cx + v[2] : v[2];
                    float y = rel ? cy + v[3] : v[3];
                    float x1 = cx + 2f / 3f * (qx - cx);
                    float y1 = cy + 2f / 3f * (qy - cy);
                    float x2 = x + 2f / 3f * (qx - x);
                    float y2 = y + 2f / 3f * (qy - y);
                    sink.cubicTo(x1, y1, x2, y2, x, y);
                    lastCtrlX = qx;
                    lastCtrlY = qy;
                    cx = x;
                    cy = y;
                    break;
                }
                case 'T': case 't': {
                    boolean rel = cmd == 't';
                    float qx = cx;
                    float qy = cy;
                    if (prevCmd == 'Q' || prevCmd == 'q' || prevCmd == 'T' || prevCmd == 't') {
                        qx = 2 * cx - lastCtrlX;
                        qy = 2 * cy - lastCtrlY;
                    }
                    float x = rel ? cx + v[0] : v[0];
                    float y = rel ? cy + v[1] : v[1];
                    float x1 = cx + 2f / 3f * (qx - cx);
                    float y1 = cy + 2f / 3f * (qy - cy);
                    float x2 = x + 2f / 3f * (qx - x);
                    float y2 = y + 2f / 3f * (qy - y);
                    sink.cubicTo(x1, y1, x2, y2, x, y);
                    lastCtrlX = qx;
                    lastCtrlY = qy;
                    cx = x;
                    cy = y;
                    break;
                }
                case 'A': case 'a': {
                    boolean rel = cmd == 'a';
                    float rx = Math.abs(v[0]);
                    float ry = Math.abs(v[1]);
                    double rot = Math.toRadians(v[2]);
                    boolean largeArc = v[3] != 0;
                    boolean sweep = v[4] != 0;
                    float x = rel ? cx + v[5] : v[5];
                    float y = rel ? cy + v[6] : v[6];
                    if (x == cx && y == cy) {
                        break;
                    }
                    if (rx == 0 || ry == 0) {
                        sink.lineTo(x, y);
                        cx = x;
                        cy = y;
                        break;
                    }
                    arcToCubics(cx, cy, rx, ry, rot, largeArc, sweep, x, y, sink);
                    cx = x;
                    cy = y;
                    break;
                }
                default:
                    throw new IllegalArgumentException("unsupported path command '" + cmd + "'");
            }
            prevCmd = cmd;
        }
    }

    private static void arcToCubics(float x1f, float y1f, double rx, double ry, double rot,
                                    boolean largeArc, boolean sweep, float x2f, float y2f, Sink sink) {
        double x1 = x1f, y1 = y1f, x2 = x2f, y2 = y2f;
        double cos = Math.cos(rot), sin = Math.sin(rot);
        double dx = (x1 - x2) / 2.0, dy = (y1 - y2) / 2.0;
        double x1p = cos * dx + sin * dy;
        double y1p = -sin * dx + cos * dy;
        double l = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry);
        if (l > 1) {
            double s = Math.sqrt(l);
            rx *= s;
            ry *= s;
        }
        double rx2 = rx * rx, ry2 = ry * ry;
        double num = rx2 * ry2 - rx2 * y1p * y1p - ry2 * x1p * x1p;
        double den = rx2 * y1p * y1p + ry2 * x1p * x1p;
        double coef = (largeArc == sweep ? -1.0 : 1.0) * (den == 0 ? 0 : Math.sqrt(Math.max(0, num / den)));
        double cxp = coef * rx * y1p / ry;
        double cyp = -coef * ry * x1p / rx;
        double cx = cos * cxp - sin * cyp + (x1 + x2) / 2.0;
        double cy = sin * cxp + cos * cyp + (y1 + y2) / 2.0;
        double ux = (x1p - cxp) / rx, uy = (y1p - cyp) / ry;
        double vx = (-x1p - cxp) / rx, vy = (-y1p - cyp) / ry;
        double theta1 = Math.atan2(uy, ux);
        double dTheta = Math.atan2(ux * vy - uy * vx, ux * vx + uy * vy);
        if (!sweep && dTheta > 0) {
            dTheta -= 2 * PI;
        } else if (sweep && dTheta < 0) {
            dTheta += 2 * PI;
        }
        int segments = (int) Math.ceil(Math.abs(dTheta) / (PI / 2));
        if (segments == 0) {
            segments = 1;
        }
        double delta = dTheta / segments;
        double t = 4.0 / 3.0 * Math.tan(delta / 4.0);
        for (int i = 0; i < segments; i++) {
            double a1 = theta1 + i * delta;
            double a2 = a1 + delta;
            double c1 = Math.cos(a1), s1 = Math.sin(a1);
            double c2 = Math.cos(a2), s2 = Math.sin(a2);
            double e1x = cx + rx * cos * c1 - ry * sin * s1;
            double e1y = cy + rx * sin * c1 + ry * cos * s1;
            double e2x = cx + rx * cos * c2 - ry * sin * s2;
            double e2y = cy + rx * sin * c2 + ry * cos * s2;
            double q1x = e1x + t * (-rx * cos * s1 - ry * sin * c1);
            double q1y = e1y + t * (-rx * sin * s1 + ry * cos * c1);
            double q2x = e2x - t * (-rx * cos * s2 - ry * sin * c2);
            double q2y = e2y - t * (-rx * sin * s2 + ry * cos * c2);
            sink.cubicTo((float) q1x, (float) q1y, (float) q2x, (float) q2y, (float) e2x, (float) e2y);
        }
    }

    private static boolean isCommand(char ch) {
        return "MmLlHhVvCcSsQqTtAaZz".indexOf(ch) >= 0;
    }

    private static boolean isSeparator(char ch) {
        return ch == ' ' || ch == ',' || ch == '\n' || ch == '\r' || ch == '\t';
    }

    private static int readNumbers(String d, int start, int need, float[] out) {
        int i = start;
        int n = d.length();
        for (int k = 0; k < need; k++) {
            while (i < n && isSeparator(d.charAt(i))) {
                i++;
            }
            if (i >= n) {
                throw new IllegalArgumentException("path data ended early (need " + need + " numbers): " + d);
            }
            int s = i;
            if (d.charAt(i) == '+' || d.charAt(i) == '-') {
                i++;
            }
            boolean dot = false;
            while (i < n) {
                char ch = d.charAt(i);
                if (ch >= '0' && ch <= '9') {
                    i++;
                } else if (ch == '.' && !dot) {
                    dot = true;
                    i++;
                } else if ((ch == 'e' || ch == 'E') && i + 1 < n) {
                    i++;
                    if (d.charAt(i) == '+' || d.charAt(i) == '-') {
                        i++;
                    }
                } else {
                    break;
                }
            }
            try {
                out[k] = Float.parseFloat(d.substring(s, i));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("bad number in path data at " + s + ": " + d, e);
            }
            // flags for the arc command are single characters (0/1) followed directly by the next number
            if (k == 3 || k == 4) {
                // nothing extra: readNumbers loop already consumed 1 digit; leave the rest to the next iteration
            }
        }
        return i;
    }
}