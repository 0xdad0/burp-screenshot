package shot.core;

import java.util.ArrayList;
import java.util.List;

/** Per-capture choices (what the dialog edits). notes collects warnings/info from rendering for the caller to log. */
public final class Opts {
    public Settings.Mode mode;
    public Settings.Format format;
    public Settings.Theme theme;
    public boolean clipboard, save, highlightSelection;
    public final List<String> notes = new ArrayList<>();
    /** Per-capture overrides (manual highlights, header toggles, mask/pretty); null = none. */
    public Overrides overrides;
    /** Multi-row highlight style for this capture (null = profile). */
    public Shapes.Style style;
    /** Image width per message for this capture (null = profile width); goes through the same renderer path. */
    public Integer width;

    public static Opts from(Settings s) {
        Opts o = new Opts();
        o.mode = s.mode; o.format = s.format; o.theme = s.theme;
        o.style = s.hlStyle; o.clipboard = s.clipboard; o.save = s.save; o.highlightSelection = true;
        return o;
    }
}
