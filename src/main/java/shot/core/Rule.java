package shot.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * One highlight rule. color is "#RRGGBB" or empty (use default); width 0 means default. When literal is true the
 * regex field holds plain text that is matched verbatim (escaped for you). Matching is always case-insensitive.
 */
public record Rule(boolean enabled, String name, Target target, Scope scope, String regex, boolean literal, String color, int width) {
    public enum Target { REQUEST, RESPONSE, BOTH }
    public enum Scope { LINE, NAME, VALUE, BODY, ANY }

    public Rule(boolean enabled, Target target, Scope scope, String regex, String color, int width) {
        this(enabled, "", target, scope, regex, false, color, width);
    }

    /** Throws PatternSyntaxException for an invalid regex. */
    public Pattern pattern() {
        return Pattern.compile(literal ? Pattern.quote(regex) : regex, Pattern.CASE_INSENSITIVE);
    }

    /** Human readable regex error, or null when the rule compiles. */
    public String error() {
        try {
            pattern();
            return null;
        } catch (PatternSyntaxException e) {
            return e.getDescription() + (e.getIndex() >= 0 ? " (near index " + e.getIndex() + ")" : "");
        }
    }

    /** Name if set, else a shortened regex. */
    public String label() {
        if (name != null && !name.isBlank()) return name;
        return regex.length() > 40 ? regex.substring(0, 37) + "..." : regex;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", enabled);
        m.put("name", name);
        m.put("target", target.name());
        m.put("scope", scope.name());
        m.put("regex", regex);
        m.put("literal", literal);
        m.put("color", color);
        m.put("width", width);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static Rule fromMap(Object o) {
        Map<String, Object> m = (Map<String, Object>) o;
        return new Rule(!Boolean.FALSE.equals(m.get("enabled")),
                m.get("name") instanceof String n ? n : "",
                Settings.en(Target.class, m.get("target"), Target.BOTH),
                Settings.en(Scope.class, m.get("scope"), Scope.ANY),
                String.valueOf(m.getOrDefault("regex", "")),
                Boolean.TRUE.equals(m.get("literal")),
                String.valueOf(m.getOrDefault("color", "")),
                m.get("width") instanceof Number n ? n.intValue() : 0);
    }
}
