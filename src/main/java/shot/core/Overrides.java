package shot.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Per-capture state of the interactive editor: header toggles, mask/pretty/rules switches and manual highlights. */
public final class Overrides {
    /** raw head line index -> true = removed for this capture, false = kept (restored) for this capture. */
    private final Map<Integer, Boolean> reqHeaders = new LinkedHashMap<>(), resHeaders = new LinkedHashMap<>();
    /** null = follow the profile. */
    public Boolean mask, pretty;
    /** false = ignore the profile highlight rules for this capture (manual ones remain). */
    public boolean applyRules = true;
    /** Ask Prep for source-offset maps even without manual highlights (the editor needs them to create some). */
    public boolean wantMaps;
    public final List<Manual> manual = new ArrayList<>();
    /** Per-side header removal list for this capture (null = the profile list). An entry starting with '!' always shows the header. */
    public List<String> hideReq, hideRes;
    /** Response status line on the response bar for this capture (null = profile). */
    public Boolean status;
    /** Capture time in the bottom caption of the image. */
    public boolean timestamp;

    public List<String> hide(boolean request) { return request ? hideReq : hideRes; }

    public Map<Integer, Boolean> headers(boolean request) { return request ? reqHeaders : resHeaders; }

    public void setRemoved(boolean request, int hdr, boolean removed) { headers(request).put(hdr, removed); }

    public void resetHeaders() {
        reqHeaders.clear();
        resHeaders.clear();
    }
}
