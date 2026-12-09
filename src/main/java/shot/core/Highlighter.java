package shot.core;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Applies highlight rules to a Doc, producing per-line spans. Matching is per logical line, case-insensitive. */
public final class Highlighter {
    private Highlighter() {}

    public static int parseColor(String c, int def) {
        if (c == null) return def;
        String t = c.trim();
        if (t.startsWith("#")) t = t.substring(1);
        try { return t.length() == 6 ? Integer.parseInt(t, 16) : def; } catch (NumberFormatException e) { return def; }
    }

    public static void apply(Doc doc, List<Rule> rules) { apply(doc, rules, true); }

    /** tag = record the rule's list index in each span (for the tester legend); false for ad-hoc rules. */
    public static void apply(Doc doc, List<Rule> rules, boolean tag) {
        for (int ri = 0; ri < rules.size(); ri++) {
            Rule r = rules.get(ri);
            if (!r.enabled() || r.regex() == null || r.regex().isEmpty()) continue;
            if (r.target() == Rule.Target.REQUEST && !doc.request) continue;
            if (r.target() == Rule.Target.RESPONSE && doc.request) continue;
            Pattern p;
            try { p = r.pattern(); } catch (PatternSyntaxException e) { continue; }
            int rgb = r.color() == null || r.color().isBlank() ? -1 : parseColor(r.color(), -1);
            for (Doc.Line l : doc.lines) {
                int from = 0, to = l.text.length();
                switch (r.scope()) {
                    case LINE -> { if (l.kind != Doc.Kind.START && l.kind != Doc.Kind.HEADER) continue; }
                    case NAME -> {
                        if (l.kind != Doc.Kind.HEADER || l.nameEnd < 0) continue;
                        to = l.nameEnd;
                    }
                    case VALUE -> {
                        if (l.kind != Doc.Kind.HEADER || l.nameEnd < 0) continue;
                        from = l.nameEnd + 1;
                        while (from < to && l.text.charAt(from) == ' ') from++;
                    }
                    case BODY -> { if (l.kind != Doc.Kind.BODY) continue; }
                    case ANY -> { if (l.kind == Doc.Kind.NOTE) continue; }
                }
                List<Doc.Span> found = new java.util.ArrayList<>();
                try {
                    Matcher m = Rx.matcher(p, l.text).region(from, to);
                    while (m.find()) {
                        if (m.end() > m.start()) found.add(new Doc.Span(m.start(), m.end(), rgb, r.width(), tag ? ri : -1));
                    }
                } catch (Rx.Timeout t) {
                    doc.warnings.add("highlight rule \"" + r.label() + "\" skipped on one line: " + t.getMessage());
                    continue;
                }
                l.spans.addAll(found);
            }
        }
    }

    /** Replaces regex matches by full-block characters (same length, so spans stay valid). */
    public static void mask(Doc doc, List<String> patterns) {
        for (String pat : patterns) {
            if (pat.isBlank()) continue;
            Pattern p;
            try { p = Pattern.compile(pat); } catch (PatternSyntaxException e) { continue; }
            for (Doc.Line l : doc.lines) {
                if (l.kind == Doc.Kind.NOTE) continue;
                StringBuilder sb = null;
                try {
                    Matcher m = Rx.matcher(p, l.text);
                    while (m.find()) {
                        if (m.end() == m.start()) continue;
                        if (sb == null) sb = new StringBuilder(l.text);
                        for (int i = m.start(); i < m.end(); i++) sb.setCharAt(i, MASK_CHAR);
                    }
                } catch (Rx.Timeout t) {
                    // fail closed: the line may hold a secret the pattern could not finish scanning, so hide all of it
                    doc.warnings.add("mask pattern \"" + pat + "\" timed out; the whole line was masked");
                    sb = new StringBuilder(l.text.length());
                    sb.append(String.valueOf(MASK_CHAR).repeat(l.text.length()));
                }
                if (sb != null) l.text = sb.toString();
            }
        }
    }

    /**
     * Highlights exactly the displayed characters whose raw byte offset lies in [a,b): one span per contiguous run per
     * line (a multi-line selection gives several spans). Returns false if nothing could be mapped.
     */
    public static boolean select(Doc doc, int a, int b) {
        boolean any = false;
        for (Doc.Line l : doc.lines) {
            if (l.map == null) continue;
            int i = 0, n = l.text.length();
            while (i < n) {
                if (l.map[i] >= a && l.map[i] < b) {
                    int j = i, end = i;
                    while (j < n) {
                        if (l.map[j] >= a && l.map[j] < b) end = ++j;
                        else if (l.map[j] < 0) j++; // inserted whitespace (pretty-print): bridge it if the run continues
                        else break;
                    }
                    j = end;
                    l.spans.add(new Doc.Span(i, j, -1, 0, -1, SELECTION_GID));
                    any = true;
                    i = j;
                } else i++;
            }
        }
        return any;
    }

    /** All pieces of one editor selection form a single shape. */
    public static final int SELECTION_GID = 900_000;

    public static final char MASK_CHAR = '█';
}
