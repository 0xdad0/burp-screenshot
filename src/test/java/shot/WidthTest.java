package shot;

import org.junit.jupiter.api.Test;
import shot.core.*;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Per-capture width override, its interaction with the side-by-side fallback, quick widths and persistence. */
class WidthTest {
    private static byte[] b(String s) { return s.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8); }

    private static final byte[] REQ = b("GET /a HTTP/1.1\nHost: h.example\n\n");
    private static final byte[] RES = b("HTTP/1.1 200 OK\nServer: x\n\nok");
    private static final java.util.Map<String, String> CTX = Names.ctx(LocalDateTime.now(), "h.example", "GET", "/a");

    private static BufferedImage render(Settings s, Opts o) {
        return ShotRenderer.render(REQ, RES, s, o, null, null, CTX);
    }

    @Test
    void overrideIsAppliedWithoutTouchingTheProfile() {
        Settings s = new Settings();
        s.scale = 1;
        s.width = 600;
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.REQUEST;
        assertEquals(600, render(s, o).getWidth(), "no override: profile width");
        o.width = 800;
        assertEquals(800, render(s, o).getWidth());
        o.mode = Settings.Mode.STACKED;
        assertEquals(800, render(s, o).getWidth());
        assertEquals(600, s.width, "the profile is not modified");
        o.width = 99999;
        assertEquals(Settings.MAX_WIDTH, render(s, o).getWidth(), "clamped to the sane range");
        o.width = 5;
        assertEquals(Settings.MIN_WIDTH, render(s, o).getWidth());
    }

    @Test
    void sideBySideTotalAndFallbackBoundary() {
        Settings s = new Settings();
        s.scale = 1;
        s.sideGap = 1;
        s.maxTotalWidth = 2001;
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.SIDE;
        o.width = 500;
        assertEquals(2 * 500 + 1, render(s, o).getWidth(), "total = 2 x width + gap");
        o.width = 1000; // 2001 == max: still side by side
        assertEquals(2001, render(s, o).getWidth());
        assertTrue(o.notes.isEmpty());
        o.width = 1001; // 2003 > max: the check uses the RESULTING total width and falls back to stacked panes of 1001
        BufferedImage stacked = render(s, o);
        assertEquals(1001, stacked.getWidth());
        assertEquals(1, o.notes.size());
        assertTrue(o.notes.get(0).contains("2003"), o.notes.get(0));
        // the same through the plan
        assertTrue(Plan.of(s, 1000, 2, Settings.Mode.SIDE).side());
        assertTrue(Plan.of(s, 1001, 2, Settings.Mode.SIDE).fellBack());
        assertEquals(1001, Plan.of(s, 1001, 2, Settings.Mode.SIDE).imageWidth());
        // a profile width change alone behaves the same as the override
        s.width = 1001;
        Opts plain = Opts.from(s);
        plain.mode = Settings.Mode.SIDE;
        assertEquals(1001, render(s, plain).getWidth());
    }

    @Test
    void quickWidthsParsingAndValidation() {
        assertEquals(List.of(600, 900, 1200, 1600), Settings.parseWidths(Settings.DEFAULT_QUICK_WIDTHS));
        assertEquals(List.of(600, 900, 1600), Settings.parseWidths("600, 900 ,x, 100, 7000, 900, 1200.5, 1600"));
        assertEquals(List.of(200, 6000), Settings.parseWidths("200;6000 6001 199"), "range is inclusive, other separators work");
        for (String empty : new String[]{"", "   ", null, "abc, 10, 99999"})
            assertEquals(List.of(600, 900, 1200, 1600), Settings.parseWidths(empty), "defaults for: " + empty);
        assertEquals("600, 900, 1600", Settings.normalizeWidths("600,900,junk,1600,900"));
        assertEquals("600, 900, 1200, 1600", Settings.normalizeWidths(""));
    }

    @Test
    void settingsPersistence() {
        Settings s = new Settings();
        assertEquals(Settings.DEFAULT_QUICK_WIDTHS, s.quickWidths);
        s.quickWidths = "700, bad, 1100";
        s.width = 1234;
        String json = s.toJson();
        Settings back = Settings.fromJson(json);
        assertEquals("700, 1100", back.quickWidths, "stored normalized");
        assertEquals(1234, back.width);
        assertEquals(Settings.DEFAULT_QUICK_WIDTHS, Settings.fromJson("{\"width\": 800}").quickWidths, "profiles saved before this setting get the defaults");
        assertEquals(Settings.MAX_WIDTH, Settings.fromJson("{\"width\": 90000}").width);
        // "Save width in profile": the window sets the profile width and persists the profiles
        Profiles p = new Profiles();
        p.active().width = 1450;
        assertEquals(1450, Profiles.fromJson(p.toJson()).active().width);
        // the per-capture override itself is never serialized
        Opts o = Opts.from(p.active());
        o.width = 321;
        assertFalse(p.active().toJson().contains("321"));
    }
}
