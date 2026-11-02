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
        int body = 0;
        boolean truncated = false;
        java.util.IdentityHashMap<Doc.Span, Integer> ids = new java.util.IdentityHashMap<>();
        int[] next = {FIRST_AUTO_GID};
        outer:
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
                if (l.kind == Doc.Kind.BODY && maxBodyLines > 0 && body >= maxBodyLines) { truncated = true; break outer; }
                if (l.kind == Doc.Kind.BODY) body++;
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
        if (truncated) out.add(new VLine(new Doc.Line(Prep.TRUNC_MARKER, Doc.Kind.NOTE, -1), 0, Prep.TRUNC_MARKER, List.of()));
        return out;
    }
}
