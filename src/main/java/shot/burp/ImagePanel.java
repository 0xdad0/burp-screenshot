package shot.burp;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

/** Image shown at fit-width (never upscaled), 100% or 50%, inside a scroll pane. */
final class ImagePanel extends JPanel implements Scrollable {
    BufferedImage img;
    double zoom = 0;

    void setImage(BufferedImage i) { img = i; revalidate(); repaint(); }

    private double scale() {
        if (img == null) return 1;
        if (zoom > 0) return zoom;
        int w = getParent() instanceof JViewport vp ? vp.getWidth() : img.getWidth();
        return w <= 0 ? 1 : Math.min(1.0, (double) w / img.getWidth());
    }

    @Override public Dimension getPreferredSize() {
        return img == null ? new Dimension(200, 60) : new Dimension((int) (img.getWidth() * scale()), (int) (img.getHeight() * scale()));
    }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (img == null) return;
        Graphics2D g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.drawImage(img, 0, 0, (int) (img.getWidth() * scale()), (int) (img.getHeight() * scale()), null);
    }

    @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 120; }
    @Override public boolean getScrollableTracksViewportWidth() { return zoom == 0; }
    @Override public boolean getScrollableTracksViewportHeight() { return false; }
}
