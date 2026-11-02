package shot.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** One highlight rule. color is "#RRGGBB" or empty (use default); width 0 means default. */
public record Rule(boolean enabled, Target target, Scope scope, String regex, String color, int width) {
    public enum Target { REQUEST, RESPONSE, BOTH }
    public enum Scope { LINE, NAME, VALUE, BODY, ANY }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", enabled);
        m.put("target", target.name());
        m.put("scope", scope.name());
        m.put("regex", regex);
        m.put("color", color);
        m.put("width", width);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static Rule fromMap(Object o) {
        Map<String, Object> m = (Map<String, Object>) o;
        return new Rule(!Boolean.FALSE.equals(m.get("enabled")),
                Settings.en(Target.class, m.get("target"), Target.BOTH),
                Settings.en(Scope.class, m.get("scope"), Scope.ANY),
                String.valueOf(m.getOrDefault("regex", "")),
                String.valueOf(m.getOrDefault("color", "")),
                m.get("width") instanceof Number n ? n.intValue() : 0);
    }
}
