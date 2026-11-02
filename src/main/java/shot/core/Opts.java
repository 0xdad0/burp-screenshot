package shot.core;

import java.util.ArrayList;
import java.util.List;

/** Per-capture choices (what the dialog edits). notes collects warnings/info from rendering for the caller to log. */
public final class Opts {
    public Settings.Mode mode;
    public Settings.Format format;
    public Settings.Theme theme;
    public boolean clipboard, save, obsidian, highlightSelection;
    public final List<String> notes = new ArrayList<>();
    /** Per-capture overrides (manual highlights, header toggles, mask/pretty); null = none. */
    public Overrides overrides;
    /** Multi-row highlight style for this capture (null = profile). */
    public Shapes.Style style;

    public static Opts from(Settings s) {
        Opts o = new Opts();
        o.mode = s.mode; o.format = s.format; o.theme = s.theme;
        o.style = s.hlStyle; o.clipboard = s.clipboard; o.save = s.save; o.obsidian = s.saveToObsidian; o.highlightSelection = s.highlightSelection;
        return o;
    }
}
