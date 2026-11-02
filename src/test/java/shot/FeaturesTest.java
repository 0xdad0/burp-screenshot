package shot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import shot.core.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Self-checks for profiles, JSON, exact selection mapping, labels/status, brotli, shared headers and Obsidian embed. */
class FeaturesTest {
    private static final String JSON_BODY = "{\"n\":\"été\",\"user\":\"alice\",\"other\":\"alice\",\"list\":[1,2.5,true,null]}";

    private static byte[] jsonRequest(String body) {
        return ("POST /api/login HTTP/1.1\r\nHost: shop.example.com\r\nCookie: secret=1\r\nContent-Type: application/json\r\n\r\n" + body)
                .getBytes(StandardCharsets.UTF_8);
    }

    /** Byte offset of needle (ASCII) in raw. */
    private static int at(byte[] raw, String needle, int from) {
        return new String(raw, StandardCharsets.ISO_8859_1).indexOf(needle, from);
    }

    private static String spanText(Doc d) {
        StringBuilder sb = new StringBuilder();
        for (Doc.Line l : d.lines) for (Doc.Span sp : l.spans) sb.append(l.text, sp.start(), sp.end()).append('|');
        return sb.toString();
    }

    @Test
    void exactSelectionMapping() {
        byte[] raw = jsonRequest(JSON_BODY);
        Settings s = new Settings();
        s.prettyJson = true;
        int bodyAlice = at(raw, "alice", at(raw, "\r\n\r\n", 0)); // first occurrence only (after the multibyte chars)
        Sel sel = new Sel(true, bodyAlice, bodyAlice + 5, List.of(new Rule(true, Rule.Target.REQUEST, Rule.Scope.ANY, "alice", "", 0)));
        Doc d = Prep.prepare(raw, true, s, new Prep.Ctx(null, null, sel));
        assertNull(d.selectionNote);
        assertEquals("alice|", spanText(d), "only the selected occurrence, not the one in 'other'");
        Doc.Line l = d.lines.stream().filter(x -> !x.spans.isEmpty()).findFirst().orElseThrow();
        assertTrue(l.text.contains("\"user\": \"alice\""), "mapped onto the pretty-printed line: " + l.text);

        // header value selection after a removed header (Cookie) shifts the raw offsets
        int ct = at(raw, "application/json", 0);
        d = Prep.prepare(raw, true, s, new Prep.Ctx(null, null, new Sel(true, ct, ct + 16, List.of())));
        assertEquals("application/json|", spanText(d));

        // selection inside a removed header, and inside a gunzipped body: unmappable, falls back and says so
        int ck = at(raw, "secret=1", 0);
        d = Prep.prepare(raw, true, s, new Prep.Ctx(null, null, new Sel(true, ck, ck + 6, List.of())));
        assertNotNull(d.selectionNote);
        byte[] gz = gzip("{\"a\":\"alice\"}".getBytes(StandardCharsets.UTF_8));
        byte[] head = "HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\n\r\n".getBytes(StandardCharsets.UTF_8);
        byte[] res = new byte[head.length + gz.length];
        System.arraycopy(head, 0, res, 0, head.length);
        System.arraycopy(gz, 0, res, head.length, gz.length);
        d = Prep.prepare(res, false, s, new Prep.Ctx(null, null, new Sel(false, head.length + 2, head.length + 6,
                List.of(new Rule(true, Rule.Target.RESPONSE, Rule.Scope.ANY, "alice", "", 0)))));
        assertNotNull(d.selectionNote);
        assertEquals("alice|", spanText(d), "literal fallback still highlights the text");
    }

    @Test
    void jsonPrettyAndSpans() {
        String in = "{\"a\":[1,2,{\"b\":null}],\"c\":\"x\\\"y\",\"e\":{},\"f\":[]}";
        JsonFmt.Pretty p = JsonFmt.pretty(in);
        assertNotNull(p);
        assertEquals("{\n  \"a\": [\n    1,\n    2,\n    {\n      \"b\": null\n    }\n  ],\n  \"c\": \"x\\\"y\",\n  \"e\": {},\n  \"f\": []\n}", p.text());
        for (int i = 0; i < p.text().length(); i++)
            if (p.src()[i] >= 0) assertEquals(in.charAt(p.src()[i]), p.text().charAt(i), "src map at " + i);
        assertNull(JsonFmt.pretty("{\"a\":}"));
        assertNull(JsonFmt.pretty("{\"a\":1} x"));
        assertNull(JsonFmt.pretty("{\"a\":\"unterminated}"));

        Settings s = new Settings();
        s.prettyJson = true;
        s.rules.add(new Rule(true, Rule.Target.BOTH, Rule.Scope.BODY, "\"b\": null", "", 0));
        Doc d = Prep.prepare(jsonRequest(in), true, s, null);
        assertEquals("\"b\": null|", spanText(d), "rules match the displayed text");
        Doc.Line key = d.lines.stream().filter(x -> x.text.equals("  \"a\": [")).findFirst().orElseThrow();
        assertEquals(JsonFmt.KEY, key.styles[3]);
        assertEquals(JsonFmt.PLAIN, key.styles[0]);
        Doc.Line num = d.lines.stream().filter(x -> x.text.equals("    1,")).findFirst().orElseThrow();
        assertEquals(JsonFmt.NUM, num.styles[4]);
        // invalid JSON stays raw, no styles
        Doc raw = Prep.prepare(jsonRequest("{\"a\":}"), true, s, null);
        assertEquals("{\"a\":}", raw.lines.get(raw.lines.size() - 1).text);
        assertNull(raw.lines.get(raw.lines.size() - 1).styles);
    }

    @Test
    void brotliBody() {
        byte[] br = Base64.getDecoder().decode("G2gA+I3DdKM9f4RybDYZQTunVTds2EabRaK+ZJNk0ekCh5zqmeKAW2AJ1g1UoEg5+ngSCzFsWVFnQ57U+4m7Z4oP");
        String expect = "{\"status\":\"ok\",\"items\":[1,2,3],\"msg\":\"hello brotli hello brotli hello brotli hello brotli hello brotli \"}";
        assertEquals(expect, new String(Prep.decode(br, "br"), StandardCharsets.UTF_8));
        byte[] head = "HTTP/1.1 200 OK\r\nContent-Encoding: br\r\n\r\n".getBytes(StandardCharsets.UTF_8);
        byte[] res = new byte[head.length + br.length];
        System.arraycopy(head, 0, res, 0, head.length);
        System.arraycopy(br, 0, res, head.length, br.length);
        Doc d = Prep.prepare(res, false, new Settings(), null);
        assertEquals(expect, d.lines.get(d.lines.size() - 1).text);
    }

    @Test
    void sharedHeadersFile(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("sub").resolve("headers.json");
        List<String> warn = new java.util.ArrayList<>();
        assertTrue(HeaderFilter.readShared(f.toString(), warn).isEmpty());
        assertEquals(1, warn.size(), "missing file warns, does not throw");
        assertTrue(HeaderFilter.createSample(f.toString()));
        assertFalse(HeaderFilter.createSample(f.toString()), "existing file is left alone");
        assertEquals(List.of("Cookie", "Authorization", "Sec-Fetch-*"), HeaderFilter.readShared(f.toString(), warn));
        assertEquals(1, warn.size());

        Files.writeString(f, "{\"headers\": [\"cookie\", \"X-CUSTOM-*\"]}");
        Settings s = new Settings();
        s.removeHeaders = List.of(); // only the shared file removes anything
        byte[] raw = ("GET / HTTP/1.1\r\nHost: h\r\nCOOKIE: a=b\r\nX-Custom-Foo: 1\r\nX-Keep: 2\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        Doc d = Prep.prepare(raw, true, s, new Prep.Ctx(HeaderFilter.readShared(f.toString(), warn), null, null));
        List<String> texts = d.lines.stream().map(l -> l.text).toList();
        assertEquals(List.of("GET / HTTP/1.1", "Host: h", "X-Keep: 2"), texts.subList(0, 3));
        // no caching: editing the file changes the next result
        Files.writeString(f, "{\"headers\": [\"host\"]}");
        assertEquals(List.of("host"), HeaderFilter.readShared(f.toString(), warn));
        Files.writeString(f, "not json");
        int before = warn.size();
        assertTrue(HeaderFilter.readShared(f.toString(), warn).isEmpty());
        assertEquals(before + 1, warn.size());
        Files.writeString(f, "{\"nope\": []}");
        assertTrue(HeaderFilter.readShared(f.toString(), warn).isEmpty());
        // the renderer logs the warning into Opts.notes and still renders
        s.sharedHeadersFile = f.toString();
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.REQUEST;
        ShotRenderer.render(raw, null, s, o, null, null, Names.ctx(LocalDateTime.now(), "h", "GET", "/"));
        assertEquals(1, o.notes.size());
    }

    @Test
    void obsidianEmbedAndCaption(@TempDir Path tmp) throws Exception {
        assertEquals("![[a.png]]\n*Figure 3 – x*\n", Obsidian.embed("a.png", "*Figure 3 – x*"));
        assertEquals("![[a.png]]\n", Obsidian.embed("a.png", ""));
        Settings s = new Settings();
        var ctx = Names.ctx(LocalDateTime.of(2026, 1, 2, 3, 4, 5), "h.example", "GET", "/api/v1/login?x=1");
        assertEquals("*Figure 4 – GET /api/v1/login*", Obsidian.caption(s.captionTemplate, ctx, 4));
        assertEquals("", Obsidian.caption("  ", ctx, 4));

        Path note = tmp.resolve("vault").resolve("n.md");
        Obsidian.appendToNote(note, "![[a.png]]\ncap1\n");
        Obsidian.appendToNote(note, "![[b.png]]\ncap2\n");
        assertEquals("![[a.png]]\ncap1\n\n![[b.png]]\ncap2\n", Files.readString(note));
        Files.writeString(note, "# Title"); // no trailing newline
        Obsidian.appendToNote(note, "![[c.png]]\n");
        assertEquals("# Title\n\n![[c.png]]\n", Files.readString(note));

        // end to end through Output: attachments folder, collision-safe name, note, counter
        s.obsidianAttachmentsFolder = tmp.resolve("vault/attachments").toString();
        s.obsidianNote = tmp.resolve("vault/report.md").toString();
        s.save = false; s.clipboard = false; s.saveToObsidian = true; s.figNext = 7;
        s.filenameTemplate = "{host}_{method}";
        Opts o = Opts.from(s);
        BufferedImage img = new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB);
        Output.deliver(img, s, o, ctx);
        Output.deliver(img, s, o, ctx);
        assertTrue(Files.exists(tmp.resolve("vault/attachments/h.example_GET.png")));
        assertTrue(Files.exists(tmp.resolve("vault/attachments/h.example_GET-1.png")));
        assertEquals("![[h.example_GET.png]]\n*Figure 7 – GET /api/v1/login*\n\n![[h.example_GET-1.png]]\n*Figure 8 – GET /api/v1/login*\n",
                Files.readString(tmp.resolve("vault/report.md")));
        assertEquals(9, s.figNext);
        // note empty: image only, counter untouched
        s.obsidianNote = "";
        Output.deliver(img, s, o, ctx);
        assertEquals(9, s.figNext);
        assertTrue(Files.exists(tmp.resolve("vault/attachments/h.example_GET-2.png")));
    }

    @Test
    void profilesMigrationAndOps() {
        Settings legacy = new Settings();
        legacy.width = 777;
        legacy.watermark = "legacy";
        Profiles p = Profiles.load(null, legacy.toJson());
        assertEquals(List.of("Default"), p.names());
        assertEquals(777, p.active().width);
        assertEquals("legacy", p.active().watermark);
        assertEquals(900, Profiles.load(null, null).active().width);
        assertEquals(777, Profiles.load("garbage{", legacy.toJson()).active().width, "unreadable profiles json falls back to legacy");

        String dup = p.duplicate("Default");
        assertEquals("Default copy", dup);
        p.get(dup).width = 555;
        p.add("client report", new Settings());
        p.setActive("client report");
        Profiles back = Profiles.fromJson(p.toJson());
        assertEquals(List.of("Default", "Default copy", "client report"), back.names());
        assertEquals("client report", back.activeName());
        assertEquals(555, back.get("Default copy").width);
        assertEquals(777, back.get("Default").width);

        assertTrue(back.rename("client report", "internal"));
        assertEquals("internal", back.activeName());
        assertFalse(back.rename("internal", "Default"));
        assertTrue(back.delete("internal"));
        assertEquals("Default", back.activeName());
        assertTrue(back.delete("Default copy"));
        assertFalse(back.delete("Default"), "last profile stays");
    }

    @Test
    void statusLabelsAndSamples() throws Exception {
        byte[] res = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n\r\nhello".getBytes(StandardCharsets.UTF_8);
        assertEquals("HTTP 200 OK, 5 B, 85 ms", ShotRenderer.status(res, "{status}, {size}, {elapsed}", Map.of("elapsed", "85 ms")));
        assertEquals("HTTP 200 OK, 5 B", ShotRenderer.status(res, "{status}, {size}, {elapsed}", Map.of()));

        Settings s = new Settings();
        var ctx = Names.ctx(LocalDateTime.now(), "shop.example.com", "POST", "/api/login");
        ctx.put("elapsed", "85 ms");
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.STACKED;
        BufferedImage plain = ShotRenderer.render(jsonRequest("{}"), res, s, o, null, null, ctx);
        s.showLabels = true; s.showStatus = true;
        BufferedImage bars = ShotRenderer.render(jsonRequest("{}"), res, s, o, null, null, ctx);
        assertTrue(bars.getHeight() > plain.getHeight(), "title bars add height");

        String out = System.getProperty("shot.sample.out", "");
        if (out.isEmpty()) return;
        File dir = new File(out);
        dir.mkdirs();
        Settings j = new Settings();
        j.prettyJson = true; j.showLabels = true; j.showStatus = true; j.width = 700;
        j.rules.add(new Rule(true, Rule.Target.RESPONSE, Rule.Scope.BODY, "\"role\": \"administrator\"", "#0066FF", 3));
        byte[] req = jsonRequest(JSON_BODY);
        int a = at(req, "alice", at(req, "\r\n\r\n", 0));
        Sel sel = new Sel(true, a, a + 5, List.of());
        byte[] resp = ("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nServer: nginx\r\n\r\n"
                + "{\"status\":\"ok\",\"role\":\"administrator\",\"token\":null,\"quota\":{\"used\":12,\"max\":100.5,\"ok\":true},\"tags\":[\"a\",\"b\"]}")
                .getBytes(StandardCharsets.UTF_8);
        Opts jo = Opts.from(j);
        ImageIO.write(ShotRenderer.render(req, resp, j, jo, null, sel, ctx), "png", new File(dir, "sample-json-labels.png"));
        jo.theme = Settings.Theme.DARK;
        jo.mode = Settings.Mode.SIDE;
        j.width = 560;
        ImageIO.write(ShotRenderer.render(req, resp, j, jo, null, sel, ctx), "png", new File(dir, "sample-json-dark-side.png"));
    }

    private static byte[] gzip(byte[] in) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (GZIPOutputStream g = new GZIPOutputStream(bos)) { g.write(in); }
            return bos.toByteArray();
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
