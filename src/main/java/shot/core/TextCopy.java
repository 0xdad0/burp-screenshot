package shot.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text form of a request/response for pasting into notes. Built on Prep/Doc, so it matches the screenshot: header removal,
 * masking, JSON pretty-print, decoded bodies, binary placeholder (or the plain message when processing is switched off).
 */
public final class TextCopy {
    private TextCopy() {}

    public enum Format {
        MARKDOWN("Markdown (fenced http blocks)"), RAW("Raw");
        private final String label;
        Format(String l) { label = l; }
        @Override public String toString() { return label; }
    }

    public enum Which { REQUEST, RESPONSE, BOTH }

    public static final String SEPARATOR = "\n\n---\n\n";
    private static final Pattern TICKS = Pattern.compile("`+");

    /** A code fence longer than any backtick run in the text (at least 3). */
    public static String fence(String text) {
        int max = 2;
        Matcher m = TICKS.matcher(text);
        while (m.find()) max = Math.max(max, m.end() - m.start());
        return "`".repeat(max + 1);
    }

    /**
     * Text of one message. ov (nullable) carries the per-capture header toggles, mask and pretty switches of the editor
     * window. With s.textProcess off nothing is removed, masked or re-indented (bodies are still decoded).
     */
    public static String message(byte[] raw, boolean request, Settings s, Overrides ov, List<String> shared) {
        Settings use = s;
        Prep.Ctx ctx = new Prep.Ctx(shared, null, null, ov);
        if (!s.textProcess) {
            use = s.copy();
            use.removeHeaders = new ArrayList<>();
            use.maskEnabled = false;
            use.prettyJson = false;
            use.colorJson = false;
            ctx = null;
        }
        Doc d = Prep.prepare(raw, request, use, ctx);
        Prep.collapse(d);
        StringBuilder sb = new StringBuilder();
        int body = 0;
        for (Doc.Line l : d.lines) {
            if (l.kind == Doc.Kind.BODY && s.textTruncate && s.maxBodyLines > 0 && ++body > s.maxBodyLines) {
                sb.append(Prep.TRUNC_MARKER).append('\n');
                break;
            }
            sb.append(l.text).append('\n');
        }
        return sb.toString().stripTrailing();
    }

    /** One message as a block: a fenced http block (optional heading) or the plain text. Ends with a newline. */
    public static String block(Settings s, boolean request, String text) {
        if (s.textFormat == Format.RAW) return text + "\n";
        String f = fence(text);
        String heading = s.textHeadings ? "## " + (request ? s.requestLabel : s.responseLabel) + "\n\n" : "";
        return heading + f + "http\n" + text + "\n" + f + "\n";
    }

    /** The requested part(s) of one row; a missing message is skipped. */
    public static String one(Settings s, byte[] req, byte[] res, Which w, Overrides ov, List<String> shared) {
        List<String> parts = new ArrayList<>();
        if (w != Which.RESPONSE && req != null && req.length > 0) parts.add(block(s, true, message(req, true, s, ov, shared)));
        if (w != Which.REQUEST && res != null && res.length > 0) parts.add(block(s, false, message(res, false, s, ov, shared)));
        return String.join("\n", parts);
    }

    /** Rows joined with a separator line. */
    public static String many(List<String> rows) { return String.join(SEPARATOR, rows); }
}
