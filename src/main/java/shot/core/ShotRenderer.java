package shot.core;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Java2D rendering (headless safe: draws into a BufferedImage only). */
public final class ShotRenderer {
    private ShotRenderer() {}

    private record Palette(int bg, int fg, int method, int url, int name, int value, int muted, int sep, int mask, int bar,
                           int jKey, int jStr, int jNum, int jLit, int accent) {}

    // Burp-like: light = classic Burp editor (white, grey pane bars, orange accent), dark = Burp's Darcula-style theme.
    // ponytail: colours are eyeballed from Burp 2024+, tweak here if a shade is off.
    private static final Palette LIGHT = new Palette(0xFFFFFF, 0x000000, 0x0033B3, 0x000000, 0x871094, 0x000000, 0x6E6E6E, 0xC9C9C9,
            0x303030, 0xF2F2F2, 0x871094, 0x067D17, 0x1750EB, 0x0033B3, 0xFF6633);
    private static final Palette DARK = new Palette(0x2B2B2B, 0xBBBBBB, 0xCC7832, 0xA9B7C6, 0x9876AA, 0xA9B7C6, 0x808080, 0x515151,
            0x9E9E9E, 0x3C3F41, 0x9876AA, 0x6A8759, 0x6897BB, 0xCC7832, 0xFF6633);

    /**
     * @param req raw request (may be null), res raw response (may be null)
     * @param extra additional highlight rules; the rule target decides the side
     * @param sel editor selection to highlight exactly (nullable)
     * @param ctx placeholders: date, time, host, method, path and optionally elapsed (e.g. "85 ms"); warnings go to o.notes
     */
    public static BufferedImage render(byte[] req, byte[] res, Settings s, Opts o, List<Rule> extra, Sel sel, Map<String, String> ctx) {
        boolean wantReq = o.mode != Settings.Mode.RESPONSE, wantRes = o.mode != Settings.Mode.REQUEST;
        List<String> shared = HeaderFilter.readShared(s.sharedHeadersFile, o.notes); // re-read on every screenshot
        List<Doc> docs = new ArrayList<>();
        for (int side = 0; side < 2; side++) {
            boolean isReq = side == 0;
            byte[] raw = isReq ? req : res;
            if (!(isReq ? wantReq : wantRes) || raw == null || raw.length == 0) continue;
            Doc d = Prep.prepare(raw, isReq, s, new Prep.Ctx(shared, extra, sel != null && sel.request() == isReq ? sel : null, o.overrides));
            Prep.collapse(d);
            if (d.selectionNote != null) o.notes.add(d.selectionNote);
            o.notes.addAll(d.warnings);
            docs.add(d);
        }
        if (docs.isEmpty()) throw new IllegalArgumentException("Nothing to render for mode " + o.mode + " (message missing)");
        int width = o.width != null ? Math.min(Settings.MAX_WIDTH, Math.max(Settings.MIN_WIDTH, o.width)) : s.width;
        Plan plan = Plan.of(s, width, docs.size(), o.mode);
        if (plan.fellBack()) o.notes.add("side by side would be " + (2 * width + Math.max(0, s.sideGap)) + " px wide (max " + s.maxTotalWidth + "); using stacked");
        boolean side = plan.side();

        Palette pal = o.theme == Settings.Theme.DARK ? DARK : LIGHT;
        Font font = font(s.fontFamily, s.fontSize);
        BufferedImage scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D g0 = scratch.createGraphics();
        hints(g0);
        FontMetrics fm = g0.getFontMetrics(font);
        g0.dispose();

        int pad = s.padding, lineH = fm.getHeight() + 6, barH = lineH + 4;
        int n = docs.size();
        List<List<Layout.VLine>> panels = new ArrayList<>();
        int[] bar = new int[n], ph = new int[n];
        String[] label = new String[n], status = new String[n];
        for (int i = 0; i < n; i++) {
            Doc d = docs.get(i);
            panels.add(Layout.layout(d, fm::charWidth, plan.widths()[i] - 2 * pad, s.wrap, o.maxBodyLines != null ? o.maxBodyLines : s.maxBodyLines));
            label[i] = s.showLabels ? (d.request ? s.requestLabel : s.responseLabel) : "";
            status[i] = !d.request && (o.overrides != null && o.overrides.status != null ? o.overrides.status : s.showStatus) ? status(res, "{status}, {size}, {elapsed}", ctx) : "";
            bar[i] = label[i].isEmpty() && status[i].isEmpty() ? 0 : barH;
            ph[i] = bar[i] + 2 * pad + Math.max(1, panels.get(i).size()) * lineH;
        }
        // numbered callouts: same traversal order as drawPanel, so the legend numbers match the badges
        Shapes.Style style = o.style != null ? o.style : s.hlStyle;
        List<Leg> legend = new ArrayList<>();
        int[] num = s.callouts ? new int[]{0} : null;
        int[] first = new int[n];
        if (num != null) {
            for (int i = 0; i < n; i++) {
                first[i] = num[0];
                for (Shapes.Placed p : Shapes.place(panels.get(i), fm::charWidth, style, 0, 0, lineH, 1, fm.getHeight() + 4, 3)) {
                    num[0]++;
                    if (s.calloutLegend) legend.add(new Leg(num[0], p.rgb() >= 0 ? p.rgb() : Highlighter.parseColor(s.borderColor, 0xE02020), legendText(s, p)));
                }
            }
        }
        int k = Math.min(Settings.MAX_SCALE, Math.max(1, o.scale != null ? o.scale : s.scale));
        Font small0 = font.deriveFont(Math.max(8f, s.fontSize - 2f));
        int shown = Math.min(legend.size(), MAX_LEGEND), legLine = fontHeight(small0) + 3;
        int legH = shown == 0 ? 0 : shown * legLine + (legend.size() > shown ? legLine : 0) + pad;
        int w = plan.imageWidth(), h;
        if (side) h = Math.max(ph[0], ph[1]);
        else if (n == 2) h = ph[0] + ph[1] + 1;
        else h = ph[0];

        String caption = s.watermark == null ? "" : Names.fill(s.watermark, ctx).trim();
        if (o.overrides != null && o.overrides.timestamp && !ctx.getOrDefault("timestamp", "").isEmpty())
            caption = ctx.get("timestamp") + (caption.isEmpty() ? "" : "  |  " + caption);
        Font small = font.deriveFont(Math.max(8f, s.fontSize - 2f));
        int capH = caption.isEmpty() ? 0 : fontHeight(small) + pad / 2 + 2;

        // optional URL bar above the panes: "URL" + the complete URL, wrapped at any character
        String url = (o.showUrl != null ? o.showUrl : s.showUrl) ? ctx.getOrDefault("url", "").trim() : "";
        List<String> urlRows = new ArrayList<>();
        int urlX = pad + fm.stringWidth("URL") + pad;
        if (!url.isEmpty()) {
            StringBuilder cur = new StringBuilder();
            int cw = 0;
            for (char ch : url.toCharArray()) {
                int cwid = fm.charWidth(ch);
                if (cw + cwid > w - pad - urlX && cur.length() > 0) { urlRows.add(cur.toString()); cur.setLength(0); cw = 0; }
                cur.append(ch);
                cw += cwid;
            }
            urlRows.add(cur.toString());
        }
        int urlRowH = fm.getHeight() + 2, urlH = urlRows.isEmpty() ? 0 : urlRows.size() * urlRowH + pad + 1;
        h += urlH;

        int want = k;
        while (k > 1 && (long) w * k * (h + legH + capH) * k > MAX_PIXELS) k--; // keep huge captures within memory
        if (k < want) o.notes.add("image scale lowered from " + want + "x to " + k + "x (the image would exceed " + MAX_PIXELS / 1_000_000 + " megapixels)");
        o.appliedScale = k;
        BufferedImage img = new BufferedImage(w * k, (h + legH + capH) * k, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        hints(g);
        g.scale(k, k); // everything below is drawn in 1x layout coordinates; k only multiplies the pixels
        g.setColor(new Color(pal.bg));
        g.fillRect(0, 0, w, h + legH + capH);
        if (urlH > 0) {
            g.setColor(new Color(pal.bar));
            g.fillRect(0, 0, w, urlH);
            g.setColor(new Color(pal.sep));
            g.fillRect(0, urlH - 1, w, 1);
            g.setFont(font.deriveFont(Font.BOLD));
            g.setColor(new Color(pal.muted));
            g.drawString("URL", pad, pad / 2 + fm.getAscent());
            g.setFont(font);
            g.setColor(new Color(pal.fg));
            for (int i = 0; i < urlRows.size(); i++) g.drawString(urlRows.get(i), urlX, pad / 2 + fm.getAscent() + i * urlRowH);
            g.translate(0, urlH);
            h -= urlH; // the rest is laid out below the bar; the image is urlH taller
        }
        for (int i = 0; i < n; i++) {
            int ox = side && i == 1 ? plan.widths()[0] + plan.gap() : 0, oy = side || i == 0 ? 0 : ph[0] + 1;
            if (bar[i] > 0) drawBar(g, font, fm, pal, ox, oy, plan.widths()[i], bar[i], pad, label[i], status[i]);
            drawPanel(g, font, fm, panels.get(i), ox, oy + bar[i], s, pal, lineH, style, k, num == null ? -1 : first[i]);
        }
        g.setColor(new Color(pal.sep));
        if (side && s.sideStretch && plan.gap() >= 1) g.fillRect(plan.widths()[0] + (plan.gap() - 1) / 2, 0, 1, h);
        if (side && !s.sideStretch) { // separate cards of natural height
            g.drawRect(0, 0, plan.widths()[0] - 1, ph[0] - 1);
            g.drawRect(plan.widths()[0] + plan.gap(), 0, plan.widths()[1] - 1, ph[1] - 1);
        }
        if (n == 2 && !side) g.fillRect(0, ph[0], w, 1);
        if (legH > 0) drawLegend(g, small, pal, legend.subList(0, shown), legend.size() - shown, w, h, pad, legLine);
        if (capH > 0) {
            g.setFont(small);
            g.setColor(new Color(pal.muted));
            FontMetrics sf = g.getFontMetrics();
            g.drawString(caption, Math.max(pad, w - pad - sf.stringWidth(caption)), h + legH + sf.getAscent() + 1);
        }
        g.dispose();
        return img;
    }

    /** "HTTP 200 OK, 1.2 KB, 85 ms" from the template placeholders {status} {size} {elapsed}; empty parts vanish. */
    public static String status(byte[] res, String tpl, Map<String, String> ctx) {
        if (res == null || res.length == 0) return "";
        int e = 0;
        while (e < res.length && res[e] != '\r' && res[e] != '\n') e++;
        String start = new String(res, 0, e, java.nio.charset.StandardCharsets.UTF_8).replaceFirst("^HTTP/[\\d.]+", "HTTP");
        int[] sp = Prep.split(res);
        Map<String, String> m = new LinkedHashMap<>();
        m.put("status", start);
        m.put("size", size(res.length - Math.min(sp[1], res.length)));
        m.put("elapsed", ctx.getOrDefault("elapsed", ""));
        return Names.fill(tpl, m).replaceAll("\\s*,\\s*(?=,|$)", "").replaceAll("^\\s*,\\s*", "").trim();
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", b / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", b / 1048576.0);
    }

    private static void drawBar(Graphics2D g, Font font, FontMetrics fm, Palette pal, int ox, int oy, int w, int bh, int pad,
                                String label, String status) {
        g.setColor(new Color(pal.bar));
        g.fillRect(ox, oy, w, bh);
        g.setColor(new Color(pal.sep));
        g.fillRect(ox, oy + bh - 1, w, 1);
        int base = oy + (bh - fm.getHeight()) / 2 + fm.getAscent(), x = ox + pad;
        Font bold = font.deriveFont(Font.BOLD);
        if (!label.isEmpty()) {
            g.setFont(bold);
            g.setColor(new Color(pal.fg));
            g.drawString(label, x, base);
            x += g.getFontMetrics().stringWidth(label) + pad;
        }
        int right = ox + w - pad, sw = status.isEmpty() ? 0 : fm.stringWidth(status);
        // Burp message-editor view tabs, "Raw" active (the image is the raw message); only when they fit
        String[] tabs = {"Pretty", "Raw", "Hex"};
        int tw = 0, gap = pad;
        for (String t : tabs) tw += fm.stringWidth(t) + gap;
        if (!label.isEmpty() && x + tw - gap + (sw > 0 ? sw + pad : 0) <= right) {
            g.setFont(font);
            for (String t : tabs) {
                int cw = fm.stringWidth(t);
                boolean on = t.equals("Raw");
                g.setColor(new Color(on ? pal.fg : pal.muted));
                g.drawString(t, x, base);
                if (on) {
                    g.setColor(new Color(pal.accent));
                    g.fillRect(x, oy + bh - 3, cw, 2);
                }
                x += cw + gap;
            }
        }
        if (sw > 0) {
            g.setFont(font);
            g.setColor(new Color(pal.muted));
            g.drawString(status, Math.max(ox + pad, right - sw), base);
        }
    }

    /** Requested family, or Monospaced when it is not installed (Java silently substitutes Dialog otherwise). */
    public static Font font(String family, int size) {
        Font f = new Font(family, Font.PLAIN, size);
        return f.getFamily().equalsIgnoreCase(family.trim()) ? f : new Font(Font.MONOSPACED, Font.PLAIN, size);
    }

    private static int fontHeight(Font f) {
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
        hints(g);
        int h = g.getFontMetrics(f).getHeight();
        g.dispose();
        return h;
    }

    private static final long MAX_PIXELS = 60_000_000L;

    private static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private record Leg(int n, int rgb, String text) {}

    private static final int MAX_LEGEND = 20;

    /** "Rule label: matched text" (the text is the displayed one, so masked characters stay masked). */
    private static String legendText(Settings s, Shapes.Placed p) {
        String label = p.rule() >= 0 && p.rule() < s.rules.size() ? s.rules.get(p.rule()).label() : p.rule() == -2 ? "Highlight" : "Selection";
        String t = p.text() == null ? "" : p.text().strip();
        if (t.length() > 60) t = t.substring(0, 57) + "...";
        return t.isEmpty() ? label : label + ": " + t;
    }

    /** Filled circle with the number, text colour chosen for contrast. */
    private static void badge(Graphics2D g, Font font, int num, double cx, double cy, double d, int rgb) {
        g.setColor(new Color(rgb));
        g.fill(new java.awt.geom.Ellipse2D.Double(cx - d / 2, cy - d / 2, d, d));
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(1f));
        g.draw(new java.awt.geom.Ellipse2D.Double(cx - d / 2, cy - d / 2, d, d));
        int lum = (((rgb >> 16) & 0xFF) * 299 + ((rgb >> 8) & 0xFF) * 587 + (rgb & 0xFF) * 114) / 1000;
        g.setColor(lum > 170 ? Color.BLACK : Color.WHITE);
        g.setFont(font.deriveFont(Font.BOLD, (float) Math.max(7, d * 0.62)));
        FontMetrics f = g.getFontMetrics();
        String t = Integer.toString(num);
        g.drawString(t, (float) (cx - f.stringWidth(t) / 2.0), (float) (cy + (f.getAscent() - f.getDescent()) / 2.0));
    }

    private static void drawLegend(Graphics2D g, Font small, Palette pal, List<Leg> legs, int more, int w, int top, int pad, int line) {
        g.setColor(new Color(pal.sep));
        g.fillRect(0, top, w, 1);
        g.setFont(small);
        FontMetrics f = g.getFontMetrics();
        int y = top + pad / 2;
        double d = f.getHeight() * 0.95;
        for (Leg l : legs) {
            badge(g, small, l.n(), pad + d / 2, y + line / 2.0, d, l.rgb());
            g.setFont(small);
            g.setColor(new Color(pal.fg));
            g.drawString(l.text(), (float) (pad + d + 6), y + (line + f.getAscent() - f.getDescent()) / 2f - 1);
            y += line;
        }
        if (more > 0) {
            g.setColor(new Color(pal.muted));
            g.drawString("+ " + more + " more", (float) (pad + d + 6), y + (line + f.getAscent() - f.getDescent()) / 2f - 1);
        }
    }

    private static void drawPanel(Graphics2D g, Font font, FontMetrics fm, List<Layout.VLine> lines, int ox, int oy,
                                  Settings s, Palette pal, int lineH, Shapes.Style style, int scale, int firstBadge) {
        g.setFont(font);
        int asc = fm.getAscent(), fh = fm.getHeight();
        int defRgb = Highlighter.parseColor(s.borderColor, 0xE02020);
        for (int i = 0; i < lines.size(); i++) {
            Layout.VLine v = lines.get(i);
            int top = oy + s.padding + i * lineH, base = top + 3 + asc;
            // text, grouped in runs of equal colour (mask chars become filled bars)
            String t = v.text();
            int len = t.length();
            int[] xs = new int[len + 1], cs = new int[len];
            xs[0] = ox + s.padding;
            for (int k = 0; k < len; k++) {
                xs[k + 1] = xs[k] + fm.charWidth(t.charAt(k));
                cs[k] = t.charAt(k) == Highlighter.MASK_CHAR ? -1 : color(pal, v, k);
            }
            for (int k = 0, e; k < len; k = e) {
                for (e = k; e < len && cs[e] == cs[k]; e++) { }
                if (cs[k] == -1) {
                    g.setColor(new Color(pal.mask));
                    g.fillRect(xs[k], top + 3, xs[e] - xs[k], fh);
                } else {
                    g.setColor(new Color(cs[k]));
                    // scaled output: per-glyph placement from the 1x metrics, so text can never drift away from its highlight box
                    if (scale > 1) for (int c = k; c < e; c++) g.drawString(String.valueOf(t.charAt(c)), xs[c], base);
                    else g.drawString(t.substring(k, e), xs[k], base);
                }
            }
        }
        // highlight shapes: ONE shape per logical span (a wrapped match or a multi-line selection is not split) in the chosen style
        int badgeNo = firstBadge;
        for (Shapes.Placed p : Shapes.place(lines, fm::charWidth, style, ox + s.padding, oy + s.padding, lineH, 1, fh + 4, 3)) {
            int bw = p.width() > 0 ? p.width() : s.borderWidth;
            g.setColor(new Color(p.rgb() >= 0 ? p.rgb() : defRgb));
            g.setStroke(new BasicStroke(bw, BasicStroke.CAP_ROUND, s.rounded ? BasicStroke.JOIN_ROUND : BasicStroke.JOIN_MITER));
            double arc = s.rounded ? 8 : 0;
            if (p.geo().polygon() != null) {
                java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
                boolean first = true;
                for (Shapes.Pt pt : p.geo().polygon()) {
                    if (first) path.moveTo(pt.x(), pt.y()); else path.lineTo(pt.x(), pt.y());
                    first = false;
                }
                path.closePath();
                g.draw(path);
            } else {
                for (Shapes.Rect r : p.geo().rects()) g.draw(new RoundRectangle2D.Double(r.x(), r.y(), r.w(), r.h(), arc, arc));
            }
            if (firstBadge >= 0) { // numbered callout on the shape's top-left corner
                double bx = Double.MAX_VALUE, by = Double.MAX_VALUE, d = fh * 0.95;
                if (p.geo().polygon() != null) for (Shapes.Pt pt : p.geo().polygon()) { bx = Math.min(bx, pt.x()); by = Math.min(by, pt.y()); }
                else for (Shapes.Rect r : p.geo().rects()) { bx = Math.min(bx, r.x()); by = Math.min(by, r.y()); }
                badge(g, font, ++badgeNo, Math.max(d / 2 + 1, bx - d * 0.15), Math.max(d / 2 + 1, by - d * 0.3), d, p.rgb() >= 0 ? p.rgb() : defRgb);
                g.setFont(font);
            }
        }
    }

    /** Colour for character col of a visual line, following basic HTTP and JSON syntax. */
    private static int color(Palette p, Layout.VLine v, int col) {
        Doc.Line l = v.src();
        int c = Math.min(v.srcStart() + col, Math.max(0, l.text.length() - 1));
        return switch (l.kind) {
            case START -> {
                int s1 = l.text.indexOf(' ');
                int s2 = !l.text.startsWith("HTTP/") ? l.text.lastIndexOf(' ') : l.text.indexOf(' ', s1 + 1);
                if (s1 < 0 || c < s1) yield p.method;
                if (s2 <= s1 || c < s2) yield p.url;
                yield p.muted;
            }
            case HEADER -> l.nameEnd < 0 ? p.fg : c < l.nameEnd ? p.name : c == l.nameEnd ? p.fg : p.value;
            case BODY -> {
                byte st = l.styles != null && c < l.styles.length ? l.styles[c] : JsonFmt.PLAIN;
                yield switch (st) {
                    case JsonFmt.KEY -> p.jKey;
                    case JsonFmt.STR -> p.jStr;
                    case JsonFmt.NUM -> p.jNum;
                    case JsonFmt.LIT -> p.jLit;
                    default -> p.fg;
                };
            }
            case NOTE -> p.muted;
        };
    }

    public static byte[] encode(BufferedImage img, Settings.Format f, float quality) throws java.io.IOException { return encode(img, f, quality, 96); }

    /** Encodes with the pixel density written into the file (PNG pHYs / JPEG JFIF), so Word and PDF tools size it correctly. */
    public static byte[] encode(BufferedImage img, Settings.Format f, float quality, int dpi) throws java.io.IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        boolean png = f == Settings.Format.PNG;
        ImageWriter w = ImageIO.getImageWritersByFormatName(png ? "png" : "jpg").next();
        ImageWriteParam prm = w.getDefaultWriteParam();
        if (!png) {
            prm.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            prm.setCompressionQuality(quality);
        }
        IIOMetadata meta = w.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img), prm);
        try {
            String fmt = meta.getNativeMetadataFormatName();
            javax.imageio.metadata.IIOMetadataNode root = (javax.imageio.metadata.IIOMetadataNode) meta.getAsTree(fmt);
            if (png) {
                javax.imageio.metadata.IIOMetadataNode p = new javax.imageio.metadata.IIOMetadataNode("pHYs");
                String ppm = Integer.toString((int) Math.round(dpi / 0.0254));
                p.setAttribute("pixelsPerUnitXAxis", ppm);
                p.setAttribute("pixelsPerUnitYAxis", ppm);
                p.setAttribute("unitSpecifier", "meter");
                root.appendChild(p);
            } else {
                javax.imageio.metadata.IIOMetadataNode jfif = (javax.imageio.metadata.IIOMetadataNode) root.getElementsByTagName("app0JFIF").item(0);
                jfif.setAttribute("resUnits", "1"); // dots per inch
                jfif.setAttribute("Xdensity", Integer.toString(dpi));
                jfif.setAttribute("Ydensity", Integer.toString(dpi));
            }
            meta.setFromTree(fmt, root);
        } catch (javax.imageio.metadata.IIOInvalidTreeException | RuntimeException e) {
            meta = null; // the image is still valid without the density tag
        }
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bos)) {
            w.setOutput(out);
            w.write(null, new IIOImage(img, null, meta), prm);
        } finally {
            w.dispose();
        }
        return bos.toByteArray();
    }
}
