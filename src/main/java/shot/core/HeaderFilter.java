package shot.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Header removal list. Entry syntax: "re:&lt;regex&gt;" for a regex, otherwise a plain header name
 * where '*' is a wildcard (Sec-Fetch-*). Always case-insensitive, whole-name match.
 */
public final class HeaderFilter {
    private HeaderFilter() {}

    /** Throws PatternSyntaxException for a bad regex entry. */
    public static Pattern pattern(String entry) {
        String e = entry.trim();
        if (e.regionMatches(true, 0, "re:", 0, 3)) return Pattern.compile(e.substring(3).trim(), Pattern.CASE_INSENSITIVE);
        StringJoiner j = new StringJoiner(".*");
        for (String part : e.split("\\*", -1)) j.add(Pattern.quote(part));
        return Pattern.compile(j.toString(), Pattern.CASE_INSENSITIVE);
    }

    /** Returns a predicate "header name should be removed". Invalid entries are ignored. */
    public static Predicate<String> compile(List<String> entries) {
        List<Pattern> ps = new ArrayList<>();
        for (String e : entries) {
            if (e.isBlank() || e.trim().startsWith("#")) continue;
            try { ps.add(pattern(e)); } catch (RuntimeException ignored) { }
        }
        return name -> {
            String n = name.trim();
            for (Pattern p : ps) if (p.matcher(n).matches()) return true;
            return false;
        };
    }

    /** A removal entry with a label saying where it came from (for the tester). */
    public record Named(Pattern pattern, String label) {}

    /** Compiles entries (glob-only for the shared file); invalid entries and comments are skipped. */
    public static List<Named> named(List<String> entries, String origin, boolean globOnly) {
        List<Named> out = new ArrayList<>();
        for (String e : entries) {
            if (e.isBlank() || (!globOnly && e.trim().startsWith("#"))) continue;
            try {
                Pattern p;
                if (globOnly) {
                    StringJoiner j = new StringJoiner(".*");
                    for (String part : e.trim().split("\\*", -1)) j.add(Pattern.quote(part));
                    p = Pattern.compile(j.toString(), Pattern.CASE_INSENSITIVE);
                } else p = pattern(e);
                out.add(new Named(p, origin + ": " + e.trim()));
            } catch (RuntimeException ignored) { }
        }
        return out;
    }

    /** Label of the first matching entry, or null if the header name is not removed. */
    public static String why(List<Named> entries, String headerName) {
        String n = headerName.trim();
        for (Named e : entries) if (e.pattern().matcher(n).matches()) return e.label();
        return null;
    }

    /** Glob-only predicate (case-insensitive, '*' wildcard) for the shared headers file. */
    public static Predicate<String> globs(List<String> names) {
        List<Pattern> ps = new ArrayList<>();
        for (String n : names) {
            StringJoiner j = new StringJoiner(".*");
            for (String part : n.trim().split("\\*", -1)) j.add(Pattern.quote(part));
            ps.add(Pattern.compile(j.toString(), Pattern.CASE_INSENSITIVE));
        }
        return name -> {
            for (Pattern p : ps) if (p.matcher(name.trim()).matches()) return true;
            return false;
        };
    }

    /**
     * Reads {"headers": ["Cookie", "Sec-Fetch-*"]}. Called for every screenshot (no caching). A blank path gives an
     * empty list; a missing or invalid file adds a warning to warnings and gives an empty list.
     */
    public static List<String> readShared(String path, List<String> warnings) {
        List<String> out = new ArrayList<>();
        if (path == null || path.isBlank()) return out;
        try {
            Object root = Json.parse(Files.readString(Path.of(path.trim()), StandardCharsets.UTF_8));
            if (!(root instanceof Map<?, ?> m) || !(m.get("headers") instanceof List<?> l)) throw new IllegalArgumentException("expected {\"headers\": [...]}");
            for (Object o : l) if (o instanceof String h && !h.isBlank()) out.add(h.trim());
        } catch (Exception e) {
            warnings.add("sharedHeadersFile ignored (" + path + "): " + e);
            out.clear();
        }
        return out;
    }

    /** Creates the sample file if absent. Returns true when it was created. */
    public static boolean createSample(String path) throws java.io.IOException {
        Path p = Path.of(path.trim());
        if (Files.exists(p)) return false;
        if (p.toAbsolutePath().getParent() != null) Files.createDirectories(p.toAbsolutePath().getParent());
        Files.writeString(p, "{\n  \"headers\": [\"Cookie\", \"Authorization\", \"Sec-Fetch-*\"]\n}\n", StandardCharsets.UTF_8);
        return true;
    }
}
