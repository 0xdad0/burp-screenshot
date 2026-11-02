package shot.core;

/** Pane geometry: widths, gap and the automatic stacked fallback when side by side would be too wide. */
public record Plan(boolean side, int[] widths, int gap, int imageWidth, boolean fellBack) {

    /**
     * @param panes number of panes actually rendered (1 or 2)
     * Side by side uses 2*width in total, split by sideRatio (request share); the image is that plus the gap. If the
     * image would exceed maxTotalWidth (when > 0) the plan falls back to stacked panes of the normal width.
     */
    public static Plan of(Settings s, int panes, Settings.Mode mode) { return of(s, s.width, panes, mode); }

    /** Same with an explicit per-message width (a per-capture override); the fallback check uses the resulting total width. */
    public static Plan of(Settings s, int width, int panes, Settings.Mode mode) {
        if (mode == Settings.Mode.SIDE && panes == 2) {
            int total = 2 * width, a = Math.min(total - 100, Math.max(100, total * s.sideRatio / 100)), gap = Math.max(0, s.sideGap);
            int w = total + gap;
            if (s.maxTotalWidth <= 0 || w <= s.maxTotalWidth) return new Plan(true, new int[]{a, total - a}, gap, w, false);
            return new Plan(false, new int[]{width, width}, 0, width, true);
        }
        int[] ws = new int[panes];
        java.util.Arrays.fill(ws, width);
        return new Plan(false, ws, 0, width, false);
    }
}
