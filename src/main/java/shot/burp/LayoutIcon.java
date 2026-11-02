package shot.burp;

import shot.core.Settings;

import javax.swing.*;
import java.awt.*;

/** Tiny pictogram of a layout mode, drawn with the current look-and-feel foreground (works in dark themes). */
final class LayoutIcon implements Icon {
    private final Settings.Mode mode;

    LayoutIcon(Settings.Mode mode) { this.mode = mode; }

    @Override public int getIconWidth() { return 34; }
    @Override public int getIconHeight() { return 22; }

    @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color fg = c.getForeground() != null ? c.getForeground() : Color.GRAY;
        g.setColor(fg);
        int w = getIconWidth() - 1, h = getIconHeight() - 1;
        switch (mode) {
            case REQUEST, RESPONSE -> {
                g.drawRect(x, y, w, h);
                g.setFont(g.getFont().deriveFont(Font.BOLD, 9f));
                String t = mode == Settings.Mode.REQUEST ? "REQ" : "RES";
                g.drawString(t, x + (w - g.getFontMetrics().stringWidth(t)) / 2, y + h / 2 + 4);
            }
            case SIDE -> {
                g.drawRect(x, y, w / 2 - 2, h);
                g.drawRect(x + w / 2 + 2, y, w / 2 - 2, h);
                g.fillRect(x + 3, y + 4, w / 2 - 8, 2);
                g.fillRect(x + w / 2 + 5, y + 4, w / 2 - 8, 2);
            }
            case STACKED -> {
                g.drawRect(x, y, w, h / 2 - 2);
                g.drawRect(x, y + h / 2 + 2, w, h / 2 - 2);
                g.fillRect(x + 3, y + 3, w - 8, 2);
                g.fillRect(x + 3, y + h / 2 + 5, w - 8, 2);
            }
        }
        g.dispose();
    }
}
