package shot.core;

import java.util.ArrayList;
import java.util.List;

/**
 * The text shown in an editor pane: every displayed line prefixed by a 2 char marker, plus the header lines removed by
 * the profile or for this capture (struck through by the UI) so they can be toggled back. Maps pane offsets to
 * (doc line, column) and back.
 */
public final class Display {
    public static final int PREFIX = 2;

    /** docLine -1 for removed rows. hdr = raw head line index for header rows else -1. mark: ' ' kept, '-' removed, '+' restored. */
    public record Row(int docLine, int hdr, String text, boolean removed, char mark, String note) {}

    /** A column range on one displayed line. */
    public record Seg(int docLine, int start, int end) {}

    public final List<Row> rows = new ArrayList<>();
    public final String text;
    private final int[] rowStart;

    private Display(Doc d) {
        int ri = 0;
        for (int i = 0; i <= d.lines.size(); i++) {
            while (ri < d.removed.size() && d.removed.get(ri).before() <= i) {
                Doc.Removed r = d.removed.get(ri++);
                rows.add(new Row(-1, r.idx(), r.text(), true, '-', r.manual() ? "removed for this capture" : "removed by " + r.reason()));
            }
            if (i == d.lines.size()) break;
            Doc.Line l = d.lines.get(i);
            boolean restored = l.restoredBy != null;
            rows.add(new Row(i, l.hdr, l.text, false, restored ? '+' : ' ',
                    restored ? "restored for this capture (was removed by " + l.restoredBy + ")" : null));
        }
        rowStart = new int[rows.size() + 1];
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            rowStart[i] = sb.length();
            sb.append(r.mark()).append(' ').append(r.text());
            if (r.note() != null) sb.append("    <- ").append(r.note());
            sb.append('\n');
        }
        rowStart[rows.size()] = sb.length();
        text = sb.toString();
    }

    public static Display of(Doc d) { return new Display(d); }

    public int rowStart(int row) { return rowStart[row]; }

    /** Row containing the pane offset, or -1. */
    public int rowAt(int off) {
        for (int i = 0; i < rows.size(); i++) if (off >= rowStart[i] && off < rowStart[i + 1]) return i;
        return -1;
    }

    /** Column inside the row text for a pane offset (may be negative inside the prefix or beyond the text). */
    public int col(int row, int off) { return off - rowStart[row] - PREFIX; }

    /** Pane offset of (docLine, col), or -1 if that doc line is not shown. */
    public int paneOffset(int docLine, int col) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).docLine() == docLine) return rowStart[i] + PREFIX + col;
        return -1;
    }

    /** Per-line column ranges of the kept rows covered by the pane selection [s,e); removed rows and markers are skipped. */
    public List<Seg> segments(int s, int e) {
        List<Seg> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.removed() || r.docLine() < 0) continue;
            int ts = rowStart[i] + PREFIX, te = ts + r.text().length();
            int lo = Math.max(s, ts), hi = Math.min(e, te);
            if (lo < hi) out.add(new Seg(r.docLine(), lo - ts, hi - ts));
        }
        return out;
    }
}
