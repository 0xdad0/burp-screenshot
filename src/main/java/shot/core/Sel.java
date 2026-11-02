package shot.core;

import java.util.List;

/**
 * Editor selection: byte range [start,end) in the raw message of the given side. fallback holds literal
 * per-line rules used when the range cannot be mapped to the displayed text.
 */
public record Sel(boolean request, int start, int end, List<Rule> fallback) {}
