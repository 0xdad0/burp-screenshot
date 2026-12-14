package shot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import shot.core.*;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Self-checks for default masks, regex time-box, markup pretty-print, mask/collapse edits, embed text, scale and callouts. */
class ImprovementsTest {
    private static byte[] b(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    private static String all(Doc d) {
        StringBuilder sb = new StringBuilder();
        for (Doc.Line l : d.lines) sb.append(l.text).append('\n');
        return sb.toString();
    }

    private static Settings keepAll() {
        Settings s = new Settings();
        s.removeHeaders = List.of(); // so the masks, not header removal, have to hide the secrets
        return s;
    }

    @Test
    void defaultMasksHideCommonSecrets() {
        String jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2lnbmF0dXJl";
        byte[] req = b("GET /x?api_key=KEY123 HTTP/1.1\r\nHost: h\r\nAuthorization: Basic dXNlcjpwYXNz\r\nCookie: sid=COOKIE1; other=COOKIE2\r\n"
                + "X-Tok: Bearer BEARER99\r\n\r\n{\"jwt\":\"" + jwt + "\"}");
        byte[] res = b("HTTP/1.1 200 OK\r\nSet-Cookie: session=SETCOOKIE; Path=/; HttpOnly\r\n\r\nok");
        Settings s = keepAll();
        assertTrue(s.maskEnabled, "masking is on by default");
        String rq = all(Prep.prepare(req, true, s, null)), rs = all(Prep.prepare(res, false, s, null));
        for (String secret : new String[]{"KEY123", "dXNlcjpwYXNz", "COOKIE1", "COOKIE2", "BEARER99", jwt}) assertFalse(rq.contains(secret), secret + " leaked:\n" + rq);
        assertFalse(rs.contains("SETCOOKIE"), rs);
        assertTrue(rs.contains("Path=/; HttpOnly"), "only the value is masked: " + rs);
    }

    @Test
    void catastrophicRegexTimesOutInsteadOfHanging() {
        String line = "a".repeat(40) + "!";
        Pattern evil = Pattern.compile("(.*a){20}b"); // the JDK memoizes (a+)+ style loops; this one still backtracks exponentially
        long t0 = System.nanoTime();
        assertThrows(Rx.Timeout.class, () -> Rx.matcher(evil, line, 50).find());
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 3000);

        Settings s = keepAll();
        s.rules = List.of(new Rule(true, "evil", Rule.Target.BOTH, Rule.Scope.ANY, "(.*a){20}b", false, "", 0));
        s.maskPatterns = List.of("(.*a){20}b");
        Doc d = Prep.prepare(b("POST / HTTP/1.1\r\nHost: h\r\n\r\n" + line), true, s, null);
        assertFalse(d.warnings.isEmpty());
        assertEquals("█".repeat(line.length()), d.lines.get(d.lines.size() - 1).text, "a mask that cannot finish fails closed");
    }

    @Test
    void markupPrettyPrintKeepsSourceMapAndRawBlocks() {
        String in = "<html><head><title>T</title><script>if(a<b){x()}</script></head><body><p>Hi <b>there</b></p><br><img src=\"a>b\"/></body></html>";
        JsonFmt.Pretty p = MarkupFmt.pretty(in);
        assertNotNull(p);
        assertTrue(p.text().contains("<title>T</title>"), p.text());
        assertTrue(p.text().contains("<script>if(a<b){x()}</script>"), "script copied verbatim: " + p.text());
        assertTrue(p.text().contains("\n    <p>"), "children are indented: " + p.text());
        for (int i = 0; i < p.text().length(); i++) {
            if (p.src()[i] >= 0) assertEquals(in.charAt(p.src()[i]), p.text().charAt(i), "map at " + i);
        }
        assertNull(MarkupFmt.pretty("<a href=\"x"), "unterminated markup is left alone");
        assertFalse(MarkupFmt.looksLikeMarkup("{\"a\":1}"));
        Settings s = keepAll();
        s.prettyJson = true;
        Doc d = Prep.prepare(b("HTTP/1.1 200 OK\r\n\r\n<ul><li>a</li><li>b</li></ul>"), false, s, null);
        assertTrue(all(d).contains("\n  <li>a</li>\n"), all(d));
    }

    @Test
    void maskAndCollapseEditsApplyToTheCapture() {
        byte[] raw = b("HTTP/1.1 200 OK\r\nA: 1\r\nB: 2\r\nC: 3\r\nD: 4\r\n\r\n{\"user\":\"alice\",\"other\":\"alice\"}");
        Settings s = keepAll();
        s.maskEnabled = false;
        Overrides ov = new Overrides();
        ov.wantMaps = true;
        Prep.Ctx ctx = new Prep.Ctx(List.of(), null, null, ov);
        Doc d0 = Prep.prepare(raw, false, s, ctx);
        String src = new String(raw, StandardCharsets.ISO_8859_1);
        int a = src.indexOf("alice");
        ov.manual.addAll(Manual.fromSource(d0, false, a, a + 5, Manual.MASK, 0).stream().map(m -> m.withId(1)).toList());
        int c0 = src.indexOf("B: 2"), c1 = src.indexOf("C: 3") + 4;
        ov.manual.addAll(Manual.fromSource(d0, false, c0, c1, Manual.COLLAPSE, 0).stream().map(m -> m.withId(2)).toList());
        Doc d = Prep.prepare(raw, false, s, ctx);
        Prep.collapse(d);
        String t = all(d);
        assertTrue(t.contains("\"user\":\"█████\""), t);
        assertTrue(t.contains("\"other\":\"alice\""), "only the selected occurrence is masked: " + t);
        assertTrue(t.contains("[... 2 lines omitted ...]") && !t.contains("B: 2") && !t.contains("C: 3") && t.contains("D: 4"), t);
    }

    @Test
    void embedTextAndCounter(@TempDir Path dir) throws Exception {
        Settings s = new Settings();
        s.outputDir = dir.toString();
        s.embedClipboard = true;
        s.figureCounter = 7;
        Map<String, String> ctx = Names.ctx(java.time.LocalDateTime.now(), "shop.example.com", "POST", "/api/login?x=1");
        Opts o = Opts.from(s);
        o.clipboard = true;
        BufferedImage img = ShotRenderer.render(b("POST /api/login HTTP/1.1\r\nHost: h\r\n\r\n"), null, s, o, null, null, ctx);
        Output.deliver(img, s, o, ctx);
        assertEquals(8, s.figureCounter);
        try (var files = Files.list(dir)) { assertEquals(1, files.count()); }
        String e = Output.embed(dir.resolve("shot.png"), s, ctx);
        assertEquals("![[shot.png]]\n\n*Figure 8 – POST shop.example.com/api/login*", e);
    }

    @Test
    void scaleMultipliesPixelsAndCalloutLegendAddsAStrip() {
        byte[] req = b("GET /a HTTP/1.1\r\nHost: shop.example.com\r\nX-Id: 42\r\n\r\n");
        Settings s = new Settings();
        s.scale = 1;
        s.rules = List.of(RulePresets.headerValue("X-Id"), RulePresets.urlPath());
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.REQUEST;
        BufferedImage base = ShotRenderer.render(req, null, s, o, null, null, Map.of());
        s.scale = 2;
        BufferedImage x2 = ShotRenderer.render(req, null, s, o, null, null, Map.of());
        assertEquals(base.getWidth() * 2, x2.getWidth());
        assertEquals(base.getHeight() * 2, x2.getHeight());
        s.scale = 1;
        s.callouts = true;
        BufferedImage badges = ShotRenderer.render(req, null, s, o, null, null, Map.of());
        assertEquals(base.getHeight(), badges.getHeight(), "badges alone do not change the size");
        s.calloutLegend = true;
        BufferedImage legend = ShotRenderer.render(req, null, s, o, null, null, Map.of());
        assertTrue(legend.getHeight() > base.getHeight(), "two highlights give a two-line legend");
        String out = System.getProperty("shot.sample.out", "");
        if (!out.isEmpty()) { // eyeball check: gradle test -Dshot.sample.out=<folder>
            s.scale = 2;
            s.maskEnabled = true;
            byte[] r2 = b("POST /api/login?x=1 HTTP/1.1\r\nHost: shop.example.com\r\nAuthorization: Bearer abc.def.ghi\r\nX-Id: 42\r\nContent-Type: application/xml\r\n\r\n<a><b>1</b><c>two</c></a>");
            s.prettyJson = true;
            Opts o2 = Opts.from(s);
            o2.mode = Settings.Mode.REQUEST;
            try { javax.imageio.ImageIO.write(ShotRenderer.render(r2, null, s, o2, null, null, Map.of()), "png", new java.io.File(out, "callouts-x2.png")); }
            catch (java.io.IOException e) { throw new RuntimeException(e); }
        }
    }
}
