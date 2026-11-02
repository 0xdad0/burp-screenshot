package shot.core;

import java.util.*;

/** All user configuration. Plain mutable bag with JSON (de)serialisation. */
public final class Settings {
    public enum Mode {
        REQUEST("Request only"), RESPONSE("Response only"), SIDE("Side by side"), STACKED("Stacked (request above response)");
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
            "(?i)(?<=\"(?:password|secret|token)\"\\s{0,3}:\\s{0,3}\")[^\"]+");

    // layout
    public int width = 900, fontSize = 13, padding = 14, maxBodyLines = 40, borderWidth = 2;
    public String fontFamily = "Consolas", borderColor = "#E02020";
    public boolean wrap = true, rounded = true;
    // side by side: request pane share in percent (of 2*width), gap in px, same-height panes, max image width (0 = off)
    public int sideRatio = 50, sideGap = 1, maxTotalWidth = 2400;
    public boolean sideStretch = true;
    /** How a highlight that covers several rows (wrapped or multi-line) is drawn. */
    public Shapes.Style hlStyle = Shapes.Style.RECT;
    // output
    public String outputDir = System.getProperty("user.home") + java.io.File.separator + "burp-screenshots";
    public String filenameTemplate = "{date}_{time}_{host}_{method}_{path}";
    public String watermark = "";
    // masking
    public boolean maskEnabled = false;
    public List<String> maskPatterns = new ArrayList<>(DEFAULT_MASK);
    // filtering / highlighting
    public List<String> removeHeaders = new ArrayList<>(DEFAULT_REMOVE);
    public List<Rule> rules = new ArrayList<>();
    // JSON bodies
    public boolean prettyJson = false, colorJson = true;
    // pane labels and status line
    public boolean showLabels = false, showStatus = false;
    public String requestLabel = "Request", responseLabel = "Response", statusTemplate = "{status}, {size}, {elapsed}";
    // shared header removal file ({"headers": [...]}) shared with burp2obsidian
    public String sharedHeadersFile = "";
    // Obsidian embed
    public boolean saveToObsidian = false;
    public String obsidianAttachmentsFolder = "", obsidianNote = "", captionTemplate = "*Figure {fig} – {method} {path}*";
    public int figNext = 1;
    // dialog defaults
    public Mode mode = Mode.STACKED;
    public Format format = Format.PNG;
    public Theme theme = Theme.LIGHT;
    public boolean clipboard = true, save = true, highlightSelection = true;

    public static <E extends Enum<E>> E en(Class<E> c, Object v, E def) {
        try { return Enum.valueOf(c, String.valueOf(v)); } catch (Exception e) { return def; }
    }

    public String toJson() { return Json.write(toMap()); }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("width", width); m.put("fontFamily", fontFamily); m.put("fontSize", fontSize);
        m.put("padding", padding); m.put("wrap", wrap); m.put("maxBodyLines", maxBodyLines);
        m.put("borderColor", borderColor); m.put("borderWidth", borderWidth); m.put("rounded", rounded);
        m.put("outputDir", outputDir); m.put("filenameTemplate", filenameTemplate); m.put("watermark", watermark);
        m.put("maskEnabled", maskEnabled); m.put("maskPatterns", new ArrayList<Object>(maskPatterns));
        m.put("removeHeaders", new ArrayList<Object>(removeHeaders));
        List<Object> rl = new ArrayList<>();
        for (Rule r : rules) rl.add(r.toMap());
        m.put("rules", rl);
        m.put("mode", mode.name()); m.put("format", format.name()); m.put("theme", theme.name());
        m.put("clipboard", clipboard); m.put("save", save); m.put("highlightSelection", highlightSelection);
        m.put("sideRatio", sideRatio); m.put("sideGap", sideGap); m.put("sideStretch", sideStretch); m.put("maxTotalWidth", maxTotalWidth);
        m.put("multiLineStyle", hlStyle.name());
        m.put("prettyJson", prettyJson); m.put("colorJson", colorJson);
        m.put("showLabels", showLabels); m.put("requestLabel", requestLabel); m.put("responseLabel", responseLabel);
        m.put("showStatus", showStatus); m.put("statusTemplate", statusTemplate);
        m.put("sharedHeadersFile", sharedHeadersFile);
        m.put("saveToObsidian", saveToObsidian); m.put("obsidianAttachmentsFolder", obsidianAttachmentsFolder);
        m.put("obsidianNote", obsidianNote); m.put("captionTemplate", captionTemplate); m.put("figNext", figNext);
        return m;
    }

    public Settings copy() { return fromMap(toMap()); }

    /** Parses JSON over defaults; unknown or malformed fields keep their default. */
    @SuppressWarnings("unchecked")
    public static Settings fromJson(String json) { return fromMap((Map<String, Object>) Json.parse(json)); }

    public static Settings fromMap(Map<String, Object> m) {
        Settings s = new Settings();
        s.width = i(m, "width", s.width); s.fontFamily = str(m, "fontFamily", s.fontFamily);
        s.fontSize = i(m, "fontSize", s.fontSize); s.padding = i(m, "padding", s.padding);
        s.wrap = b(m, "wrap", s.wrap); s.maxBodyLines = i(m, "maxBodyLines", s.maxBodyLines);
        s.borderColor = str(m, "borderColor", s.borderColor); s.borderWidth = i(m, "borderWidth", s.borderWidth);
        s.rounded = b(m, "rounded", s.rounded);
        s.outputDir = str(m, "outputDir", s.outputDir); s.filenameTemplate = str(m, "filenameTemplate", s.filenameTemplate);
        s.watermark = str(m, "watermark", s.watermark);
        s.maskEnabled = b(m, "maskEnabled", s.maskEnabled);
        if (m.get("maskPatterns") instanceof List<?> l) s.maskPatterns = strs(l);
        if (m.get("removeHeaders") instanceof List<?> l) s.removeHeaders = strs(l);
        if (m.get("rules") instanceof List<?> l) {
            s.rules = new ArrayList<>();
            for (Object o : l) s.rules.add(Rule.fromMap(o));
        }
        s.mode = en(Mode.class, m.get("mode"), s.mode); s.format = en(Format.class, m.get("format"), s.format);
        s.theme = en(Theme.class, m.get("theme"), s.theme);
        s.clipboard = b(m, "clipboard", s.clipboard); s.save = b(m, "save", s.save);
        s.highlightSelection = b(m, "highlightSelection", s.highlightSelection);
        s.prettyJson = b(m, "prettyJson", s.prettyJson); s.colorJson = b(m, "colorJson", s.colorJson);
        s.showLabels = b(m, "showLabels", s.showLabels); s.requestLabel = str(m, "requestLabel", s.requestLabel);
        s.responseLabel = str(m, "responseLabel", s.responseLabel); s.showStatus = b(m, "showStatus", s.showStatus);
        s.statusTemplate = str(m, "statusTemplate", s.statusTemplate);
        s.sharedHeadersFile = str(m, "sharedHeadersFile", s.sharedHeadersFile);
        s.saveToObsidian = b(m, "saveToObsidian", s.saveToObsidian);
        s.obsidianAttachmentsFolder = str(m, "obsidianAttachmentsFolder", s.obsidianAttachmentsFolder);
        s.obsidianNote = str(m, "obsidianNote", s.obsidianNote); s.captionTemplate = str(m, "captionTemplate", s.captionTemplate);
        s.figNext = Math.max(1, i(m, "figNext", s.figNext));
        s.sideRatio = Math.min(80, Math.max(20, i(m, "sideRatio", s.sideRatio))); s.sideGap = Math.max(0, i(m, "sideGap", s.sideGap));
        s.sideStretch = b(m, "sideStretch", s.sideStretch); s.maxTotalWidth = Math.max(0, i(m, "maxTotalWidth", s.maxTotalWidth));
        s.hlStyle = en(Shapes.Style.class, m.get("multiLineStyle"), s.hlStyle);
        s.width = Math.max(200, s.width);
        s.fontSize = Math.max(6, s.fontSize);
        s.padding = Math.max(8, s.padding);
        s.borderWidth = Math.max(1, s.borderWidth);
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
