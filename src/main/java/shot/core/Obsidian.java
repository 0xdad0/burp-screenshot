package shot.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** Obsidian embed: image line, optional figure caption with {fig} counter, note appending. */
public final class Obsidian {
    private Obsidian() {}

    /** Caption from the template ({fig} plus the usual file name placeholders); empty if the template is blank. */
    public static String caption(String template, Map<String, String> ctx, int fig) {
        if (template == null || template.isBlank()) return "";
        Map<String, String> m = new LinkedHashMap<>(ctx);
        m.put("fig", Integer.toString(fig));
        return Names.fill(template, m);
    }

    /** "![[file]]" line, followed by the caption line when there is one. Always ends with a newline. */
    public static String embed(String fileName, String caption) {
        return "![[" + fileName + "]]\n" + (caption == null || caption.isBlank() ? "" : caption + "\n");
    }

    /** Appends the block, separated from existing content by a blank line; creates the note (and parents) if absent. */
    public static void appendToNote(Path note, String block) throws IOException {
        Path abs = note.toAbsolutePath();
        if (abs.getParent() != null) Files.createDirectories(abs.getParent());
        String sep = "";
        if (Files.exists(abs)) {
            String cur = Files.readString(abs, StandardCharsets.UTF_8);
            if (!cur.isEmpty()) sep = cur.endsWith("\n\n") ? "" : cur.endsWith("\n") ? "\n" : "\n\n";
        }
        Files.writeString(abs, sep + block, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
