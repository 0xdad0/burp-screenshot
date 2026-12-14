package shot;

import org.junit.jupiter.api.Test;
import shot.core.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Pure logic behind the improved settings tab: presets, literal rules, tester classification, side-by-side plan. */
class SettingsLogicTest {
    private static byte[] b(String s) { return s.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8); }

    private static final byte[] REQ = b("POST /api/v1/login?next=%2Fhome&id=7 HTTP/1.1\nHost: shop.example.com\nXxDebug: 1\nX.Debug: 2\n"
            + "Cookie: session=abc123; theme=dark\nAuthorization: Bearer abc.def-1\nContent-Type: application/x-www-form-urlencoded\n\n"
            + "user=alice&id=42&token=eyJhbGciOiJI.eyJzdWIiOiIx.c2ln");
    private static final byte[] RES = b("HTTP/1.1 200 OK\nServer: Apache/2.4.49 (Unix)\nSet-Cookie: session=0123456789abcdef; Path=/\n"
            + "Content-Type: application/json\n\n{\"role\":\"administrator\",\"used\":12,\"ok\":true,\"id\":\"a.b\"}");

    /** Texts highlighted by one rule on one message (headers removal off so presets see every header). */
    private static String hits(Rule r, byte[] raw, boolean request) {
        Settings s = new Settings();
        s.removeHeaders = List.of();
        s.maskEnabled = false; // masking is on by default and would hide the values the rules match
        s.prettyJson = true;
        s.rules.add(r);
        Doc d = Prep.prepare(raw, request, s, null);
        StringBuilder sb = new StringBuilder();
        for (Doc.Line l : d.lines) for (Doc.Span sp : l.spans) sb.append(l.text, sp.start(), sp.end()).append('|');
        return sb.toString();
    }

    @Test
    void escapingAndLiteralRules() {
        assertEquals("a\\.b\\[c\\]\\(d\\)", RulePresets.escape("a.b[c](d)"));
        Rule lit = RulePresets.literalText("a.b(c)");
        assertTrue(lit.literal());
        assertNull(lit.error());
        assertEquals("a.b(c)|", hits(lit, b("GET / HTTP/1.1\nHost: aXb(c) a.b(c)\n\n"), true), "only the verbatim occurrence");
        // the same text as a regex is invalid, as a literal it is fine
        Rule asRegex = new Rule(true, Rule.Target.BOTH, Rule.Scope.ANY, "a.b(c", "", 0);
        assertNotNull(asRegex.error());
        assertNull(new Rule(true, "", Rule.Target.BOTH, Rule.Scope.ANY, "a.b(c", true, "", 0).error());
        // old JSON without name/literal still loads
        Rule old = Rule.fromMap(oldMap());
        assertEquals("", old.name());
        assertFalse(old.literal());
        assertEquals(old, Rule.fromMap(old.toMap()));
    }

    /** An old-style rule map (no name, no literal). */
    private static Map<String, Object> oldMap() {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("enabled", true); m.put("target", "REQUEST"); m.put("scope", "BODY"); m.put("regex", "x"); m.put("color", ""); m.put("width", 0L);
        return m;
    }

    @Test
    void presetRegexBuilders() {
        assertEquals("Apache/2.4.49 (Unix)|", hits(RulePresets.headerValue("Server"), RES, false));
        assertEquals("1|", hits(RulePresets.headerValue("XxDebug"), REQ, true), "header name is escaped: X.Debug does not match XxDebug");
        assertEquals("2|", hits(RulePresets.headerValue("X.Debug"), REQ, true));
        assertEquals("Server: Apache/2.4.49 (Unix)|", hits(RulePresets.headerLine("Server"), RES, false));
        assertEquals("abc123|", hits(RulePresets.cookieValue("session"), REQ, true));
        assertEquals("0123456789abcdef|", hits(RulePresets.cookieValue("session"), RES, false));
        assertEquals("\"administrator\"|", hits(RulePresets.jsonField("role"), RES, false));
        assertEquals("12|", hits(RulePresets.jsonField("used"), RES, false));
        assertEquals("true|", hits(RulePresets.jsonField("ok"), RES, false));
        assertEquals("\"a.b\"|", hits(RulePresets.jsonField("id"), RES, false));
        assertEquals("%2Fhome|", hits(RulePresets.parameter("next"), REQ, true).split("\\|")[0] + "|");
        assertTrue(hits(RulePresets.parameter("id"), REQ, true).contains("7|") && hits(RulePresets.parameter("id"), REQ, true).contains("42|"));
        assertEquals("alice|", hits(RulePresets.parameter("user"), REQ, true));
        String bj = hits(RulePresets.bearerOrJwt(), REQ, true);
        assertTrue(bj.contains("Bearer abc.def-1|") && bj.contains("eyJhbGciOiJI.eyJzdWIiOiIx.c2ln|"), bj);
        assertEquals("/api/v1/login|", hits(RulePresets.urlPath(), REQ, true));
        assertEquals("HTTP/1.1 200 OK|", hits(RulePresets.statusLine(), RES, false));
        assertEquals("", hits(RulePresets.statusLine(), REQ, true), "response-only preset ignores the request");
        for (Rule r : List.of(RulePresets.headerValue("a+b"), RulePresets.cookieValue("c(d"), RulePresets.jsonField("k\"q"), RulePresets.parameter("p[]")))
            assertNull(r.error(), r.name());
    }

    @Test
    void testerClassification() {
        Settings s = new Settings(); // default removal list includes Cookie, Authorization, Accept*, Sec-*
        s.rules.add(RulePresets.headerValue("Host"));
        s.rules.add(new Rule(true, Rule.Target.BOTH, Rule.Scope.ANY, "(unclosed", "", 0)); // invalid: skipped, no exception
        s.rules.add(new Rule(false, Rule.Target.BOTH, Rule.Scope.ANY, "alice", "", 0)); // disabled
        s.rules.add(RulePresets.literalText("alice"));
        s.maskEnabled = true;
        s.maskPatterns = List.of("(?<=user=)\\w+");
        Tester.Report r = Tester.analyze(REQ, true, s, List.of("xxdebug", "X.DEB*"));

        List<String> removed = r.rows().stream().filter(Tester.Row::removed).map(x -> x.text().split(":")[0] + " <- " + x.reason()).toList();
        assertEquals(List.of("XxDebug <- shared headers file: xxdebug", "X.Debug <- shared headers file: X.DEB*",
                "Cookie <- profile list: Cookie", "Authorization <- profile list: Authorization"), removed);
        // removed rows keep their original position between the kept ones
        List<String> order = r.rows().stream().map(x -> (x.removed() ? "-" : "+") + x.text().split("[: ]")[0]).limit(8).toList();
        assertEquals(List.of("+POST", "+Host", "-XxDebug", "-X.Debug", "-Cookie", "-Authorization", "+Content-Type", "+"), order);

        Tester.Row host = r.rows().stream().filter(x -> x.text().startsWith("Host")).findFirst().orElseThrow();
        assertTrue(host.segs().stream().anyMatch(sg -> sg.rule() == 0 && sg.text().equals("shop.example.com")));
        assertEquals(1, r.counts()[0]);
        assertEquals(0, r.counts()[1], "invalid rule never matches");
        assertEquals(0, r.counts()[2], "disabled rule never matches");
        Tester.Row body = r.rows().get(r.rows().size() - 1);
        assertTrue(body.body());
        assertTrue(body.segs().stream().anyMatch(sg -> sg.masked()), "masked span is reported");
        assertEquals(1, r.counts()[3], "rules see the unmasked text, then the span is masked");
    }

    @Test
    void planAndFallback() {
        Settings s = new Settings(); // width 900, ratio 50, gap 1, max 2400
        Plan p = Plan.of(s, 2, Settings.Mode.SIDE);
        assertTrue(p.side());
        assertArrayEquals(new int[]{900, 900}, p.widths());
        assertEquals(1801, p.imageWidth());
        s.sideRatio = 30; s.sideGap = 20;
        p = Plan.of(s, 2, Settings.Mode.SIDE);
        assertArrayEquals(new int[]{540, 1260}, p.widths());
        assertEquals(1820, p.imageWidth());
        s.maxTotalWidth = 1500;
        p = Plan.of(s, 2, Settings.Mode.SIDE);
        assertFalse(p.side());
        assertTrue(p.fellBack());
        assertEquals(900, p.imageWidth());
        s.maxTotalWidth = 0;
        assertTrue(Plan.of(s, 2, Settings.Mode.SIDE).side(), "0 disables the fallback");
        assertFalse(Plan.of(s, 1, Settings.Mode.SIDE).side(), "a single pane is never side by side");
        assertFalse(Plan.of(s, 2, Settings.Mode.STACKED).fellBack());
        s.sideRatio = 99;
        assertEquals(80, Settings.fromJson(s.toJson()).sideRatio, "ratio is clamped to 20..80 on load");
    }

    @Test
    void sideBySideRenderAndSamples() throws Exception {
        Settings s = new Settings();
        s.scale = 1;
        s.width = 640; s.sideRatio = 40; s.sideGap = 24; s.showLabels = true; s.showStatus = true; s.prettyJson = true;
        s.rules.add(RulePresets.headerValue("Server"));
        s.rules.add(RulePresets.jsonField("role"));
        var ctx = Names.ctx(LocalDateTime.now(), "shop.example.com", "POST", "/api/v1/login");
        ctx.put("elapsed", "85 ms");
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.SIDE;
        BufferedImage img = ShotRenderer.render(REQ, RES, s, o, null, null, ctx);
        assertEquals(2 * 640 + 24, img.getWidth());
        s.sideStretch = false;
        BufferedImage cards = ShotRenderer.render(REQ, RES, s, o, null, null, ctx);
        assertEquals(img.getWidth(), cards.getWidth());
        s.maxTotalWidth = 1000;
        o.notes.clear();
        BufferedImage stacked = ShotRenderer.render(REQ, RES, s, o, null, null, ctx);
        assertEquals(640, stacked.getWidth(), "fell back to stacked");
        assertEquals(1, o.notes.size());

        String out = System.getProperty("shot.sample.out", "");
        if (out.isEmpty()) return;
        File dir = new File(out);
        dir.mkdirs();
        ImageIO.write(img, "png", new File(dir, "sample-side-ratio40-gap24-stretch.png"));
        ImageIO.write(cards, "png", new File(dir, "sample-side-cards.png"));
        ImageIO.write(stacked, "png", new File(dir, "sample-side-fallback-stacked.png"));
    }
}
