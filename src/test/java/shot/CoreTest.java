package shot;

import org.junit.jupiter.api.Test;
import shot.core.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Self-check of the Burp-free core: filtering, rule spans, wrapping, names, JSON, headless rendering. */
class CoreTest {
    private static Settings withRules() {
        Settings s = new Settings();
        s.scale = 1;
        s.rules.add(new Rule(true, Rule.Target.RESPONSE, Rule.Scope.VALUE, "Apache/[\\d.]+", "", 0));
        s.rules.add(new Rule(true, Rule.Target.RESPONSE, Rule.Scope.BODY, "SQLSTATE\\[\\d+\\]", "#0066FF", 3));
        s.rules.add(new Rule(true, Rule.Target.REQUEST, Rule.Scope.LINE, "^POST ", "", 0));
        s.rules.add(new Rule(true, Rule.Target.REQUEST, Rule.Scope.BODY, "\"username\":\"admin\"", "", 0));
        s.rules.add(new Rule(true, Rule.Target.RESPONSE, Rule.Scope.NAME, "x-debug-token", "", 0));
        return s;
    }

    @Test
    void headerRemovalAndSpans() {
        Settings s = withRules();
        Doc req = Prep.prepare(Sample.request(), true, s, null);
        String all = String.join("\n", req.lines.stream().map(l -> l.text).toList());
        for (String gone : new String[]{"Cookie", "Authorization", "User-Agent", "Accept", "Sec-Fetch-Mode", "Sec-Ch-Ua-Mobile", "Connection"})
            assertFalse(all.contains(gone + ":"), gone + " should be removed");
        assertTrue(all.contains("Host: shop.example.com"));
        assertTrue(all.contains("Content-Type: application/json"));
        assertEquals(1, req.lines.get(0).spans.size(), "POST rule on start line");
        assertEquals(new Doc.Span(0, 5, -1, 0, 2), req.lines.get(0).spans.get(0), "span carries the index of its rule");

        Doc res = Prep.prepare(Sample.response(), false, s, null);
        Doc.Line server = res.lines.stream().filter(l -> l.text.startsWith("Server:")).findFirst().orElseThrow();
        Doc.Span sp = server.spans.get(0);
        assertEquals("Apache/2.4.49", server.text.substring(sp.start(), sp.end()));
        Doc.Line tok = res.lines.stream().filter(l -> l.text.startsWith("X-Debug-Token")).findFirst().orElseThrow();
        assertEquals("X-Debug-Token", tok.text.substring(tok.spans.get(0).start(), tok.spans.get(0).end()));
        assertEquals(0x0066FF, res.lines.stream().flatMap(l -> l.spans.stream()).filter(x -> x.width() == 3).findFirst().orElseThrow().rgb());
    }

    @Test
    void wrapAndTruncate() {
        Doc d = new Doc(true);
        Doc.Line l = new Doc.Line("abcdefghijklmnopqrstuvwxy", Doc.Kind.BODY, -1); // 25 chars
        l.spans.add(new Doc.Span(8, 14, -1, 0)); // crosses the break at 10
        d.lines.add(l);
        List<Layout.VLine> v = Layout.layout(d, c -> 8, 80, true, 0); // 10 chars per row
        assertEquals(3, v.size());
        assertEquals(new Doc.Span(8, 10, -1, 0, -1, Layout.FIRST_AUTO_GID), v.get(0).spans().get(0));
        assertEquals(new Doc.Span(0, 4, -1, 0, -1, Layout.FIRST_AUTO_GID), v.get(1).spans().get(0), "wrapped pieces of one match share a group id");
        assertTrue(v.get(2).spans().isEmpty());
        List<Layout.VLine> t = Layout.layout(d, c -> 8, 80, false, 0);
        assertEquals(1, t.size());
        assertTrue(t.get(0).text().endsWith("..."));
        assertTrue(t.get(0).text().length() * 8 <= 80);

        Doc big = new Doc(false);
        for (int i = 0; i < 10; i++) big.lines.add(new Doc.Line("l" + i, Doc.Kind.BODY, -1));
        List<Layout.VLine> m = Layout.layout(big, c -> 8, 80, true, 3);
        assertEquals(4, m.size());
        assertEquals("[... truncated ...]", m.get(3).text());
    }

    @Test
    void binaryNamesJson() {
        byte[] raw = new byte[200];
        raw[10] = 0; raw[11] = 1;
        byte[] msg = concat("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\n\r\n".getBytes(StandardCharsets.UTF_8), raw);
        Doc d = Prep.prepare(msg, false, new Settings(), null);
        assertEquals("[binary 200 bytes]", d.lines.get(d.lines.size() - 1).text);

        var ctx = Names.ctx(LocalDateTime.of(2026, 10, 30, 14, 5, 9), "a.example.com:8443", "GET", "/api/v1/user?id=1");
        assertEquals("2026-10-30_140509_a.example.com_8443_GET_api_v1_user", Names.fileStem("{date}_{time}_{host}_{method}_{path}", ctx));

        Settings s = withRules();
        s.watermark = "x \"q\" \\ {host}";
        s.format = Settings.Format.JPG;
        Settings r = Settings.fromJson(s.toJson());
        assertEquals(s.toJson(), r.toJson());
        assertEquals(5, r.rules.size());
        assertEquals(Settings.Format.JPG, r.format);
    }

    @Test
    void headlessRender() throws Exception {
        Settings s = withRules();
        s.watermark = "Burp Screenshot - {host}";
        var ctx = Names.ctx(LocalDateTime.now(), "shop.example.com", "POST", "/api/v1/login");
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.REQUEST;
        BufferedImage reqOnly = ShotRenderer.render(Sample.request(), Sample.response(), s, o, null, null, ctx);
        o.mode = Settings.Mode.RESPONSE;
        BufferedImage resOnly = ShotRenderer.render(Sample.request(), Sample.response(), s, o, null, null, ctx);
        o.mode = Settings.Mode.STACKED;
        BufferedImage stacked = ShotRenderer.render(Sample.request(), Sample.response(), s, o, null, null, ctx);
        o.mode = Settings.Mode.SIDE;
        o.theme = Settings.Theme.DARK;
        BufferedImage side = ShotRenderer.render(Sample.request(), Sample.response(), s, o, null, null, ctx);

        assertEquals(s.width, reqOnly.getWidth());
        assertEquals(s.width, stacked.getWidth());
        assertEquals(2 * s.width + 1, side.getWidth());
        assertTrue(stacked.getHeight() > reqOnly.getHeight() && stacked.getHeight() > resOnly.getHeight());
        assertTrue(side.getHeight() < stacked.getHeight());
        assertTrue(countColor(stacked, 0xE02020) > 100, "default red border pixels present");
        assertTrue(countColor(stacked, 0x0066FF) > 50, "per-rule colour border present");
        assertTrue(ShotRenderer.encode(stacked, Settings.Format.PNG, 1f).length > 1000);
        assertTrue(ShotRenderer.encode(stacked, Settings.Format.JPG, 0.9f).length > 1000);

        String out = System.getProperty("shot.sample.out", "");
        if (!out.isEmpty()) {
            File dir = new File(out);
            dir.mkdirs();
            ImageIO.write(stacked, "png", new File(dir, "sample-stacked-light.png"));
            ImageIO.write(side, "png", new File(dir, "sample-side-dark.png"));
            Settings m = withRules();
            m.maskEnabled = true;
            m.width = 520; // narrow: forces wrapping of the long header and of the matches
            Opts mo = Opts.from(m);
            mo.mode = Settings.Mode.RESPONSE;
            List<Rule> extra = new ArrayList<>();
            extra.add(new Rule(true, Rule.Target.BOTH, Rule.Scope.ANY, "very-long-unbroken", "", 0));
            ImageIO.write(ShotRenderer.render(Sample.request(), Sample.response(), m, mo, extra, null, ctx), "png", new File(dir, "sample-narrow-wrapped.png"));
            mo.mode = Settings.Mode.REQUEST;
            ImageIO.write(ShotRenderer.render(Sample.request(), Sample.response(), m, mo, extra, null, ctx), "png", new File(dir, "sample-masked.png"));
        }
    }

    private static int countColor(BufferedImage img, int rgb) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++)
            for (int x = 0; x < img.getWidth(); x++) {
                int p = img.getRGB(x, y) & 0xFFFFFF;
                if (Math.abs(((p >> 16) & 255) - ((rgb >> 16) & 255)) < 12 && Math.abs(((p >> 8) & 255) - ((rgb >> 8) & 255)) < 12
                        && Math.abs((p & 255) - (rgb & 255)) < 12) n++;
            }
        return n;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }
}
