package shot.core;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Delivers a rendered image: file, Obsidian attachments (+ note embed) and/or clipboard. Returns a status line.
 * Increments s.figNext when an embed with caption was appended; the caller should persist the settings afterwards.
 */
public final class Output {
    private Output() {}

    public static String deliver(BufferedImage img, Settings s, Opts o, Map<String, String> ctx) throws IOException {
        List<String> msg = new ArrayList<>();
        byte[] data = o.save || o.obsidian ? ShotRenderer.encode(img, o.format, 0.95f) : null;
        String stem = Names.fileStem(s.filenameTemplate, ctx), ext = "." + o.format.ext();
        if (o.save) msg.add("saved " + writeUnique(Path.of(s.outputDir), stem, ext, data));
        if (o.obsidian) {
            if (s.obsidianAttachmentsFolder == null || s.obsidianAttachmentsFolder.isBlank())
                throw new IOException("Save to Obsidian is on but the attachments folder is not set");
            Path f = writeUnique(Path.of(s.obsidianAttachmentsFolder.trim()), stem, ext, data);
            msg.add("saved to Obsidian attachments " + f);
            if (s.obsidianNote != null && !s.obsidianNote.isBlank()) {
                String caption = Obsidian.caption(s.captionTemplate, ctx, s.figNext);
                Obsidian.appendToNote(Path.of(s.obsidianNote.trim()), Obsidian.embed(f.getFileName().toString(), caption));
                msg.add("appended embed to " + s.obsidianNote + (caption.isEmpty() ? "" : " (" + caption + ")"));
                s.figNext++;
            }
        }
        if (o.clipboard) {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new Transferable() {
                    public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[]{DataFlavor.imageFlavor}; }
                    public boolean isDataFlavorSupported(DataFlavor f) { return DataFlavor.imageFlavor.equals(f); }
                    public Object getTransferData(DataFlavor f) { return img; }
                }, null);
                msg.add("copied to clipboard");
            } catch (java.awt.HeadlessException | IllegalStateException e) {
                msg.add("clipboard unavailable");
            }
        }
        return msg.isEmpty() ? "rendered (no output selected)" : String.join(", ", msg);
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
