package shot.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Geometry of highlight shapes, independent of any graphics API. A logical span that occupies several rows (wrapped
 * or multi-line) is ONE shape: a bounding rectangle, a stepped contour polygon, or (old behaviour) one box per row.
 */
public final class Shapes {
    private Shapes() {}

    public enum Style {
        RECT("Continuous rectangle"), CONTOUR("Contour outline"), PER_LINE("One box per line");
        private final String label;
        Style(String l) { label = l; }
        @Override public String toString() { return label; }
    }

    /** Extent of a span on one row: x0..x1 is the text extent, top..bottom the (already padded) vertical box extent. */
    public record Row(double x0, double x1, double top, double bottom) {}

    public record Rect(double x, double y, double w, double h) {}

    public record Pt(double x, double y) {}

    /** Either rects (one or more) or a closed polygon (vertices, implicitly closed). */
    public record Geometry(List<Rect> rects, List<Pt> polygon) {}

    /** A drawable highlight: its group id, colour/width and geometry. */
    public record Placed(int gid, int rgb, int width, Geometry geo, int rule, String text) {}

    /**
     * @param rows consecutive rows of ONE span, top to bottom; padX is added left and right of the text extent.
     * A single row always yields one rect (all styles are identical there).
     */
    public static Geometry build(Style style, List<Row> rows, double padX) {
        if (rows.isEmpty()) return new Geometry(List.of(), null);
        if (rows.size() == 1 || style == Style.PER_LINE) {
            List<Rect> rs = new ArrayList<>();
            for (Row r : rows) rs.add(new Rect(r.x0() - padX, r.top(), r.x1() - r.x0() + 2 * padX, r.bottom() - r.top()));
            return new Geometry(rs, null);
        }
        double l = Double.MAX_VALUE, r = -Double.MAX_VALUE;
        for (Row row : rows) { l = Math.min(l, row.x0() - padX); r = Math.max(r, row.x1() + padX); }
        double top = rows.get(0).top(), bottom = rows.get(rows.size() - 1).bottom();
        if (style == Style.RECT) return new Geometry(List.of(new Rect(l, top, r - l, bottom - top)), null);
        return new Geometry(List.of(), contour(rows, padX));
    }

    /**
     * Single closed stepped outline hugging the rows: down the right side stepping to each row's right edge, back up the
     * left side stepping to each row's left edge. Steps happen half way between consecutive rows. Collinear points are removed.
     */
    public static List<Pt> contour(List<Row> rows, double padX) {
        int n = rows.size();
        List<Pt> p = new ArrayList<>();
        double[] l = new double[n], r = new double[n];
        for (int i = 0; i < n; i++) { l[i] = rows.get(i).x0() - padX; r[i] = rows.get(i).x1() + padX; }
        p.add(new Pt(l[0], rows.get(0).top()));
        p.add(new Pt(r[0], rows.get(0).top()));
        for (int i = 0; i < n - 1; i++) {
            double y = (rows.get(i).bottom() + rows.get(i + 1).top()) / 2;
            p.add(new Pt(r[i], y));
            p.add(new Pt(r[i + 1], y));
        }
        p.add(new Pt(r[n - 1], rows.get(n - 1).bottom()));
        p.add(new Pt(l[n - 1], rows.get(n - 1).bottom()));
        for (int i = n - 2; i >= 0; i--) {
            double y = (rows.get(i).bottom() + rows.get(i + 1).top()) / 2;
            p.add(new Pt(l[i + 1], y));
            p.add(new Pt(l[i], y));
        }
        return simplify(p);
    }

    /** Drops duplicate and collinear vertices of a closed polygon. */
    static List<Pt> simplify(List<Pt> in) {
        List<Pt> p = new ArrayList<>(in);
        boolean changed = true;
        while (changed && p.size() > 3) {
            changed = false;
            for (int i = 0; i < p.size(); i++) {
                Pt a = p.get((i + p.size() - 1) % p.size()), b = p.get(i), c = p.get((i + 1) % p.size());
                boolean dup = b.equals(a);
                boolean collinear = (b.x() - a.x()) * (c.y() - b.y()) - (b.y() - a.y()) * (c.x() - b.x()) == 0;
                if (dup || collinear) { p.remove(i); changed = true; break; }
            }
        }
        return p;
    }

    /**
     * Places every highlight group of laid-out lines: pieces sharing a group id (a wrapped match, or a multi-line selection)
     * become one shape. Row i is at y = oy + i * lineH; the box of a row spans boxTop..boxTop+boxH below that.
     * x positions come from summed character widths, so proportional and non-ASCII text is measured correctly.
     */
    public static List<Placed> place(List<Layout.VLine> lines, Layout.Measure m, Style style, double ox, double oy, double lineH,
                                     double boxTop, double boxH, double padX) {
        Map<Integer, List<Row>> rows = new LinkedHashMap<>();
        Map<Integer, int[]> look = new LinkedHashMap<>();
        Map<Integer, String> first = new LinkedHashMap<>();
        int uniq = 0;
        for (int i = 0; i < lines.size(); i++) {
            Layout.VLine v = lines.get(i);
            String t = v.text();
            for (Doc.Span sp : v.spans()) {
                int s = Math.min(sp.start(), t.length()), e = Math.min(sp.end(), t.length());
                double x0 = ox, x1 = ox;
                for (int k = 0; k < e; k++) { if (k < s) x0 += m.width(t.charAt(k)); x1 += m.width(t.charAt(k)); }
                double top = oy + i * lineH + boxTop;
                int key = sp.gid() >= 0 ? sp.gid() : -(1 + uniq++); // ungrouped pieces stay independent shapes
                rows.computeIfAbsent(key, g -> new ArrayList<>()).add(new Row(x0, x1, top, top + boxH));
                look.putIfAbsent(key, new int[]{sp.rgb(), sp.width(), sp.rule()});
                first.putIfAbsent(key, t.substring(s, e));
            }
        }
        List<Placed> out = new ArrayList<>();
        for (var en : rows.entrySet()) {
            int[] st = look.get(en.getKey());
            out.add(new Placed(en.getKey(), st[0], st[1], build(style, en.getValue(), padX), st[2], first.get(en.getKey())));
        }
        return out;
    }
}
