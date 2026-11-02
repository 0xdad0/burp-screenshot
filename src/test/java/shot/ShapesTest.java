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

/** One continuous shape per logical highlight: geometry, contour vertices, styles, manual model unit semantics. */
class ShapesTest {
    private static final Layout.Measure M8 = c -> 8;

    private static Doc two(String a, String b) {
        Doc d = new Doc(true);
        d.lines.add(new Doc.Line(a, Doc.Kind.BODY, -1));
        d.lines.add(new Doc.Line(b, Doc.Kind.BODY, -1));
        return d;
    }

    private static Doc withManual(Doc d, Manual m) {
        d.manual = Manual.resolve(d, List.of(m));
        Manual.apply(d, d.manual);
        return d;
    }

    @Test
    void multiLineSpanIsOneRectangle() {
        Doc d = withManual(two("alpha beta", "gamma delta epsilon"), new Manual(1, true, 0, 6, 1, 5, -1, -1, -1, 0, "beta\ngamma"));
        var vl = Layout.layout(d, M8, 1000, true, 0);
        var placed = Shapes.place(vl, M8, Shapes.Style.RECT, 10, 20, 20, 1, 16, 3);
        assertEquals(1, placed.size(), "one shape for the whole two-line selection");
        var rects = placed.get(0).geo().rects();
        assertEquals(1, rects.size());
        Shapes.Rect r = rects.get(0);
        // left = min x (the second line starts at col 0: 10 - 3), right = max right edge (line 1 ends at col 10: 10+80+3)
        assertEquals(7, r.x(), 1e-9);
        assertEquals(93 - 7, r.w(), 1e-9);
        assertEquals(21, r.y(), 1e-9);               // top of the first row box
        assertEquals(20 + 20 + 1 + 16 - 21, r.h(), 1e-9); // bottom of the last row box
        assertNull(placed.get(0).geo().polygon());
    }

    @Test
    void wrappedMatchIsOneShapeAndStylesDiffer() {
        Doc d = new Doc(true);
        Doc.Line l = new Doc.Line("abcdefghijklmnopqrstuvwxy", Doc.Kind.BODY, -1); // 25 chars, 10 per row at width 80
        l.spans.add(new Doc.Span(3, 23, -1, 0, 0)); // a rule match (no explicit group)
        d.lines.add(l);
        var vl = Layout.layout(d, M8, 80, true, 0);
        assertEquals(3, vl.size());
        for (Shapes.Style st : Shapes.Style.values()) {
            var placed = Shapes.place(vl, M8, st, 0, 0, 20, 1, 16, 3);
            assertEquals(1, placed.size(), st + ": still one logical highlight");
        }
        // continuous rectangle: x from min left (row 1 starts at 0) to max right (80), y from row 0 top to row 2 bottom
        Shapes.Rect r = Shapes.place(vl, M8, Shapes.Style.RECT, 0, 0, 20, 1, 16, 3).get(0).geo().rects().get(0);
        assertEquals(-3, r.x(), 1e-9);
        assertEquals(86, r.w(), 1e-9);
        assertEquals(1, r.y(), 1e-9);
        assertEquals(2 * 20 + 1 + 16 - 1, r.h(), 1e-9);
        // old behaviour: one box per row, in the row geometry
        var per = Shapes.place(vl, M8, Shapes.Style.PER_LINE, 0, 0, 20, 1, 16, 3).get(0).geo().rects();
        assertEquals(3, per.size());
        assertEquals(3 * 8 - 3, per.get(0).x(), 1e-9);
        assertEquals(10 * 8 - 3 * 8 + 6, per.get(0).w(), 1e-9);
        assertEquals(0 - 3, per.get(1).x(), 1e-9);
        assertEquals(3 * 8 + 6, per.get(2).w(), 1e-9);
        // contour: a polygon, no rectangles
        var cont = Shapes.place(vl, M8, Shapes.Style.CONTOUR, 0, 0, 20, 1, 16, 3).get(0).geo();
        assertTrue(cont.rects().isEmpty());
        assertNotNull(cont.polygon());
        // two adjacent, non-overlapping highlights stay two shapes
        Doc.Line l2 = new Doc.Line("abcdefghijkl", Doc.Kind.BODY, -1);
        l2.spans.add(new Doc.Span(0, 4, -1, 0, 0));
        l2.spans.add(new Doc.Span(4, 8, -1, 0, 1));
        Doc d2 = new Doc(true);
        d2.lines.add(l2);
        assertEquals(2, Shapes.place(Layout.layout(d2, M8, 800, true, 0), M8, Shapes.Style.RECT, 0, 0, 20, 1, 16, 3).size());
    }

    @Test
    void nonAsciiWidths() {
        Layout.Measure wide = c -> c == 'é' ? 10 : c == '日' ? 16 : 8;
        Doc d = new Doc(true);
        Doc.Line l = new Doc.Line("aé日b", Doc.Kind.BODY, -1);
        l.spans.add(new Doc.Span(1, 3, -1, 0, 0)); // e-acute and the CJK character
        d.lines.add(l);
        var placed = Shapes.place(Layout.layout(d, wide, 1000, true, 0), wide, Shapes.Style.RECT, 5, 0, 20, 1, 16, 3);
        Shapes.Rect r = placed.get(0).geo().rects().get(0);
        assertEquals(5 + 8 - 3, r.x(), 1e-9);
        assertEquals(10 + 16 + 6, r.w(), 1e-9);
    }

    @Test
    void contourVertices() {
        List<Shapes.Row> rows = List.of(new Shapes.Row(10, 50, 0, 10), new Shapes.Row(10, 80, 12, 22), new Shapes.Row(30, 60, 24, 34));
        List<Shapes.Pt> p = Shapes.contour(rows, 0);
        assertEquals(List.of(pt(10, 0), pt(50, 0), pt(50, 11), pt(80, 11), pt(80, 23), pt(60, 23), pt(60, 34), pt(30, 34), pt(30, 23), pt(10, 23)), p,
                "stepped outline: down the right edges, back up the left edges, steps half way between rows");
        // rows with identical extents collapse to a plain rectangle (collinear points removed)
        List<Shapes.Pt> q = Shapes.contour(List.of(new Shapes.Row(10, 50, 0, 10), new Shapes.Row(10, 50, 12, 22)), 3);
        assertEquals(List.of(pt(7, 0), pt(53, 0), pt(53, 22), pt(7, 22)), q);
        // padding widens every step
        assertEquals(pt(7, 0), Shapes.contour(rows, 3).get(0));
        // the single-row case is always one rectangle, whatever the style
        for (Shapes.Style st : Shapes.Style.values()) {
            var g = Shapes.build(st, List.of(new Shapes.Row(10, 50, 0, 10)), 3);
            assertEquals(1, g.rects().size());
            assertNull(g.polygon());
        }
    }

    private static Shapes.Pt pt(double x, double y) { return new Shapes.Pt(x, y); }

    @Test
    void manualIsOneEntryPerSelection() {
        Doc d = new Doc(true);
        for (String t : new String[]{"first line", "  second line", "third"}) d.lines.add(new Doc.Line(t, Doc.Kind.BODY, -1));
        List<Manual> ms = Manual.fromSegments(d, true, List.of(new Display.Seg(0, 6, 10), new Display.Seg(1, 0, 13), new Display.Seg(2, 0, 3)), -1, 0);
        assertEquals(1, ms.size(), "a three-line selection is one highlight");
        Manual m = ms.get(0);
        assertEquals(0, m.line0());
        assertEquals(6, m.col0());
        assertEquals(2, m.line1());
        assertEquals(3, m.col1());
        assertEquals("line\n  second line\nthi", m.text());
        // the pieces hug the text: inner line trimmed of its indentation
        assertEquals(List.of(List.of(0, 6, 10), List.of(1, 2, 13), List.of(2, 0, 3)), Manual.pieces(d, m).stream().map(a -> List.of(a[0], a[1], a[2])).toList());

        ManualModel mm = new ManualModel();
        mm.add(ms);
        mm.add(Manual.fromSegments(d, true, List.of(new Display.Seg(1, 2, 8)), -1, 0));
        assertEquals(2, mm.list().size());
        int id = mm.list().get(0).id();
        mm.remove(List.of(id));
        assertEquals(1, mm.list().size(), "removing acts on the whole multi-line highlight");
        assertTrue(mm.undo());
        assertEquals(2, mm.list().size());
        assertTrue(mm.list().get(0).multiLine());
        assertTrue(mm.redo());
        assertEquals(1, mm.list().size());
        mm.clear();
        assertTrue(mm.undo());
        assertEquals(1, mm.list().size());
        // rendering a multi-line manual yields pieces in one group
        Doc rd = new Doc(true);
        for (var l : d.lines) rd.lines.add(new Doc.Line(l.text, l.kind, -1));
        rd.manual = Manual.resolve(rd, List.of(m.withId(4)));
        Manual.apply(rd, rd.manual);
        var groups = rd.lines.stream().flatMap(x -> x.spans.stream()).map(Doc.Span::gid).distinct().toList();
        assertEquals(List.of(4), groups);
    }

    @Test
    void styleSettingPersistsAndDefaults() {
        assertEquals(Shapes.Style.RECT, new Settings().hlStyle, "continuous rectangle is the default");
        Settings s = new Settings();
        s.hlStyle = Shapes.Style.CONTOUR;
        assertEquals(Shapes.Style.CONTOUR, Settings.fromJson(s.toJson()).hlStyle);
        String old = s.toJson().replace("\"multiLineStyle\": \"CONTOUR\",", "");
        assertEquals(Shapes.Style.RECT, Settings.fromJson(old).hlStyle, "profiles saved before this setting get the default");
        assertEquals(Shapes.Style.CONTOUR, Opts.from(s).style);
    }

    private static final String LONG = "X-Long: " + "x".repeat(150);
    private static final byte[] REQ = ("POST /api/login HTTP/1.1\r\nHost: shop.example.com\r\n" + LONG + "\r\nContent-Type: application/json\r\n\r\n"
            + "{\"name\":\"été café\",\"role\":\"administrator\",\"profile\":{\"age\":42,\"city\":\"Milano\"},\"ok\":true}").getBytes(StandardCharsets.UTF_8);

    @Test
    void rendersThreeStyles() throws Exception {
        Settings s = new Settings();
        s.width = 460;
        s.prettyJson = true;
        s.rules.add(new Rule(true, "wrapped match", Rule.Target.REQUEST, Rule.Scope.LINE, "x{120}", false, "#0066FF", 2));
        Opts o = Opts.from(s);
        o.mode = Settings.Mode.REQUEST;
        Overrides ov = new Overrides();
        ov.wantMaps = true;
        Doc d = Prep.prepare(REQ, true, s, new Prep.Ctx(null, null, null, ov));
        Display disp = Display.of(d);
        int a = disp.text.indexOf("\"role\""), e = disp.text.indexOf("\"age\"") + 12;
        List<Manual> ms = Manual.fromSegments(d, true, disp.segments(a, e), 0x00A050, 2);
        assertEquals(1, ms.size());
        ov.wantMaps = false;
        ov.manual.add(ms.get(0).withId(1));
        o.overrides = ov;
        var ctx = Names.ctx(LocalDateTime.now(), "shop.example.com", "POST", "/api/login");
        BufferedImage[] img = new BufferedImage[3];
        for (Shapes.Style st : Shapes.Style.values()) {
            o.style = st;
            img[st.ordinal()] = ShotRenderer.render(REQ, null, s, o, null, null, ctx);
        }
        int rect = count(img[0], 0x0066FF) + count(img[0], 0x00A050), cont = count(img[1], 0x0066FF) + count(img[1], 0x00A050),
                per = count(img[2], 0x0066FF) + count(img[2], 0x00A050);
        assertTrue(rect > 100 && cont > 100 && per > 100);
        assertTrue(per > rect, "one box per line draws the inner row boundaries too: " + per + " vs " + rect);
        assertNotEquals(rect, cont, "contour hugs the rows instead of using the bounding box");
        assertEquals(img[0].getHeight(), img[2].getHeight());

        String out = System.getProperty("shot.sample.out", "");
        if (out.isEmpty()) return;
        File dir = new File(out);
        dir.mkdirs();
        ImageIO.write(img[0], "png", new File(dir, "sample-style-rect.png"));
        ImageIO.write(img[1], "png", new File(dir, "sample-style-contour.png"));
        ImageIO.write(img[2], "png", new File(dir, "sample-style-perline.png"));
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
