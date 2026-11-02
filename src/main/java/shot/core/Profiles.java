package shot.core;

import java.util.*;

/** Named settings profiles plus the active one. JSON: {"active":"Default","profiles":{"Default":{...}}}. */
public final class Profiles {
    public static final String DEFAULT = "Default";
    private final LinkedHashMap<String, Settings> map = new LinkedHashMap<>();
    private String active = DEFAULT;

    public Profiles() { map.put(DEFAULT, new Settings()); }

    public List<String> names() { return new ArrayList<>(map.keySet()); }
    public String activeName() { return active; }
    public Settings active() { return map.get(active); }
    public Settings get(String name) { return map.getOrDefault(name, active()); }
    public boolean has(String name) { return map.containsKey(name); }

    public void setActive(String name) { if (map.containsKey(name)) active = name; }
    public void put(String name, Settings s) { map.put(name, s); }

    public String uniqueName(String base) {
        String b = base == null || base.isBlank() ? "Profile" : base.strip(), n = b;
        for (int i = 2; map.containsKey(n); i++) n = b + " " + i;
        return n;
    }

    /** Adds a profile (name made unique) and returns the final name. */
    public String add(String name, Settings s) {
        String n = uniqueName(name);
        map.put(n, s);
        return n;
    }

    public String duplicate(String name) { return add(name + " copy", get(name).copy()); }

    /** Returns false if newName is blank or taken. Keeps order. */
    public boolean rename(String oldName, String newName) {
        String n = newName == null ? "" : newName.strip();
        if (n.isEmpty() || (map.containsKey(n) && !n.equals(oldName)) || !map.containsKey(oldName)) return false;
        LinkedHashMap<String, Settings> copy = new LinkedHashMap<>();
        for (var e : map.entrySet()) copy.put(e.getKey().equals(oldName) ? n : e.getKey(), e.getValue());
        map.clear();
        map.putAll(copy);
        if (active.equals(oldName)) active = n;
        return true;
    }

    /** Returns false if it is the last profile. */
    public boolean delete(String name) {
        if (map.size() <= 1 || !map.containsKey(name)) return false;
        map.remove(name);
        if (active.equals(name)) active = map.keySet().iterator().next();
        return true;
    }

    public String toJson() {
        Map<String, Object> ps = new LinkedHashMap<>();
        for (var e : map.entrySet()) ps.put(e.getKey(), e.getValue().toMap());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("active", active);
        root.put("profiles", ps);
        return Json.write(root);
    }

    @SuppressWarnings("unchecked")
    public static Profiles fromJson(String json) {
        Map<String, Object> root = (Map<String, Object>) Json.parse(json);
        Profiles p = new Profiles();
        p.map.clear();
        if (root.get("profiles") instanceof Map<?, ?> ps) {
            for (var e : ((Map<String, Object>) ps).entrySet()) {
                if (e.getValue() instanceof Map<?, ?> m) p.map.put(e.getKey(), Settings.fromMap((Map<String, Object>) m));
            }
        }
        if (p.map.isEmpty()) p.map.put(DEFAULT, new Settings());
        p.active = root.get("active") instanceof String a && p.map.containsKey(a) ? a : p.map.keySet().iterator().next();
        return p;
    }

    /**
     * Startup loading: the profiles JSON if present, else the legacy single-settings JSON becomes the "Default"
     * profile, else factory defaults. Unreadable input falls back to the next source.
     */
    public static Profiles load(String profilesJson, String legacyJson) {
        if (profilesJson != null) {
            try { return fromJson(profilesJson); } catch (RuntimeException ignored) { }
        }
        Profiles p = new Profiles();
        if (legacyJson != null) {
            try { p.map.put(DEFAULT, Settings.fromJson(legacyJson)); } catch (RuntimeException ignored) { }
        }
        return p;
    }
}
