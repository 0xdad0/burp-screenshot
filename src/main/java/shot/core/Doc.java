package shot.core;

import java.util.ArrayList;
import java.util.List;

/** A prepared HTTP message: logical lines (headers already filtered) plus highlight spans per line. */
public final class Doc {
    public enum Kind { START, HEADER, BODY, NOTE }

    /** Highlight span in line-local character offsets. rgb -1 = default colour, width 0 = default width. */
    public record Span(int start, int end, int rgb, int width, int rule, int gid) {
        /** rule = index of the originating rule in Settings.rules, -1 (selection, fallback) or -2 (manual).
         *  gid >= 0 groups pieces of one logical highlight on several lines; -1 = standalone (Layout groups its wrapped pieces). */
        public Span(int start, int end, int rgb, int width, int rule) { this(start, end, rgb, width, rule, -1); }
        public Span(int start, int end, int rgb, int width) { this(start, end, rgb, width, -1, -1); }
    }

    /** A header line dropped before rendering; before = index in lines where it was. */
    public record Removed(int before, String text, String reason, int idx, boolean manual) {
        public Removed(int before, String text, String reason) { this(before, text, reason, -1, false); }
    }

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
        /** Raw head line index for start/header lines (0 = start line), else -1; stable across header toggles. */
        public int hdr = -1;
        /** Set when the profile would remove this header but the user restored it for this capture. */
        public String restoredBy;

        public Line(String text, Kind kind, int nameEnd) {
            this.text = text; this.kind = kind; this.nameEnd = nameEnd;
        }
    }

    public final boolean request;
    public final List<Line> lines = new ArrayList<>();
    public final List<Removed> removed = new ArrayList<>();
    /** Set when an editor selection could not be mapped and the literal fallback was used. */
    public String selectionNote;
    /** Rules or masks skipped for this message (for example a regex that ran out of its time budget). */
    public final List<String> warnings = new ArrayList<>();
    /** Manual highlights of this side after re-anchoring (line -1 = not currently displayed). */
    public List<Manual> manual = new ArrayList<>();

    public Doc(boolean request) { this.request = request; }
}
