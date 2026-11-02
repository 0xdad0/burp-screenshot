package shot.core;

/** Ready-made highlight rules for the "Quick add" menu. Each returns an ordinary, editable Rule. */
public final class RulePresets {
    private RulePresets() {}

    /** Escapes regex metacharacters so the text matches verbatim. */
    public static String escape(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if ("\\.[]{}()*+-?^$|".indexOf(c) >= 0) sb.append('\\');
            sb.append(c);
        }
        return sb.toString();
    }

    private static Rule rule(String name, Rule.Target t, Rule.Scope s, String rx, boolean literal) {
        return new Rule(true, name, t, s, rx, literal, "", 0);
    }

    /** The value part of the header line "Name: value". */
    public static Rule headerValue(String header) {
        return rule("Header value: " + header, Rule.Target.BOTH, Rule.Scope.LINE, "(?<=^" + escape(header.trim()) + ":[ \\t]{0,3})\\S.*", false);
    }

    /** The whole header line "Name: value". */
    public static Rule headerLine(String header) {
        return rule("Header line: " + header, Rule.Target.BOTH, Rule.Scope.LINE, "^" + escape(header.trim()) + ":.*", false);
    }

    /** Value of a cookie in Cookie / Set-Cookie header lines. */
    public static Rule cookieValue(String cookie) {
        return rule("Cookie value: " + cookie, Rule.Target.BOTH, Rule.Scope.LINE, "(?<=\\b" + escape(cookie.trim()) + "=)[^;\\s]+", false);
    }

    /** Value of a JSON key (string, number or literal), also in pretty-printed bodies. */
    public static Rule jsonField(String key) {
        return rule("JSON field: " + key, Rule.Target.BOTH, Rule.Scope.BODY,
                "(?<=\"" + escape(key.trim()) + "\"\\s{0,3}:\\s{0,3})(?:\"(?:[^\"\\\\]|\\\\.)*\"|[^,}\\]\\s]+)", false);
    }

    /** Value of a query string or form-encoded parameter. */
    public static Rule parameter(String name) {
        String n = escape(name.trim());
        return rule("Parameter: " + name, Rule.Target.REQUEST, Rule.Scope.ANY, "(?:(?<=[?&]" + n + "=)|(?<=^" + n + "=))[^&\\s\"]+", false);
    }

    public static Rule bearerOrJwt() {
        return rule("Bearer / JWT token", Rule.Target.BOTH, Rule.Scope.ANY,
                "Bearer\\s+[A-Za-z0-9._~+/=-]+|eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*", false);
    }

    /** Request target without the query string, from the request line. */
    public static Rule urlPath() {
        return rule("URL path", Rule.Target.REQUEST, Rule.Scope.LINE, "(?<=^[A-Z]{3,10} )[^?\\s]+", false);
    }

    public static Rule statusLine() {
        return rule("Status line", Rule.Target.RESPONSE, Rule.Scope.LINE, "^HTTP/\\S+ \\d{3}.*", false);
    }

    /** Plain text, matched verbatim (literal toggle on, no escaping needed). */
    public static Rule literalText(String text) {
        return rule("Text: " + text, Rule.Target.BOTH, Rule.Scope.ANY, text, true);
    }
}
