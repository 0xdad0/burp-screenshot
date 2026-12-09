package shot;

import org.junit.jupiter.api.Test;
import shot.core.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Pure logic behind the interactive "edit highlights" window. */
class EditorLogicTest {
    private static byte[] b(String s) { return s.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8); }

    private static final String JSON = "{\"name\":\"été café\",\"role\":\"administrator\",\"n\":12,\"list\":[1,2]}";
    private static final byte[] REQ = b("POST /api/login?next=%2Fhome&id=7 HTTP/1.1\nHost: shop.example.com\nCookie: session=abc123; theme=dark\n"
            + "Authorization: Bearer abc.def\nContent-Type: application/json\n\n" + JSON);

    private static Doc prep(byte[] raw, Settings s, Overrides ov) {
        ov.wantMaps = true;
        return Prep.prepare(raw, true, s, new Prep.Ctx(null, null, null, ov));
    }

    /** Manual pieces for a needle found in the pane text. */
    private static List<Manual> pick(Doc d, String needle, int rgb, int width) {
        Display disp = Display.of(d);
        int off = disp.text.indexOf(needle);
        assertTrue(off >= 0, needle);
        return Manual.fromSegments(d, true, disp.segments(off, off + needle.length()), rgb, width);
    }

    private static String spans(Doc d, int rule) {
        StringBuilder sb = new StringBuilder();
        for (Doc.Line l : d.lines) for (Doc.Span sp : l.spans) if (sp.rule() == rule) sb.append(l.text, sp.start(), sp.end()).append('|');
        return sb.toString();
    }

    @Test
    void displayMapping() {
        Doc d = prep(REQ, new Settings(), new Overrides());
        Display disp = Display.of(d);
        // removed headers stay visible, marked
        assertTrue(disp.rows.stream().anyMatch(r -> r.removed() && r.text().startsWith("Cookie") && r.note().contains("profile list: Cookie")));
        assertTrue(disp.text.contains("- Cookie: session=abc123; theme=dark    <- removed by profile list: Cookie\n"));
        assertTrue(disp.text.startsWith("  POST /api/login"));
        // a selection across two lines gives one segment per kept line; removed rows are skipped
        int a = disp.text.indexOf("shop.example.com"), e = disp.text.indexOf("application/json") + 4;
        List<Display.Seg> segs = disp.segments(a, e);
        assertEquals(2, segs.size(), "Host line and Content-Type line (Cookie/Authorization rows are removed in between)");
        assertEquals("shop.example.com", d.lines.get(segs.get(0).docLine()).text.substring(segs.get(0).start(), segs.get(0).end()));
        assertEquals("Content-Type: appl", d.lines.get(segs.get(1).docLine()).text.substring(segs.get(1).start(), segs.get(1).end()));
        // round trip offset <-> (line, col)
        int row = disp.rowAt(a);
        assertEquals(segs.get(0).docLine(), disp.rows.get(row).docLine());
        assertEquals(a, disp.paneOffset(segs.get(0).docLine(), segs.get(0).start()));
        assertEquals(segs.get(0).start(), disp.col(row, a));
    }

    @Test
    void manualNonAsciiAndReanchor() {
        Settings s = new Settings();
        Overrides ov = new Overrides();
        Doc raw = prep(REQ, s, ov);
        List<Manual> m = pick(raw, "été café", 0x0066FF, 3);
        assertEquals(1, m.size());
        assertEquals("été café", m.get(0).text());
        assertTrue(m.get(0).src0() >= 0 && m.get(0).src1() > m.get(0).src0());
        // the source anchor really points at the bytes (UTF-8: e-acute is 2 bytes)
        String bodyStr = new String(REQ, StandardCharsets.ISO_8859_1);
        assertEquals(bodyStr.indexOf("Ã©tÃ©"), m.get(0).src0());

        // switch pretty-print on: the same highlight is re-anchored on the new line/columns
        ov.pretty = true;
        ov.manual.add(m.get(0).withId(1));
        Doc pretty = prep(REQ, s, ov);
        Manual r = pretty.manual.get(0);
        assertTrue(r.line0() >= 0 && r.line0() != m.get(0).line0());
        assertEquals("été café", pretty.lines.get(r.line0()).text.substring(r.col0(), r.col1()));
        assertTrue(pretty.lines.get(r.line0()).text.startsWith("  \"name\": "));
        assertEquals("été café|", spans(pretty, -2), "explicit span handed to the renderer");
        // and back to raw
        ov.pretty = false;
        Doc again = prep(REQ, s, ov);
        assertEquals("été café|", spans(again, -2));
    }

    @Test
    void multiLineAndWrapped() {
        Settings s = new Settings();
        s.prettyJson = true;
        Overrides ov = new Overrides();
        Doc d = prep(REQ, s, ov);
        Display disp = Display.of(d);
        int a = disp.text.indexOf("\"role\""), e = disp.text.indexOf("\"n\"") + 3; // spans two pretty lines
        List<Manual> ms = Manual.fromSegments(d, true, disp.segments(a, e), -1, 0);
        assertEquals(1, ms.size(), "ONE manual highlight for the whole multi-line selection");
        assertTrue(ms.get(0).multiLine());
        assertEquals("\"role\": \"administrator\",\n  \"n\"", ms.get(0).text());
        ov.manual.add(ms.get(0).withId(7));
        Doc d2 = prep(REQ, s, ov);
        assertEquals("\"role\": \"administrator\",|\"n\"|", spans(d2, -2));
        List<Doc.Span> pieces = d2.lines.stream().flatMap(x -> x.spans.stream()).filter(x -> x.rule() == -2).toList();
        assertEquals(2, pieces.size());
        assertEquals(7, pieces.get(0).gid());
        assertEquals(7, pieces.get(1).gid(), "the pieces of one highlight share a group id");
        // a long manual span wraps into one box per visual row
        Doc.Line l = new Doc.Line("abcdefghijklmnopqrstuvwxy", Doc.Kind.BODY, -1);
        Doc w = new Doc(true);
        w.lines.add(l);
        Manual long1 = new Manual(1, true, 0, 3, 0, 23, -1, -1, -1, 0, l.text.substring(3, 23));
        w.manual = Manual.resolve(w, List.of(long1));
        Manual.apply(w, w.manual);
        var vl = Layout.layout(w, c -> 8, 80, true, 0); // 10 chars per row
        assertEquals(3, vl.size());
        assertEquals(List.of(new Doc.Span(3, 10, -1, 0, -2, 1)), vl.get(0).spans(), "wrapped pieces share the group id");
        assertEquals(List.of(new Doc.Span(0, 10, -1, 0, -2, 1)), vl.get(1).spans());
        assertEquals(List.of(new Doc.Span(0, 3, -1, 0, -2, 1)), vl.get(2).spans());
    }

    @Test
    void headerToggles() {
        Settings s = new Settings();
        s.maskEnabled = false;
        Overrides ov = new Overrides();
        Doc base = prep(REQ, s, ov);
        int hostHdr = base.lines.stream().filter(l -> l.text.startsWith("Host")).findFirst().orElseThrow().hdr;
        Doc.Removed cookie = base.removed.stream().filter(r -> r.text().startsWith("Cookie")).findFirst().orElseThrow();
        assertTrue(hostHdr > 0 && cookie.idx() > 0);
        // a manual highlight on the Host value
        ov.manual.add(pick(base, "shop.example.com", -1, 0).get(0).withId(1));

        ov.setRemoved(true, hostHdr, true);    // remove Host for this capture
        ov.setRemoved(true, cookie.idx(), false); // restore Cookie for this capture
        Doc d = prep(REQ, s, ov);
        assertTrue(d.lines.stream().noneMatch(l -> l.text.startsWith("Host")));
        Doc.Line ck = d.lines.stream().filter(l -> l.text.startsWith("Cookie")).findFirst().orElseThrow();
        assertEquals("profile list: Cookie", ck.restoredBy);
        Doc.Removed host = d.removed.stream().filter(r -> r.text().startsWith("Host")).findFirst().orElseThrow();
        assertTrue(host.manual());
        assertEquals(-1, d.manual.get(0).line0(), "highlight on a removed header is hidden, not lost");
        Display disp = Display.of(d);
        assertTrue(disp.text.contains("+ Cookie: session=abc123; theme=dark    <- restored for this capture (was removed by profile list: Cookie)"));
        assertTrue(disp.text.contains("- Host: shop.example.com    <- removed for this capture"));

        ov.setRemoved(true, hostHdr, false);   // put Host back: the highlight reappears
        Doc back = prep(REQ, s, ov);
        assertEquals("shop.example.com|", spans(back, -2));
        // per-capture mask / rules switches
        ov.mask = true;
        s.maskPatterns = List.of("(?<=session=)\\w+");
        Doc masked = prep(REQ, s, ov);
        assertTrue(masked.lines.stream().anyMatch(l -> l.text.contains("session=██████")));
        ov.applyRules = false;
        s.rules.add(RulePresets.headerValue("Host"));
        assertEquals("", spans(prep(REQ, s, ov), 0), "profile rules off");
        ov.applyRules = true;
        assertEquals("shop.example.com|", spans(prep(REQ, s, ov), 0));
    }

    @Test
    void undoRedo() {
        Doc d = prep(REQ, new Settings(), new Overrides());
        ManualModel mm = new ManualModel();
        mm.add(pick(d, "shop.example.com", -1, 0));
        mm.add(pick(d, "application/json", -1, 0));
        assertEquals(List.of(1, 2), mm.list().stream().map(Manual::id).toList());
        mm.remove(List.of(1));
        assertEquals(1, mm.list().size());
        mm.clear();
        assertTrue(mm.list().isEmpty());
        assertTrue(mm.undo());
        assertEquals(1, mm.list().size());
        assertTrue(mm.undo());
        assertEquals(2, mm.list().size());
        assertTrue(mm.redo());
        assertEquals(1, mm.list().size());
        mm.updateResolved(List.of(mm.list().get(0).withStyle(5, 5))); // does not create an undo step
        assertEquals(5, mm.list().get(0).rgb());
        assertTrue(mm.undo());
        assertTrue(mm.undo());
        assertTrue(mm.undo());
        assertFalse(mm.undo());
        mm.add(pick(d, "Host", -1, 0)); // a new action clears redo
        assertFalse(mm.canRedo());
    }

    private static Promote.Suggestion sug(Settings s, String needle, boolean pretty, boolean request) { return sug(s, "", needle, pretty, request); }

    private static Promote.Suggestion sug(Settings s, String lineHas, String needle, boolean pretty, boolean request) {
        s.prettyJson = pretty;
        Doc d = Prep.prepare(REQ, request, s, new Prep.Ctx(null, null, null, onlyMaps()));
        for (int i = 0; i < d.lines.size(); i++) {
            Doc.Line l = d.lines.get(i);
            int at = l.text.indexOf(needle);
            if (at >= 0 && l.text.contains(lineHas)) return Promote.suggest(l.text, l.kind, l.nameEnd, request, at, at + needle.length());
        }
        throw new AssertionError(needle);
    }

    private static Overrides onlyMaps() { Overrides o = new Overrides(); o.wantMaps = true; return o; }

    @Test
    void promoteSuggestions() {
        Settings s = new Settings();
        s.maskEnabled = false;
        s.removeHeaders = List.of();
        Promote.Suggestion h = sug(s, "shop.example.com", false, true);
        assertEquals(RulePresets.headerValue("Host").regex(), h.rule().regex());
        assertEquals(Rule.Target.REQUEST, h.rule().target());
        assertFalse(h.rule().literal());
        Promote.Suggestion part = sug(s, "example", false, true);
        assertTrue(part.rule().literal());
        assertEquals("example", part.rule().regex());
        assertEquals(RulePresets.cookieValue("session").regex(), sug(s, "abc123", false, true).rule().regex());
        assertEquals(RulePresets.jsonField("role").regex(), sug(s, "\"administrator\"", true, true).rule().regex(), "pretty JSON, with quotes");
        assertEquals(RulePresets.jsonField("role").regex(), sug(s, "administrator", true, true).rule().regex(), "inside the quotes");
        assertEquals(RulePresets.jsonField("n").regex(), sug(s, "\"n\":", "12", false, true).rule().regex(), "compact JSON line");
        assertEquals(RulePresets.parameter("next").regex(), sug(s, "%2Fhome", false, true).rule().regex(), "query parameter on the request line");
        Promote.Suggestion lit = sug(s, "Bearer", false, false);
        assertTrue(lit.rule().literal());
        assertEquals(Rule.Target.RESPONSE, lit.rule().target());
        // each suggested rule matches exactly what was selected when applied back to the message
        Settings t = new Settings();
        t.removeHeaders = List.of();
        t.rules.add(sug(s, "administrator", true, true).rule());
        t.prettyJson = true;
        Doc d = Prep.prepare(REQ, true, t, null);
        assertEquals("\"administrator\"|", spans(d, 0));
    }

    @Test
    void burpSelectionToManual() {
        Settings s = new Settings();
        s.prettyJson = true;
        Doc d = prep(REQ, s, new Overrides());
        String all = new String(REQ, StandardCharsets.ISO_8859_1);
        int a = all.indexOf("administrator"), bEnd = all.indexOf("\"n\"") + 3;
        List<Manual> ms = Manual.fromSource(d, true, a, bEnd, -1, 0);
        assertEquals(1, ms.size(), "one highlight for the whole selection");
        assertEquals("administrator\",\n\"n\"", ms.get(0).text());
        assertTrue(ms.get(0).multiLine());
        assertTrue(Manual.fromSource(d, true, 0, 0, -1, 0).isEmpty());
    }

    @Test
    void renderWithOverridesAndSamples() throws Exception {
        Settings s = new Settings();
        s.width = 620;
        s.showLabels = true;
        s.prettyJson = true;
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.REQUEST;
        var ctx = Names.ctx(LocalDateTime.now(), "shop.example.com", "POST", "/api/login");
        BufferedImage plain = ShotRenderer.render(REQ, null, s, o, null, null, ctx);

        Overrides ov = new Overrides();
        Doc d = prep(REQ, s, ov);
        Doc.Removed cookie = d.removed.stream().filter(r -> r.text().startsWith("Cookie")).findFirst().orElseThrow();
        int hostHdr = d.lines.stream().filter(l -> l.text.startsWith("Host")).findFirst().orElseThrow().hdr;
        Doc.Removed auth = d.removed.stream().filter(r -> r.text().startsWith("Authorization")).findFirst().orElseThrow();
        ov.setRemoved(true, cookie.idx(), false);
        ov.setRemoved(true, auth.idx(), false);
        ov.setRemoved(true, hostHdr, true);
        ov.manual.add(pick(d, "/api/login", -1, 0).get(0).withId(1));
        ov.manual.add(pick(d, "\"administrator\"", 0x0066FF, 3).get(0).withId(2));
        Display disp = Display.of(d);
        int a = disp.text.indexOf("\"role\""), e = disp.text.indexOf("\"n\"") + 3;
        int id = 3;
        for (Manual m : Manual.fromSegments(d, true, disp.segments(a, e), 0x00A050, 2)) ov.manual.add(m.withId(id++));
        o.overrides = ov;
        o.overrides.wantMaps = false;
        BufferedImage img = ShotRenderer.render(REQ, null, s, o, null, null, ctx);
        assertEquals(plain.getWidth(), img.getWidth());
        assertNotEquals(plain.getHeight(), img.getHeight(), "restored Cookie and Authorization, removed Host: +1 line");
        assertTrue(count(img, 0xE02020) > 100, "default red manual boxes");
        assertTrue(count(img, 0x0066FF) > 50 && count(img, 0x00A050) > 50);
        assertEquals(0, count(plain, 0x0066FF));

        String out = System.getProperty("shot.sample.out", "");
        if (out.isEmpty()) return;
        File dir = new File(out);
        dir.mkdirs();
        ImageIO.write(img, "png", new File(dir, "sample-manual-highlights.png"));
        // narrow width: boxes wrap per row; rules off, only manual spans remain; masking on for this capture only
        s.width = 420;
        s.maskPatterns = List.of("(?<=session=)\\w+");
        ov.applyRules = false;
        ov.mask = true;
        s.rules.add(RulePresets.headerValue("Authorization"));
        ImageIO.write(ShotRenderer.render(REQ, null, s, o, null, null, ctx), "png", new File(dir, "sample-manual-narrow-masked.png"));
    }

    private static int count(BufferedImage img, int rgb) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++)
            for (int x = 0; x < img.getWidth(); x++) {
                int p = img.getRGB(x, y) & 0xFFFFFF;
                if (Math.abs(((p >> 16) & 255) - ((rgb >> 16) & 255)) < 12 && Math.abs(((p >> 8) & 255) - ((rgb >> 8) & 255)) < 12
                        && Math.abs((p & 255) - (rgb & 255)) < 12) n++;
            }
        return n;
    }
}
