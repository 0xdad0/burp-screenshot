package shot.burp;

import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** DocumentListener that runs one callback for every change. */
final class SimpleDoc implements DocumentListener {
    private final Runnable r;

    SimpleDoc(Runnable r) { this.r = r; }

    @Override public void insertUpdate(DocumentEvent e) { r.run(); }
    @Override public void removeUpdate(DocumentEvent e) { r.run(); }
    @Override public void changedUpdate(DocumentEvent e) { r.run(); }
}
