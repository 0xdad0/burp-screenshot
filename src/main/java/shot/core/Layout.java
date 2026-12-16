package shot.core;

import java.util.ArrayList;
import java.util.List;

/** Wrapping/truncation of Doc lines into visual lines, independent of any graphics API. */
public final class Layout {
    /** Group ids handed out by Layout start here; explicit ids (manual highlight ids, selection) stay below. */
    public static final int FIRST_AUTO_GID = 1_000_000;

    private Layout() {}

    /** Pixel width of one character; the renderer plugs in FontMetrics, tests plug in a constant. */
    public interface Measure { int width(char c); }

    /**
     * One rendered row. text may differ from src.text.substring(srcStart) in truncate mode (trailing "...").
     * spans are local to text.
     */
    public record VLine(Doc.Line src, int srcStart, String text, List<Doc.Span> spans) {}

    public static List<int[]> breaks(String t, Measure m, int widthPx) {
        List<int[]> out = new ArrayList<>();
        int n = t.length(), i = 0;
        if (n == 0) { out.add(new int[]{0, 0}); return out; }
        while (i < n) {
            int w = 0, j = i;
            while (j < n) {
                int cw = m.width(t.charAt(j));
                if (w + cw > widthPx && j > i) break;
                w += cw; j++;
            }
            if (j < n) { // overflow: prefer breaking after a space when it is not too early in the row
                int sp = t.lastIndexOf(' ', j - 1);
                if (sp > i + (j - i) / 3) j = sp + 1;
            }
            out.add(new int[]{i, j});
            i = j;
        }
        return out;
    }

    public static List<VLine> layout(Doc doc, Measure m, int widthPx, boolean wrap, int maxBodyLines) {
        List<VLine> out = new ArrayList<>();
        java.util.IdentityHashMap<Doc.Span, Integer> ids = new java.util.IdentityHashMap<>();
        int[] next = {FIRST_AUTO_GID};
        for (Doc.Line l : doc.lines) {
            List<int[]> segs;
            boolean ell = false;
            if (wrap) segs = breaks(l.text, m, widthPx);
            else {
                int total = 0;
                for (int i = 0; i < l.text.length(); i++) total += m.width(l.text.charAt(i));
                int k = l.text.length();
                if (total > widthPx) {
                    int budget = widthPx - 3 * m.width('.'), w = 0;
                    k = 0;
                    while (k < l.text.length() && w + m.width(l.text.charAt(k)) <= budget) w += m.width(l.text.charAt(k++));
                    ell = true;
                }
                segs = List.of(new int[]{0, k});
            }
            for (int[] seg : segs) {
                List<Doc.Span> sp = new ArrayList<>();
                for (Doc.Span s : l.spans) {
                    int lo = Math.max(s.start(), seg[0]), hi = Math.min(s.end(), seg[1]);
                    if (lo < hi) {
                        // pieces of one logical span (wrapped rows, or lines of a multi-line selection) share a group id
                        int gid = s.gid() >= 0 ? s.gid() : ids.computeIfAbsent(s, k -> next[0]++);
                        sp.add(new Doc.Span(lo - seg[0], hi - seg[0], s.rgb(), s.width(), s.rule(), gid));
                    }
                }
                String text = l.text.substring(seg[0], seg[1]) + (ell ? "..." : "");
                out.add(new VLine(l, seg[0], text, sp));
            }
        }
        return maxBodyLines > 0 ? window(out, maxBodyLines) : out;
    }

    /** Body rows of context kept around a highlight when a long body is windowed. */
    static final int CONTEXT_ROWS = 3;

    private static VLine marker() {
        return new VLine(new Doc.Line(Prep.TRUNC_MARKER, Doc.Kind.NOTE, -1), 0, Prep.TRUNC_MARKER, List.of());
    }

    /**
     * Limits the body to max rows. Without highlights below the first max rows that is simply the first max rows plus a
     * truncation marker. When a highlight (profile rule, manual or editor selection) would be cut off, the body becomes
     * windows of CONTEXT_ROWS rows around the highlighted rows, with a marker before, between and after the windows.
     * If every highlighted row cannot fit, rule matches are dropped as anchors first, then the window starts at the first
     * selection/manual highlight. Headers are always kept.
     */
    static List<VLine> window(List<VLine> rows, int max) {
        List<Integer> body = new ArrayList<>(); // indices of body rows in rows
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).src().kind == Doc.Kind.BODY) body.add(i);
        int nb = body.size();
        if (nb <= max) return rows;
        List<Integer> anySpan = new ArrayList<>(), pinned = new ArrayList<>(); // positions in body
        for (int p = 0; p < nb; p++) {
            List<Doc.Span> sp = rows.get(body.get(p)).spans();
            if (!sp.isEmpty()) anySpan.add(p);
            if (sp.stream().anyMatch(s -> s.rule() < 0)) pinned.add(p);
        }
        boolean[] keep = new boolean[nb];
        if (anySpan.isEmpty() || anySpan.get(anySpan.size() - 1) < max) { // everything highlighted is in the first max rows
            java.util.Arrays.fill(keep, 0, max, true);
        } else if (!fit(keep, anySpan, max) && !fit(keep, pinned, max)) {
            java.util.Arrays.fill(keep, false);
            int from = pinned.isEmpty() ? 0 : Math.max(0, pinned.get(0) - 1);
            java.util.Arrays.fill(keep, from, Math.min(nb, from + max), true);
        }
        List<VLine> out = new ArrayList<>();
        int p = 0;
        boolean gap = false;
        for (int i = 0; i < rows.size(); i++) {
            if (p < nb && body.get(p) == i) {
                if (keep[p]) { out.add(rows.get(i)); gap = false; }
                else if (!gap) { out.add(marker()); gap = true; }
                p++;
            } else out.add(rows.get(i));
        }
        return out;
    }

    /** Marks the anchors with CONTEXT_ROWS (shrinking to 0) rows around them when that stays within max rows. */
    private static boolean fit(boolean[] keep, List<Integer> anchors, int max) {
        if (anchors.isEmpty()) return false;
        for (int c = CONTEXT_ROWS; c >= 0; c--) {
            java.util.Arrays.fill(keep, false);
            int n = 0;
            for (int a : anchors) {
                for (int q = Math.max(0, a - c); q <= Math.min(keep.length - 1, a + c); q++) if (!keep[q]) { keep[q] = true; n++; }
            }
            if (n <= max) return true;
        }
        java.util.Arrays.fill(keep, false);
        return false;
    }
}
