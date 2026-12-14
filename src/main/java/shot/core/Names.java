package shot.core;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/** Filename / caption templates: {date} {time} {host} {method} {path}. */
public final class Names {
    private Names() {}

    public static Map<String, String> ctx(LocalDateTime t, String host, String method, String path) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("date", t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")));
        m.put("time", t.format(DateTimeFormatter.ofPattern("HHmmss")));
        m.put("timestamp", t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        m.put("host", host == null ? "" : host);
        m.put("method", method == null ? "" : method);
        String p = path == null ? "" : path;
        int q = p.indexOf('?');
        m.put("path", q >= 0 ? p.substring(0, q) : p);
        return m;
    }

    /** Substitutes known placeholders; unknown ones are left as typed. */
    public static String fill(String tpl, Map<String, String> ctx) {
        String r = tpl;
        for (Map.Entry<String, String> e : ctx.entrySet()) r = r.replace("{" + e.getKey() + "}", e.getValue());
        return r;
    }

    /** Safe file name stem (no extension). */
    public static String fileStem(String tpl, Map<String, String> ctx) {
        Map<String, String> safe = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : ctx.entrySet()) safe.put(e.getKey(), sanitize(e.getValue(), 60));
        String s = sanitize(fill(tpl, safe), 150);
        return s.isEmpty() ? "screenshot" : s;
    }

    static String sanitize(String v, int max) {
        String s = v.replaceAll("[^A-Za-z0-9._-]+", "_").replaceAll("_{2,}", "_").replaceAll("^[_.]+|[_.]+$", "");
        return s.length() > max ? s.substring(0, max) : s;
    }
}
