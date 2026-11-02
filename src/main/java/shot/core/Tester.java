package shot.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Classification used by the settings tab tester: every header line KEPT or REMOVED (and why), highlight spans per rule. */
public final class Tester {
    private Tester() {}

    /** A run of text; rule = index into Settings.rules of the covering rule or -1; masked = replaced by the masking bar. */
    public record Seg(String text, int rule, boolean masked) {}

    /** reason is set for removed rows ("profile list: Cookie", "shared headers file: Sec-Fetch-*"). */
    public record Row(boolean removed, String text, String reason, List<Seg> segs, boolean body) {}

    /** counts[i] = number of matches of rule i in this message (0 for disabled, invalid or non-targeted rules). */
    public record Report(List<Row> rows, int[] counts) {}

    public static Report analyze(byte[] raw, boolean request, Settings s, List<String> shared) {
        Doc d = Prep.prepare(raw, request, s, new Prep.Ctx(shared, null, null));
        int[] counts = new int[s.rules.size()];
        List<Row> rows = new ArrayList<>();
        int ri = 0;
        for (int i = 0; i <= d.lines.size(); i++) {
            while (ri < d.removed.size() && d.removed.get(ri).before() <= i) {
                Doc.Removed r = d.removed.get(ri++);
                rows.add(new Row(true, r.text(), r.reason(), List.of(new Seg(r.text(), -1, false)), false));
            }
            if (i == d.lines.size()) break;
            Doc.Line l = d.lines.get(i);
            int[] cover = new int[l.text.length()];
            Arrays.fill(cover, -1);
            for (Doc.Span sp : l.spans) {
                if (sp.rule() >= 0 && sp.rule() < counts.length) counts[sp.rule()]++;
                for (int k = sp.start(); k < sp.end() && k < cover.length; k++) cover[k] = sp.rule();
            }
            List<Seg> segs = new ArrayList<>();
            for (int k = 0, e; k < cover.length; k = e) {
                boolean m = l.text.charAt(k) == Highlighter.MASK_CHAR;
                for (e = k; e < cover.length && cover[e] == cover[k] && (l.text.charAt(e) == Highlighter.MASK_CHAR) == m; e++) { }
                segs.add(new Seg(l.text.substring(k, e), cover[k], m));
            }
            rows.add(new Row(false, l.text, null, segs, l.kind == Doc.Kind.BODY || l.kind == Doc.Kind.NOTE));
        }
        return new Report(rows, counts);
    }
}
