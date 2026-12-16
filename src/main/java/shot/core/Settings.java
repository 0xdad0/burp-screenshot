package shot.core;

import java.util.*;

/** All user configuration of one profile. Plain mutable bag with JSON (de)serialisation; unknown keys are ignored. */
public final class Settings {
    public enum Mode {
        REQUEST("Request only"), RESPONSE("Response only"), SIDE("Side by side"), STACKED("Stacked");
        private final String label;
        Mode(String l) { label = l; }
        @Override public String toString() { return label; }
    }
    public enum Format { PNG, JPG; public String ext() { return name().toLowerCase(Locale.ROOT); } }
    public enum Theme { LIGHT, DARK }

    public static final List<String> DEFAULT_REMOVE = List.of("Cookie", "Authorization", "User-Agent", "Accept",
            "Accept-Encoding", "Accept-Language", "Connection", "Upgrade-Insecure-Requests", "Sec-Fetch-*", "Sec-Ch-Ua*");
    public static final List<String> DEFAULT_MASK = List.of(
            "(?i)(?<=password=)[^&\\s]+",
            "(?i)(?<=\"(?:password|secret|token)\"\\s{0,3}:\\s{0,3}\")[^\"]+",
            "(?i)(?<=^Authorization:\\s{0,3})\\S.*",
            "(?i)(?<=\\bBearer\\s{1,3})[A-Za-z0-9._~+/=-]+",
            "eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*",
            "(?i)(?<=^Set-Cookie:\\s{0,3}[^=\\s;]{1,64}=)[^;\\s]+",
            "(?i)(?<=^Cookie:[^\\r\\n]{0,400}?\\b[^=\\s;]{1,64}=)[^;\\s]+",
            "(?i)(?<=(?:api[_-]?key|x-api-key)[\"']?\\s{0,3}[:=]\\s{0,3}[\"']?)[^\"'&\\s,;]+");

    // image layout
    public static final int MIN_WIDTH = 200, MAX_WIDTH = 6000;
    public static final String DEFAULT_QUICK_WIDTHS = "600, 900, 1200, 1600";
    /** Preset widths of the quick-width menu, comma-separated pixels (parsed leniently by parseWidths). */
    public String quickWidths = DEFAULT_QUICK_WIDTHS;
    public int width = 900, fontSize = 13, padding = 14, maxBodyLines = 40, borderWidth = 2;
    public String fontFamily = "Consolas", borderColor = "#E02020";
    public boolean wrap = true, rounded = true;
    /** Image scale for crisp output in documents (1..MAX_SCALE): layout is unchanged, pixels are multiplied (DPI = 96 x scale). */
    public int scale = 2;
    public static final int MAX_SCALE = 4;
    /** Numbered badges on every highlight, optionally with a legend strip under the image. */
    public boolean callouts = false, calloutLegend = false;
    public boolean prettyJson = false, colorJson = true;
    public boolean showLabels = true, showStatus = false;
    /** Full URL (scheme, host, port, path and query) on a bar above the panes. */
    public boolean showUrl = false;
    public String requestLabel = "Request", responseLabel = "Response";
    // side by side: request pane share in percent (of 2*width), gap in px, same-height panes, max image width (0 = off)
    public int sideRatio = 50, sideGap = 1, maxTotalWidth = 2400;
    public boolean sideStretch = true;
    /** How a highlight that covers several rows (wrapped or multi-line) is drawn. */
    public Shapes.Style hlStyle = Shapes.Style.RECT;
    // output defaults (the capture dialog starts from these; the quick action uses them as they are)
    public Mode mode = Mode.SIDE;
    public Format format = Format.PNG;
    public Theme theme = Theme.LIGHT;
    public boolean clipboard = true, save = true;
    public String outputDir = System.getProperty("user.home") + java.io.File.separator + "burp-screenshots";
    public String filenameTemplate = "{date}_{time}_{host}_{method}_{path}";
    public String watermark = "";
    /** Notes workflow: the clipboard gets "![[file]]" plus a caption instead of the image (needs "save"). {n} = figure counter. */
    public boolean embedClipboard = false;
    public String embedCaption = "*Figure {n} – {method} {host}{path}*";
    public int figureCounter = 1;
    // headers, masking, highlight rules
    public List<String> removeHeaders = new ArrayList<>(DEFAULT_REMOVE);
    public String sharedHeadersFile = "";
    public boolean maskEnabled = true; // on by default: these images end up in client reports
    public List<String> maskPatterns = new ArrayList<>(DEFAULT_MASK);
    public List<Rule> rules = new ArrayList<>();
    // text copy
    public TextCopy.Format textFormat = TextCopy.Format.MARKDOWN;
    public boolean textHeadings = false, textProcess = true, textTruncate = false;

    /** Valid widths (integers within MIN..MAX, no duplicates, in order); invalid entries are ignored, empty falls back to the defaults. */
    public static List<Integer> parseWidths(String text) {
        List<Integer> out = new ArrayList<>();
        for (String part : (text == null ? "" : text).split("[,;\\s]+")) {
            try {
                int w = Integer.parseInt(part.trim());
                if (w >= MIN_WIDTH && w <= MAX_WIDTH && !out.contains(w)) out.add(w);
            } catch (NumberFormatException ignored) { }
        }
        return out.isEmpty() && !DEFAULT_QUICK_WIDTHS.equals(text) ? parseWidths(DEFAULT_QUICK_WIDTHS) : out;
    }

    public static String normalizeWidths(String text) {
        StringJoiner j = new StringJoiner(", ");
        for (int w : parseWidths(text)) j.add(Integer.toString(w));
        return j.toString();
    }

    public static <E extends Enum<E>> E en(Class<E> c, Object v, E def) {
        try { return Enum.valueOf(c, String.valueOf(v)); } catch (Exception e) { return def; }
    }

    public String toJson() { return Json.write(toMap()); }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("quickWidths", normalizeWidths(quickWidths)); m.put("width", width); m.put("fontFamily", fontFamily); m.put("fontSize", fontSize); m.put("padding", padding);
        m.put("wrap", wrap); m.put("maxBodyLines", maxBodyLines); m.put("prettyJson", prettyJson); m.put("colorJson", colorJson);
        m.put("showLabels", showLabels); m.put("requestLabel", requestLabel); m.put("responseLabel", responseLabel); m.put("showStatus", showStatus); m.put("showUrl", showUrl);
        m.put("sideRatio", sideRatio); m.put("sideGap", sideGap); m.put("sideStretch", sideStretch); m.put("maxTotalWidth", maxTotalWidth);
        m.put("mode", mode.name()); m.put("format", format.name()); m.put("theme", theme.name());
        m.put("clipboard", clipboard); m.put("save", save); m.put("outputDir", outputDir);
        m.put("filenameTemplate", filenameTemplate); m.put("watermark", watermark);
        m.put("embedClipboard", embedClipboard); m.put("embedCaption", embedCaption); m.put("figureCounter", figureCounter);
        m.put("scale", scale); m.put("hiDpi", true); m.put("callouts", callouts); m.put("calloutLegend", calloutLegend);
        m.put("removeHeaders", new ArrayList<Object>(removeHeaders)); m.put("sharedHeadersFile", sharedHeadersFile);
        m.put("borderColor", borderColor); m.put("borderWidth", borderWidth); m.put("rounded", rounded); m.put("multiLineStyle", hlStyle.name());
        m.put("maskEnabled", maskEnabled); m.put("maskPatterns", new ArrayList<Object>(maskPatterns));
        List<Object> rl = new ArrayList<>();
        for (Rule r : rules) rl.add(r.toMap());
        m.put("rules", rl);
        m.put("textFormat", textFormat.name()); m.put("textHeadings", textHeadings);
        m.put("textProcess", textProcess); m.put("textTruncate", textTruncate);
        return m;
    }

    public Settings copy() { return fromMap(toMap()); }

    @SuppressWarnings("unchecked")
    public static Settings fromJson(String json) { return fromMap((Map<String, Object>) Json.parse(json)); }

    /** Reads known keys over the defaults; unknown keys (for example from older versions) are ignored and dropped on the next save. */
    public static Settings fromMap(Map<String, Object> m) {
        Settings s = new Settings();
        s.quickWidths = normalizeWidths(str(m, "quickWidths", s.quickWidths));
        s.width = Math.min(MAX_WIDTH, Math.max(MIN_WIDTH, i(m, "width", s.width))); s.fontFamily = str(m, "fontFamily", s.fontFamily);
        s.fontSize = Math.max(6, i(m, "fontSize", s.fontSize)); s.padding = Math.max(8, i(m, "padding", s.padding));
        s.wrap = b(m, "wrap", s.wrap); s.maxBodyLines = i(m, "maxBodyLines", s.maxBodyLines);
        s.prettyJson = b(m, "prettyJson", s.prettyJson); s.colorJson = b(m, "colorJson", s.colorJson);
        s.showLabels = b(m, "showLabels", s.showLabels); s.requestLabel = str(m, "requestLabel", s.requestLabel);
        s.responseLabel = str(m, "responseLabel", s.responseLabel); s.showStatus = b(m, "showStatus", s.showStatus); s.showUrl = b(m, "showUrl", s.showUrl);
        s.sideRatio = Math.min(80, Math.max(20, i(m, "sideRatio", s.sideRatio))); s.sideGap = Math.max(0, i(m, "sideGap", s.sideGap));
        s.sideStretch = b(m, "sideStretch", s.sideStretch); s.maxTotalWidth = Math.max(0, i(m, "maxTotalWidth", s.maxTotalWidth));
        s.mode = en(Mode.class, m.get("mode"), s.mode); s.format = en(Format.class, m.get("format"), s.format);
        s.theme = en(Theme.class, m.get("theme"), s.theme);
        s.clipboard = b(m, "clipboard", s.clipboard); s.save = b(m, "save", s.save);
        s.outputDir = str(m, "outputDir", s.outputDir); s.filenameTemplate = str(m, "filenameTemplate", s.filenameTemplate);
        s.watermark = str(m, "watermark", s.watermark);
        s.embedClipboard = b(m, "embedClipboard", s.embedClipboard); s.embedCaption = str(m, "embedCaption", s.embedCaption);
        s.figureCounter = Math.max(1, i(m, "figureCounter", s.figureCounter));
        // profiles saved before the 2x default carry scale 1 without the hiDpi marker: raise them once
        s.scale = Math.min(MAX_SCALE, Math.max(m.containsKey("hiDpi") ? 1 : 2, i(m, "scale", s.scale))); s.callouts = b(m, "callouts", s.callouts);
        s.calloutLegend = b(m, "calloutLegend", s.calloutLegend);
        if (m.get("removeHeaders") instanceof List<?> l) s.removeHeaders = strs(l);
        s.sharedHeadersFile = str(m, "sharedHeadersFile", s.sharedHeadersFile);
        s.borderColor = str(m, "borderColor", s.borderColor); s.borderWidth = Math.max(1, i(m, "borderWidth", s.borderWidth));
        s.rounded = b(m, "rounded", s.rounded); s.hlStyle = en(Shapes.Style.class, m.get("multiLineStyle"), s.hlStyle);
        s.maskEnabled = b(m, "maskEnabled", s.maskEnabled);
        if (m.get("maskPatterns") instanceof List<?> l) s.maskPatterns = strs(l);
        if (m.get("rules") instanceof List<?> l) {
            s.rules = new ArrayList<>();
            for (Object o : l) s.rules.add(Rule.fromMap(o));
        }
        s.textFormat = en(TextCopy.Format.class, m.get("textFormat"), s.textFormat); s.textHeadings = b(m, "textHeadings", s.textHeadings);
        s.textProcess = b(m, "textProcess", s.textProcess); s.textTruncate = b(m, "textTruncate", s.textTruncate);
        return s;
    }

    private static int i(Map<String, Object> m, String k, int d) { return m.get(k) instanceof Number n ? n.intValue() : d; }
    private static boolean b(Map<String, Object> m, String k, boolean d) { return m.get(k) instanceof Boolean v ? v : d; }
    private static String str(Map<String, Object> m, String k, String d) { return m.get(k) instanceof String v ? v : d; }
    private static List<String> strs(List<?> l) {
        List<String> r = new ArrayList<>();
        for (Object o : l) r.add(String.valueOf(o));
        return r;
    }
}
