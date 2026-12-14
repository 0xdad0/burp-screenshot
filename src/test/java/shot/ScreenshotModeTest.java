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
}
