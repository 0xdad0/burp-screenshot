package shot;

import org.junit.jupiter.api.Test;
import shot.core.*;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Per-capture header lists ("!" always shows), response info and timestamp switches of the screenshot mode window. */
class ScreenshotModeTest {
    private static final byte[] REQ = "GET / HTTP/1.1\r\nHost: a.example\r\nCookie: s=1\r\nAccept: */*\r\nX-Trace: 9\r\n\r\n".getBytes(StandardCharsets.UTF_8);
    private static final byte[] RES = "HTTP/1.1 200 OK\r\nServer: x\r\nCookie: r=1\r\nContent-Length: 2\r\n\r\nok".getBytes(StandardCharsets.UTF_8);

    private static String text(byte[] raw, boolean request, Settings s, Overrides ov) {
        StringBuilder sb = new StringBuilder();
        for (Doc.Line l : Prep.prepare(raw, request, s, new Prep.Ctx(null, null, null, ov)).lines) sb.append(l.text).append('\n');
        return sb.toString();
    }

    @Test
    void bangAlwaysShowsAndPerSideListsApply() {
        Settings s = new Settings(); // profile list removes Cookie and Accept
        s.maskEnabled = false;
        assertFalse(text(REQ, true, s, null).contains("Cookie"));
        Overrides ov = new Overrides();
        ov.hideReq = List.of("X-Trace", "Cookie", "!Cookie"); // the "!" entry wins
        String req = text(REQ, true, s, ov);
        assertTrue(req.contains("Cookie: s=1") && req.contains("Accept") && !req.contains("X-Trace"), req);
        assertFalse(text(RES, false, s, ov).contains("Cookie"), "the request list does not touch the response");
        s.removeHeaders = List.of("Cookie", "!cookie");
        assertTrue(text(REQ, true, s, null).contains("Cookie"), "\"!\" also works in the profile list");
    }

    @Test
    void responseInfoAndTimestampOverrides() {
        Settings s = new Settings();
        s.width = 600;
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.RESPONSE;
        var ctx = Names.ctx(LocalDateTime.of(2026, 12, 14, 18, 11, 35), "a.example", "GET", "/");
        assertEquals("2026-12-14 18:11:35", ctx.get("timestamp"));
        BufferedImage plain = ShotRenderer.render(REQ, RES, s, o, null, null, ctx);
        o.overrides = new Overrides();
        o.overrides.timestamp = true;
        BufferedImage ts = ShotRenderer.render(REQ, RES, s, o, null, null, ctx);
        assertTrue(ts.getHeight() > plain.getHeight(), "the caption strip is added");
        o.overrides.timestamp = false;
        o.overrides.status = true; // profile has showStatus off
        assertEquals(plain.getHeight(), ShotRenderer.render(REQ, RES, s, o, null, null, ctx).getHeight());
        o.overrides.status = null;
        assertEquals(plain.getHeight(), ShotRenderer.render(REQ, RES, s, o, null, null, ctx).getHeight());
    }

    @Test
    void dpiIsWrittenAndOldProfilesAreRaisedOnce() throws Exception {
        BufferedImage img = new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
        byte[] png = ShotRenderer.encode(img, Settings.Format.PNG, 1f, 192);
        String head = new String(png, 0, Math.min(png.length, 200), java.nio.charset.StandardCharsets.ISO_8859_1);
        int at = head.indexOf("pHYs");
        assertTrue(at > 0, "PNG carries a pHYs chunk");
        int ppm = ((png[at + 4] & 255) << 24) | ((png[at + 5] & 255) << 16) | ((png[at + 6] & 255) << 8) | (png[at + 7] & 255);
        assertEquals(7559, ppm, "192 dpi in pixels per metre");
        assertNotNull(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png)));
        byte[] jpg = ShotRenderer.encode(img, Settings.Format.JPG, 0.9f, 192);
        assertNotNull(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(jpg)));

        assertEquals(2, new Settings().scale, "new profiles render at 2x");
        assertEquals(2, Settings.fromMap(java.util.Map.of("scale", 1)).scale, "profile saved before the marker: raised once");
        Settings one = new Settings();
        one.scale = 1;
        assertEquals(1, Settings.fromJson(one.toJson()).scale, "a deliberate 1x survives a save/load");
        assertEquals(Settings.MAX_SCALE, Settings.fromMap(java.util.Map.of("scale", 9, "hiDpi", true)).scale);
    }

    @Test
    void overrideScaleAndPixelCap() {
        Settings s = new Settings();
        s.width = 400;
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.REQUEST;
        var ctx = Names.ctx(LocalDateTime.now(), "a.example", "GET", "/");
        o.scale = 3;
        BufferedImage x3 = ShotRenderer.render(REQ, null, s, o, null, null, ctx);
        assertEquals(1200, x3.getWidth());
        assertEquals(3, o.appliedScale);
        o.scale = 1;
        assertEquals(400, ShotRenderer.render(REQ, null, s, o, null, null, ctx).getWidth());
        assertEquals(1, o.appliedScale);
        s.width = Settings.MAX_WIDTH; // 6000 px wide and tall: 4x would be far over the pixel cap, so it is lowered
        s.maxBodyLines = 0;
        o.scale = 4;
        byte[] tall = ("POST / HTTP/1.1\r\nHost: a.example\r\n\r\n" + "line of body text\n".repeat(900)).getBytes(StandardCharsets.UTF_8);
        BufferedImage big = ShotRenderer.render(tall, null, s, o, null, null, ctx);
        assertTrue(o.appliedScale < 4 && big.getWidth() == 6000 * o.appliedScale);
        assertFalse(o.notes.isEmpty());
    }

    @Test
    void completeUrlBarAboveThePanes() throws Exception {
        Settings s = new Settings();
        s.width = 500;
        s.scale = 1;
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.REQUEST;
        var ctx = Names.ctx(LocalDateTime.now(), "a.example", "GET", "/");
        ctx.put("url", "https://a.example:443/");
        BufferedImage off = ShotRenderer.render(REQ, null, s, o, null, null, ctx);
        o.showUrl = true;
        BufferedImage on = ShotRenderer.render(REQ, null, s, o, null, null, ctx);
        assertEquals(off.getWidth(), on.getWidth());
        assertTrue(on.getHeight() > off.getHeight(), "the URL bar adds a strip");
        ctx.put("url", "https://a.example:443/" + "long/segment/".repeat(40) + "?q=" + "x".repeat(200));
        BufferedImage wrapped = ShotRenderer.render(REQ, null, s, o, null, null, ctx);
        assertTrue(wrapped.getHeight() > on.getHeight(), "a long URL wraps onto more rows");
        assertEquals(off.getHeight(), ShotRenderer.render(REQ, null, s, withUrl(o, null), null, null, ctx).getHeight(), "null follows the profile (off)");
        s.showUrl = true;
        assertTrue(ShotRenderer.render(REQ, null, s, withUrl(o, null), null, null, ctx).getHeight() > off.getHeight(), "profile on");
        ctx.remove("url");
        assertEquals(off.getHeight(), ShotRenderer.render(REQ, null, s, withUrl(o, true), null, null, ctx).getHeight(), "no URL known: no bar");
        assertTrue(Settings.fromJson(s.toJson()).showUrl);
    }

    private static Opts withUrl(Opts o, Boolean v) {
        o.showUrl = v;
        return o;
    }

    private static Doc body(int n, int... highlighted) {
        Doc d = new Doc(false);
        d.lines.add(new Doc.Line("HTTP/1.1 200 OK", Doc.Kind.START, -1));
        d.lines.add(new Doc.Line("", Doc.Kind.HEADER, -1));
        for (int i = 0; i < n; i++) d.lines.add(new Doc.Line("row" + i, Doc.Kind.BODY, -1));
        for (int h : highlighted) d.lines.get(2 + h).spans.add(new Doc.Span(0, 3, -1, 0, -2)); // manual highlight
        return d;
    }

    private static List<String> texts(Doc d, int max) {
        return Layout.layout(d, c -> 8, 1000, true, max).stream().map(Layout.VLine::text).toList();
    }

    @Test
    void longBodyIsWindowedAroundTheHighlight() {
        String cut = Prep.TRUNC_MARKER;
        // no highlight, or one inside the first rows: unchanged (head + marker at the end)
        assertEquals(List.of("HTTP/1.1 200 OK", "", "row0", "row1", "row2", cut), texts(body(50), 3));
        assertEquals(List.of("HTTP/1.1 200 OK", "", "row0", "row1", "row2", cut), texts(body(50, 1), 3));
        // highlight at row 30: headers, marker, context around it, marker
        List<String> w = texts(body(100, 30), 9);
        assertEquals(List.of("HTTP/1.1 200 OK", "", cut, "row27", "row28", "row29", "row30", "row31", "row32", "row33", cut), w);
        // highlight at the very end: only a marker before
        assertEquals(cut, texts(body(100, 99), 9).get(2));
        assertEquals("row99", texts(body(100, 99), 9).get(texts(body(100, 99), 9).size() - 1));
        // two distant highlights share the budget: a marker in between as well
        // (context shrinks from 3 to 1 row so both fit in 9 rows)
        assertEquals(List.of("HTTP/1.1 200 OK", "", cut, "row9", "row10", "row11", cut, "row79", "row80", "row81", cut), texts(body(100, 10, 80), 9));
        // too many highlighted rows for the budget: window starts at the first one, never exceeds max body rows
        List<String> many = texts(body(100, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30, 31), 5);
        assertEquals(2 + 1 + 5 + 1, many.size());
        assertTrue(many.contains("row20"));
    }

    @Test
    void bodyRowsOverrideBeatsTheProfile() {
        Settings s = new Settings();
        s.scale = 1;
        s.maxBodyLines = 40;
        byte[] raw = ("HTTP/1.1 200 OK\r\n\r\n" + "row\n".repeat(100)).getBytes(StandardCharsets.UTF_8);
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.RESPONSE;
        var ctx = Names.ctx(LocalDateTime.now(), "a.example", "GET", "/");
        int profile = ShotRenderer.render(null, raw, s, o, null, null, ctx).getHeight();
        o.maxBodyLines = 10;
        int ten = ShotRenderer.render(null, raw, s, o, null, null, ctx).getHeight();
        o.maxBodyLines = 0;
        int all = ShotRenderer.render(null, raw, s, o, null, null, ctx).getHeight();
        assertTrue(ten < profile && profile < all, ten + " < " + profile + " < " + all);
        o.maxBodyLines = null;
        assertEquals(profile, ShotRenderer.render(null, raw, s, o, null, null, ctx).getHeight(), "null follows the profile");
    }
}
