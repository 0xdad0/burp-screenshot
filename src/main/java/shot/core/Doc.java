package shot.core;

import java.util.ArrayList;
import java.util.List;

/** A prepared HTTP message: logical lines (headers already filtered) plus highlight spans per line. */
public final class Doc {
    public enum Kind { START, HEADER, BODY, NOTE }

    /** Highlight span in line-local character offsets. rgb -1 = default colour, width 0 = default width. */
    public record Span(int start, int end, int rgb, int width) {}

    public static final class Line {
        public String text;
        public final Kind kind;
        /** For HEADER lines: index of the ':' (end of name), else -1. */
        public final int nameEnd;
        public final List<Span> spans = new ArrayList<>();
        /** Optional JsonFmt style per char (JSON bodies only). */
        public byte[] styles;
        /** Optional raw-message byte offset per displayed char, -1 where unknown (only built when a selection is mapped). */
        public int[] map;

        public Line(String text, Kind kind, int nameEnd) {
            this.text = text; this.kind = kind; this.nameEnd = nameEnd;
        }
    }

    public final boolean request;
    public final List<Line> lines = new ArrayList<>();
    /** Set when an editor selection could not be mapped and the literal fallback was used. */
    public String selectionNote;

    public Doc(boolean request) { this.request = request; }
}
