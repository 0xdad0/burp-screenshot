package shot.core;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Delivers a rendered image to a file and/or the clipboard, and puts text on the clipboard. Returns a status line. */
public final class Output {
    private Output() {}

    public static String deliver(BufferedImage img, Settings s, Opts o, Map<String, String> ctx) throws IOException {
        List<String> msg = new ArrayList<>();
        Path saved = null;
        if (o.save) {
            byte[] data = ShotRenderer.encode(img, o.format, 0.98f, 96 * Math.max(1, o.appliedScale));
            saved = writeUnique(Path.of(s.outputDir), Names.fileStem(s.filenameTemplate, ctx), "." + o.format.ext(), data);
            msg.add("saved " + saved);
        }
        if (o.clipboard && s.embedClipboard && saved != null) {
            msg.add(copyText(embed(saved, s, ctx)));
            s.figureCounter++; // callers persist the profile
        } else if (o.clipboard) {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new Transferable() {
                    public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[]{DataFlavor.imageFlavor}; }
                    public boolean isDataFlavorSupported(DataFlavor f) { return DataFlavor.imageFlavor.equals(f); }
                    public Object getTransferData(DataFlavor f) { return img; }
                }, null);
                msg.add("image copied to clipboard");
            } catch (java.awt.HeadlessException | IllegalStateException e) {
                msg.add("clipboard unavailable");
            }
        }
        return msg.isEmpty() ? "rendered (no output selected)" : String.join(", ", msg);
    }

    /** Notes embed for a saved image: an Obsidian wikilink (resolved by file name) and the caption, {n} = figure counter. */
    public static String embed(Path file, Settings s, Map<String, String> ctx) {
        Map<String, String> c = new java.util.LinkedHashMap<>(ctx);
        c.put("n", Integer.toString(s.figureCounter));
        return "![[" + file.getFileName() + "]]\n\n" + Names.fill(s.embedCaption, c);
    }

    /** Copies text to the clipboard; returns a status line. */
    public static String copyText(String text) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            return "text copied to clipboard (" + text.length() + " chars)";
        } catch (java.awt.HeadlessException | IllegalStateException e) {
            return "clipboard unavailable";
        }
    }

    /** Writes dir/stem+ext, or dir/stem-1+ext etc. if taken. Returns the path written. */
    public static Path writeUnique(Path dir, String stem, String ext, byte[] data) throws IOException {
        Files.createDirectories(dir);
        Path f = dir.resolve(stem + ext);
        for (int i = 1; Files.exists(f); i++) f = dir.resolve(stem + "-" + i + ext);
        Files.write(f, data);
        return f;
    }
}
