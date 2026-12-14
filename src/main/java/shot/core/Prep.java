package shot.core;

import org.brotli.dec.BrotliInputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * Raw HTTP bytes to Doc: split, drop headers, decode and pretty-print the body, binary/large body handling,
 * highlight spans (rules and editor selection), masking.
 */
public final class Prep {
    public static final int MAX_BODY_BYTES = 256 * 1024;
    public static final String TRUNC_MARKER = "[... truncated ...]";
    private Prep() {}

    /** Per-call extras: shared header globs, additional rules, and the editor selection for this side (all nullable). */
    public record Ctx(List<String> shared, List<Rule> extra, Sel sel, Overrides ov) {
        public Ctx(List<String> shared, List<Rule> extra, Sel sel) { this(shared, extra, sel, null); }
    }

    /** Index where the body starts, or raw.length when there is none; headEnd is returned in [0]. */
    public static int[] split(byte[] raw) {
        for (int i = 0; i + 1 < raw.length; i++) {
            if (raw[i] == '\n' && raw[i + 1] == '\n') return new int[]{i, i + 2};
            if (i + 3 < raw.length && raw[i] == '\r' && raw[i + 1] == '\n' && raw[i + 2] == '\r' && raw[i + 3] == '\n') return new int[]{i, i + 4};
        }
        return new int[]{raw.length, raw.length};
    }

    public static Doc prepare(byte[] raw, boolean request, Settings s, Ctx c) {
        Doc doc = new Doc(request);
        int[] sp = split(raw);
        int headEnd = sp[0], bodyStart = sp[1];
        Overrides ov = c == null ? null : c.ov();
        boolean mapOn = c != null && (c.sel() != null || (ov != null && (ov.wantMaps || !ov.manual.isEmpty())));
        boolean pretty = ov != null && ov.pretty != null ? ov.pretty : s.prettyJson;
        boolean mask = ov != null && ov.mask != null ? ov.mask : s.maskEnabled;
        boolean rules = ov == null || ov.applyRules;
        java.util.Map<Integer, Boolean> forced = ov == null ? java.util.Map.of() : ov.headers(request);
        List<String> hideList = ov != null && ov.hide(request) != null ? ov.hide(request) : s.removeHeaders, dropEntries = new ArrayList<>(), showEntries = new ArrayList<>();
        for (String e : hideList) { // "!Name" = always show, wins over every removal entry
            if (e.trim().startsWith("!")) showEntries.add(e.trim().substring(1));
            else dropEntries.add(e);
        }
        List<HeaderFilter.Named> drop = HeaderFilter.named(dropEntries, "profile list", false);
        List<HeaderFilter.Named> always = HeaderFilter.named(showEntries, "always show", false);
        if (c != null && c.shared() != null) drop.addAll(HeaderFilter.named(c.shared(), "shared headers file", true));
        String encoding = "";
        int pos = 0;
        for (int idx = 0; ; idx++) {
            int nl = pos;
            while (nl < headEnd && raw[nl] != '\n') nl++;
            int le = nl;
            if (le > pos && raw[le - 1] == '\r') le--;
            String h = new String(raw, pos, le - pos, StandardCharsets.UTF_8);
            int col = h.indexOf(':');
            boolean keep = true;
            String restoredBy = null;
            if (idx == 0) col = -1;
            else if (col > 0) {
                String name = h.substring(0, col);
                if (name.equalsIgnoreCase("Content-Encoding")) encoding = h.substring(col + 1).trim().toLowerCase();
                String why = HeaderFilter.why(drop, name);
                if (why != null && HeaderFilter.why(always, name) != null) why = null;
                Boolean f = forced.get(idx); // per-capture override: true = removed, false = kept
                keep = f != null ? !f : why == null;
                if (!keep) doc.removed.add(new Doc.Removed(doc.lines.size(), h, f != null ? "this capture (manual)" : why, idx, f != null));
                else if (f != null && why != null) restoredBy = why;
            }
            if (keep) {
                Doc.Line dl = line(h, idx == 0 ? Doc.Kind.START : Doc.Kind.HEADER, col, mapOn ? offsets(h, pos) : null);
                dl.hdr = idx;
                dl.restoredBy = restoredBy;
                doc.lines.add(dl);
            }
            if (nl >= headEnd) break;
            pos = nl + 1;
        }
        byte[] body = Arrays.copyOfRange(raw, Math.min(bodyStart, raw.length), raw.length);
        if (body.length > 0) {
            doc.lines.add(new Doc.Line("", Doc.Kind.HEADER, -1)); // blank separator
            byte[] dec = decode(body, encoding);
            boolean decoded = dec != body;
            if (isBinary(dec)) {
                doc.lines.add(new Doc.Line("[binary " + dec.length + " bytes]", Doc.Kind.NOTE, -1));
            } else {
                boolean cut = dec.length > MAX_BODY_BYTES;
                String text = new String(dec, 0, Math.min(dec.length, MAX_BODY_BYTES), StandardCharsets.UTF_8);
                // char -> source offset: raw byte offset, or (decoded bodies) a separate namespace above raw.length
                int[] cb = mapOn ? offsets(text, decoded ? raw.length + 1 : bodyStart) : null;
                String disp = text;
                int[] dm = cb;
                JsonFmt.Pretty pj = (pretty || s.colorJson) && JsonFmt.looksLikeJson(text) ? JsonFmt.pretty(text) : null;
                JsonFmt.Pretty fmt = pj != null || !pretty || !MarkupFmt.looksLikeMarkup(text) ? pj : MarkupFmt.pretty(text); // XML/HTML
                if (fmt != null && pretty) {
                    disp = fmt.text();
                    if (cb != null) {
                        dm = new int[disp.length()];
                        for (int i = 0; i < dm.length; i++) dm[i] = fmt.src()[i] < 0 ? -1 : cb[fmt.src()[i]];
                    }
                }
                List<Doc.Line> bl = new ArrayList<>();
                for (int st = 0; ; ) {
                    int nl = disp.indexOf('\n', st), end = nl < 0 ? disp.length() : nl, le = end;
                    if (le > st && disp.charAt(le - 1) == '\r') le--;
                    bl.add(line(disp.substring(st, le), Doc.Kind.BODY, -1, dm == null ? null : Arrays.copyOfRange(dm, st, le)));
                    if (nl < 0) break;
                    st = nl + 1;
                }
                if (bl.size() > 1 && bl.get(bl.size() - 1).text.isEmpty()) bl.remove(bl.size() - 1);
                if (pj != null && s.colorJson) {
                    StringBuilder all = new StringBuilder();
                    for (Doc.Line l : bl) all.append(l.text).append('\n');
                    byte[] st = JsonFmt.styles(all.toString());
                    int off = 0;
                    for (Doc.Line l : bl) {
                        l.styles = Arrays.copyOfRange(st, off, off + l.text.length());
                        off += l.text.length() + 1;
                    }
                }
                doc.lines.addAll(bl);
                if (cut) doc.lines.add(new Doc.Line(TRUNC_MARKER, Doc.Kind.NOTE, -1));
            }
        }
        if (rules) {
            Highlighter.apply(doc, s.rules);
            if (c != null && c.extra() != null) Highlighter.apply(doc, c.extra(), false);
        }
        if (c != null && c.sel() != null && !Highlighter.select(doc, c.sel().start(), c.sel().end())) {
            doc.selectionNote = "editor selection could not be mapped to the displayed text (hidden header, decoded body or "
                    + "out of range); fell back to literal per-line highlight";
            Highlighter.apply(doc, c.sel().fallback(), false);
        }
        if (ov != null && !ov.manual.isEmpty()) { // manual highlights: re-anchored on the source offsets, then explicit spans
            doc.manual = Manual.resolve(doc, ov.manual);
            Manual.apply(doc, doc.manual);
        }
        if (mask) Highlighter.mask(doc, s.maskPatterns);
        return doc;
    }

    /**
     * Replaces the lines of every resolved collapse highlight by one "[... N lines omitted ...]" note. Call after prepare and
     * before layout/export (line indices of removed headers and manual highlights are stale afterwards).
     */
    public static void collapse(Doc doc) {
        List<Manual> cs = new ArrayList<>();
        for (Manual m : doc.manual) if (m.isCollapse() && !m.hidden() && m.line1() < doc.lines.size()) cs.add(m);
        cs.sort((a, b) -> Integer.compare(b.line0(), a.line0()));
        int floor = Integer.MAX_VALUE; // lowest line already collapsed; overlapping ranges are skipped
        for (Manual m : cs) {
            if (m.line1() >= floor) continue;
            int n = m.line1() - m.line0() + 1;
            doc.lines.subList(m.line0(), m.line1() + 1).clear();
            doc.lines.add(m.line0(), new Doc.Line("[... " + n + (n == 1 ? " line" : " lines") + " omitted ...]", Doc.Kind.NOTE, -1));
            floor = m.line0();
        }
    }

    /** Tabs to four spaces, other control characters to '.', so one char = one cell; map (optional) is remapped alongside. */
    private static Doc.Line line(String t, Doc.Kind kind, int nameEnd, int[] map) {
        StringBuilder sb = new StringBuilder(t.length());
        int[] om = map == null ? null : new int[t.length() * 4];
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            int reps = c == '\t' ? 4 : 1;
            for (int k = 0; k < reps; k++) {
                if (om != null) om[sb.length()] = map[i];
                sb.append(c == '\t' ? ' ' : c < 0x20 || c == 0x7f ? '.' : c);
            }
        }
        Doc.Line l = new Doc.Line(sb.toString(), kind, nameEnd);
        if (om != null) l.map = Arrays.copyOf(om, sb.length());
        return l;
    }

    /** Raw byte offset of each char of s, given the byte offset of s[0] (exact for valid UTF-8 input). */
    static int[] offsets(String s, int base) {
        int[] m = new int[s.length()];
        int o = base;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i), n = Character.charCount(cp);
            int bl = cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4;
            for (int k = 0; k < n; k++) m[i + k] = o;
            o += bl;
            i += n;
        }
        return m;
    }

    /**
     * Inflates gzip/deflate/br (comma-separated chains are undone right to left). On failure the bytes decoded so far
     * are kept (then usually shown as binary). Returns the same array instance when nothing was decoded.
     */
    public static byte[] decode(byte[] body, String enc) {
        String[] parts = enc.split(",");
        byte[] cur = body;
        for (int i = parts.length - 1; i >= 0; i--) {
            String e = parts[i].trim();
            try {
                InputStream src = new ByteArrayInputStream(cur);
                InputStream in = switch (e) {
                    case "gzip", "x-gzip" -> new GZIPInputStream(src);
                    case "deflate" -> new InflaterInputStream(src);
                    case "br" -> new BrotliInputStream(src);
                    default -> null;
                };
                if (in == null) continue;
                try (in) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while (out.size() <= MAX_BODY_BYTES + 8192 && (n = in.read(buf)) > 0) out.write(buf, 0, n);
                    cur = out.toByteArray();
                }
            } catch (Exception ex) {
                return cur;
            }
        }
        return cur;
    }

    static boolean isBinary(byte[] b) {
        int n = Math.min(b.length, 1024), bad = 0;
        for (int i = 0; i < n; i++) {
            int v = b[i] & 0xff;
            if (v == 0) return true;
            if (v < 0x20 && v != '\t' && v != '\n' && v != '\r') bad++;
        }
        if (bad * 10 > n) return true;
        String t = new String(b, 0, n, StandardCharsets.UTF_8);
        int repl = 0;
        for (int i = 0; i < t.length(); i++) if (t.charAt(i) == '�') repl++;
        // a multi-byte char cut at the sample boundary yields at most 1-2 replacement chars
        return repl > 2 && repl * 10 > t.length();
    }
}
