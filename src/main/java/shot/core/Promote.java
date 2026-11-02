package shot.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Suggests a highlight rule for a selection on one displayed line ("Save as rule..."). */
public final class Promote {
    private Promote() {}

    public record Suggestion(Rule rule, String why) {}

    private static final Pattern JSON_KV = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\"|[^,}\\]\\s]+)");
    private static final Pattern PARAM_BEFORE = Pattern.compile("(?:^|[?&])([A-Za-z0-9_.%\\[\\]-]+)=$");
    private static final Pattern COOKIE_PAIR = Pattern.compile("([^=;\\s]+)=([^;]*)");

    private static Rule side(Rule r, boolean request) {
        return new Rule(r.enabled(), r.name(), request ? Rule.Target.REQUEST : Rule.Target.RESPONSE, r.scope(), r.regex(), r.literal(), r.color(), r.width());
    }

    private static Suggestion lit(String sel, boolean request, String why) {
        return new Suggestion(side(RulePresets.literalText(sel), request), why);
    }

    /**
     * @param text the displayed line text; kind/nameEnd as in Doc.Line; [start,end) the selected columns.
     * Header value (whole value selected) gives a header-value rule, a whole cookie value a cookie rule, a whole JSON value a
     * JSON field rule, a whole parameter value a parameter rule; everything else is a literal text rule.
     */
    public static Suggestion suggest(String text, Doc.Kind kind, int nameEnd, boolean request, int start, int end) {
        int s = Math.max(0, start), e = Math.min(text.length(), end);
        if (s >= e) return lit("", request, "empty selection");
        String sel = text.substring(s, e);
        String trimmed = sel.strip();
        int ts = s + (sel.length() - sel.stripLeading().length()), te = ts + trimmed.length();
        if (kind == Doc.Kind.HEADER && nameEnd > 0 && ts > nameEnd) {
            String name = text.substring(0, nameEnd).trim();
            if (name.equalsIgnoreCase("Cookie") || name.equalsIgnoreCase("Set-Cookie")) {
                Matcher m = COOKIE_PAIR.matcher(text);
                m.region(nameEnd + 1, text.length());
                while (m.find()) {
                    if (m.start(2) == ts && m.end(2) == te) return new Suggestion(side(RulePresets.cookieValue(m.group(1)), request), "value of cookie " + m.group(1));
                }
            }
            int vs = nameEnd + 1;
            while (vs < text.length() && text.charAt(vs) == ' ') vs++;
            int ve = text.stripTrailing().length();
            if (ts == vs && te == ve) return new Suggestion(side(RulePresets.headerValue(name), request), "whole value of header " + name);
        }
        if (kind == Doc.Kind.BODY) {
            Matcher m = JSON_KV.matcher(text);
            while (m.find()) {
                boolean quoted = m.group(2).startsWith("\"");
                boolean whole = ts == m.start(2) && te == m.end(2);
                boolean inner = quoted && ts == m.start(2) + 1 && te == m.end(2) - 1;
                if (whole || inner) return new Suggestion(side(RulePresets.jsonField(unescape(m.group(1))), request), "value of JSON field " + m.group(1));
            }
        }
        if (kind == Doc.Kind.BODY || kind == Doc.Kind.START) {
            Matcher m = PARAM_BEFORE.matcher(text.substring(0, ts));
            if (m.find() && trimmed.indexOf('&') < 0 && !trimmed.contains(" ")) {
                return new Suggestion(side(RulePresets.parameter(m.group(1)), request), "value of parameter " + m.group(1));
            }
        }
        return lit(sel, request, "literal text");
    }

    private static String unescape(String s) { return s.replace("\\\"", "\"").replace("\\\\", "\\"); }
}
