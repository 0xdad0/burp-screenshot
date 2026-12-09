package shot.core;

import java.util.ArrayList;
import java.util.List;

/**
 * One manual highlight: ONE entry per selection, from (line0, col0) to (line1, col1) in displayed-text coordinates
 * (Doc line index, column; col1 exclusive on the last line). src0/src1 anchor it to the source (raw byte offsets) so it
 * survives header toggles and pretty-print changes; -1 = no anchor. rgb -1 = profile default colour, width 0 = profile
 * default. line0 -1 means "currently not displayed" (for example its header was removed for this capture).
 */
public record Manual(int id, boolean request, int line0, int col0, int line1, int col1, int src0, int src1, int rgb, int width, String text) {

    /** rgb values below -1 mark per-capture edits that are not highlights: solid-bar masking and collapsing whole lines. */
    public static final int MASK = -2, COLLAPSE = -3;

    public boolean isMask() { return rgb == MASK; }

    public boolean isCollapse() { return rgb == COLLAPSE; }

    public Manual withId(int newId) { return new Manual(newId, request, line0, col0, line1, col1, src0, src1, rgb, width, text); }

    public Manual withStyle(int newRgb, int newWidth) { return new Manual(id, request, line0, col0, line1, col1, src0, src1, newRgb, newWidth, text); }

    Manual moved(int l0, int c0, int l1, int c1) { return new Manual(id, request, l0, c0, l1, c1, src0, src1, rgb, width, text); }

    public boolean hidden() { return line0 < 0; }

    public boolean multiLine() { return line1 > line0; }

    /** A single manual highlight (list of 0 or 1) covering the segments, which must be in line order. */
    public static List<Manual> fromSegments(Doc doc, boolean request, List<Display.Seg> segs, int rgb, int width) {
        List<Display.Seg> ok = new ArrayList<>();
        for (Display.Seg sg : segs) {
            Doc.Line l = doc.lines.get(sg.docLine());
            if (sg.start() < Math.min(sg.end(), l.text.length())) ok.add(new Display.Seg(sg.docLine(), sg.start(), Math.min(sg.end(), l.text.length())));
        }
        if (ok.isEmpty()) return List.of();
        int lo = Integer.MAX_VALUE, hi = -1;
        StringBuilder text = new StringBuilder();
        for (Display.Seg sg : ok) {
            Doc.Line l = doc.lines.get(sg.docLine());
            if (text.length() > 0) text.append('\n');
            text.append(l.text, sg.start(), sg.end());
            if (l.map == null) continue;
            for (int i = sg.start(); i < sg.end(); i++) {
                if (l.map[i] >= 0) { lo = Math.min(lo, l.map[i]); hi = Math.max(hi, l.map[i]); }
            }
        }
        Display.Seg f = ok.get(0), e = ok.get(ok.size() - 1);
        return List.of(new Manual(0, request, f.docLine(), f.start(), e.docLine(), e.end(), hi < 0 ? -1 : lo, hi < 0 ? -1 : hi + 1, rgb, width, text.toString()));
    }

    /** One manual highlight for a source byte range [a,b) (for example a Burp editor selection); empty if nothing maps. */
    public static List<Manual> fromSource(Doc doc, boolean request, int a, int b, int rgb, int width) {
        List<Display.Seg> segs = new ArrayList<>();
        for (int li = 0; li < doc.lines.size(); li++) {
            Doc.Line l = doc.lines.get(li);
            if (l.map == null) continue;
            int first = -1, last = -1;
            for (int i = 0; i < l.map.length; i++) {
                if (l.map[i] >= a && l.map[i] < b) { if (first < 0) first = i; last = i; }
            }
            if (first >= 0) segs.add(new Display.Seg(li, first, last + 1));
        }
        return fromSegments(doc, request, segs, rgb, width);
    }

    private static String extract(Doc doc, int l0, int c0, int l1, int c1) {
        StringBuilder sb = new StringBuilder();
        for (int li = l0; li <= l1; li++) {
            String t = doc.lines.get(li).text;
            int from = li == l0 ? c0 : 0, to = li == l1 ? c1 : t.length();
            if (from < 0 || to > t.length() || from > to) return null;
            if (li > l0) sb.append('\n');
            sb.append(t, from, to);
        }
        return sb.toString();
    }

    /** Re-anchors the highlights of this doc's side on the current display; ones that cannot be placed get line0 -1. */
    public static List<Manual> resolve(Doc doc, List<Manual> all) {
        List<Manual> out = new ArrayList<>();
        for (Manual m : all) {
            if (m.request != doc.request) continue;
            Manual r = null;
            if (m.src0 >= 0) {
                int fl = -1, fc = 0, ll = -1, lc = 0;
                for (int li = 0; li < doc.lines.size(); li++) {
                    Doc.Line l = doc.lines.get(li);
                    if (l.map == null) continue;
                    for (int i = 0; i < l.map.length; i++) {
                        if (l.map[i] >= m.src0 && l.map[i] < m.src1) {
                            if (fl < 0) { fl = li; fc = i; }
                            ll = li;
                            lc = i + 1;
                        }
                    }
                }
                if (fl >= 0) r = m.moved(fl, fc, ll, lc);
            } else if (m.line0 >= 0 && m.line1 < doc.lines.size()) {
                String t = extract(doc, m.line0, m.col0, m.line1, m.col1);
                if (t != null && t.equals(m.text)) r = m;
            }
            out.add(r != null ? r : m.moved(-1, 0, -1, 0));
        }
        return out;
    }

    /**
     * Per-line pieces of the highlight as {line, from, to}: the first line starts at col0, the last ends at col1, inner
     * lines and the other ends are trimmed of surrounding whitespace (so a continuous shape hugs the text, not the indentation).
     */
    public static List<int[]> pieces(Doc doc, Manual m) {
        List<int[]> out = new ArrayList<>();
        if (m.line0 < 0) return out;
        for (int li = m.line0; li <= m.line1 && li < doc.lines.size(); li++) {
            String t = doc.lines.get(li).text;
            int from = li == m.line0 ? m.col0 : 0, to = li == m.line1 ? Math.min(m.col1, t.length()) : t.length();
            if (m.line1 > m.line0) {
                if (li != m.line0) while (from < to && Character.isWhitespace(t.charAt(from))) from++;
                if (li != m.line1) while (to > from && Character.isWhitespace(t.charAt(to - 1))) to--;
            }
            if (from < to) out.add(new int[]{li, from, to});
        }
        return out;
    }

    /** Adds the highlights as explicit spans (rule index -2); the pieces of one highlight share a group id (one shape). */
    public static void apply(Doc doc, List<Manual> resolved) {
        int k = 0;
        for (Manual m : resolved) {
            if (m.isCollapse()) continue; // handled by Prep.collapse after all line-indexed work is done
            int gid = m.id() > 0 ? m.id() : 500_000 + k++;
            for (int[] p : pieces(doc, m)) {
                Doc.Line l = doc.lines.get(p[0]);
                if (m.isMask()) { // same length as before, so every span and map stays valid
                    StringBuilder sb = new StringBuilder(l.text);
                    for (int i = p[1]; i < p[2]; i++) sb.setCharAt(i, Highlighter.MASK_CHAR);
                    l.text = sb.toString();
                } else l.spans.add(new Doc.Span(p[1], p[2], m.rgb, m.width, -2, gid));
            }
        }
    }
}
