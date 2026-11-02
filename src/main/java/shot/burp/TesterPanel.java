package shot.burp;

import shot.core.*;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Collapsible regex tester: editable sample request/response, a diff-style view (kept / removed headers with the removing
 * entry, highlight spans in rule colours, masked spans), a legend with match counts, and the real rendered image.
 * Uses the unsaved form values and refreshes with a debounce.
 */
final class TesterPanel extends JPanel {
    private static final Color REMOVED = new Color(0xE5484D);
    private static final int MAX_ROWS = 220;

    private final Supplier<Settings> settings;
    private final Consumer<int[]> countsOut;
    private final Supplier<byte[][]> last;

    private final JTextArea reqArea = new JTextArea(9, 40), resArea = new JTextArea(9, 40);
    private final JButton loadLast = new JButton("Load from last captured message");
    private final JTextPane diff = new JTextPane(), legend = new JTextPane();
    private final JLabel info = new JLabel(" ");
    private final ImagePanel image = new ImagePanel();
    private final JComboBox<String> zoom = new JComboBox<>(new String[]{"Fit width", "100%", "50%"});
    private final JPanel body = new JPanel(new BorderLayout(0, 6));
    private final javax.swing.Timer debounce = new javax.swing.Timer(350, e -> refresh());

    TesterPanel(Supplier<Settings> settings, Consumer<int[]> countsOut, Supplier<byte[][]> last) {
        super(new BorderLayout());
        this.settings = settings;
        this.countsOut = countsOut;
        this.last = last;
        debounce.setRepeats(false);

        JToggleButton head = new JToggleButton("▸  Regex tester and live preview (uses the unsaved form values)");
        head.setHorizontalAlignment(SwingConstants.LEFT);
        head.setFocusPainted(false);
        head.addActionListener(e -> {
            body.setVisible(head.isSelected());
            head.setText((head.isSelected() ? "▾" : "▸") + "  Regex tester and live preview (uses the unsaved form values)");
            if (head.isSelected()) refresh();
            revalidate();
        });
        add(head, BorderLayout.NORTH);

        resetSample();
        for (JTextArea a : new JTextArea[]{reqArea, resArea}) {
            a.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            a.setLineWrap(false);
            a.getDocument().addDocumentListener(new SimpleDoc(this::schedule));
        }
        JPanel samples = new JPanel(new GridLayout(1, 2, 8, 0));
        samples.add(titled("Sample request", reqArea));
        samples.add(titled("Sample response", resArea));
        JButton paste = new JButton("Paste from clipboard"), reset = new JButton("Reset sample");
        loadLast.addActionListener(e -> loadLast());
        paste.addActionListener(e -> paste());
        reset.addActionListener(e -> resetSample());
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        btns.add(loadLast); btns.add(paste); btns.add(reset);
        JLabel hint = new JLabel("Paste goes to the response area when the text starts with HTTP/, else to the request area.");
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        btns.add(hint);
        JPanel top = new JPanel(new BorderLayout());
        top.add(samples, BorderLayout.CENTER);
        top.add(btns, BorderLayout.SOUTH);

        diff.setEditable(false);
        legend.setEditable(false);
        legend.setOpaque(false);
        JScrollPane lg = new JScrollPane(legend);
        lg.setPreferredSize(new Dimension(300, 96));
        JPanel diffTab = new JPanel(new BorderLayout(0, 4));
        diffTab.add(lg, BorderLayout.NORTH);
        JScrollPane ds = new JScrollPane(diff);
        ds.setPreferredSize(new Dimension(300, 280));
        diffTab.add(ds, BorderLayout.CENTER);

        zoom.addActionListener(e -> {
            image.zoom = zoom.getSelectedIndex() == 0 ? 0 : zoom.getSelectedIndex() == 1 ? 1.0 : 0.5;
            image.revalidate();
            image.repaint();
        });
        JPanel imgTab = new JPanel(new BorderLayout(0, 4));
        JPanel zp = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        zp.add(new JLabel("Zoom")); zp.add(zoom); zp.add(info);
        imgTab.add(zp, BorderLayout.NORTH);
        JScrollPane is = new JScrollPane(image);
        is.setPreferredSize(new Dimension(300, 360));
        imgTab.add(is, BorderLayout.CENTER);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Headers and highlights", diffTab);
        tabs.addTab("Rendered preview", imgTab);
        body.add(top, BorderLayout.NORTH);
        body.add(tabs, BorderLayout.CENTER);
        body.setBorder(BorderFactory.createEmptyBorder(6, 2, 2, 2));
        body.setVisible(false);
        add(body, BorderLayout.CENTER);
        updateLastState();
    }

    private static JComponent titled(String t, JTextArea a) {
        JScrollPane sp = new JScrollPane(a);
        sp.setBorder(BorderFactory.createTitledBorder(t));
        sp.setPreferredSize(new Dimension(300, 170));
        return sp;
    }

    void schedule() { if (body.isVisible()) debounce.restart(); }

    void updateLastState() {
        byte[][] l = last.get();
        loadLast.setEnabled(l != null);
        loadLast.setToolTipText(l == null ? "Nothing captured yet in this session" : "Use the last message seen by the capture action");
    }

    private void resetSample() {
        reqArea.setText(text(Sample.request()));
        resArea.setText(text(Sample.response()));
        reqArea.setCaretPosition(0);
        resArea.setCaretPosition(0);
    }

    private void loadLast() {
        byte[][] l = last.get();
        if (l == null) return;
        reqArea.setText(text(l[0]));
        resArea.setText(l[1] == null ? "" : text(l[1]));
        reqArea.setCaretPosition(0);
        resArea.setCaretPosition(0);
    }

    private void paste() {
        try {
            String t = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            (t.stripLeading().startsWith("HTTP/") ? resArea : reqArea).setText(t.replace("\r\n", "\n"));
        } catch (Exception e) {
            info.setText("Clipboard has no text");
        }
    }

    private static String text(byte[] b) { return new String(b, StandardCharsets.UTF_8).replace("\r\n", "\n"); }

    private static byte[] bytes(JTextArea a) { return a.getText().replace("\r\n", "\n").replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8); }

    private static Color blend(Color a, Color b, double t) {
        return new Color((int) (a.getRed() * t + b.getRed() * (1 - t)), (int) (a.getGreen() * t + b.getGreen() * (1 - t)),
                (int) (a.getBlue() * t + b.getBlue() * (1 - t)));
    }

    void refresh() {
        if (!body.isVisible()) return;
        updateLastState();
        Settings s = settings.get();
        byte[] req = bytes(reqArea), res = bytes(resArea);
        List<String> notes = new ArrayList<>();
        List<String> shared = HeaderFilter.readShared(s.sharedHeadersFile, notes);
        Tester.Report rq = req.length > 2 ? Tester.analyze(req, true, s, shared) : null;
        Tester.Report rs = res.length > 2 ? Tester.analyze(res, false, s, shared) : null;
        int[] counts = new int[s.rules.size()];
        for (Tester.Report r : new Tester.Report[]{rq, rs}) if (r != null) for (int i = 0; i < counts.length; i++) counts[i] += r.counts()[i];
        countsOut.accept(counts);

        Color fg = orElse(UIManager.getColor("TextPane.foreground"), UIManager.getColor("Label.foreground"));
        Color bg = orElse(UIManager.getColor("TextPane.background"), UIManager.getColor("Panel.background"));
        int def = shot.core.Highlighter.parseColor(s.borderColor, 0xE02020);
        fill(diff, s, rq, rs, fg, bg, def);
        fillLegend(s, counts, fg, def);

        // rendered preview with the real renderer; invalid rules are skipped by it, never fatal
        Opts o = Opts.from(s);
        try {
            String first = new String(req, StandardCharsets.UTF_8).split("\r?\n", 2)[0];
            String[] t = first.split(" ");
            var ctx = Names.ctx(LocalDateTime.now(), "shop.example.com", t.length > 0 ? t[0] : "GET", t.length > 1 ? t[1] : "/");
            ctx.put("elapsed", "85 ms");
            BufferedImage img = ShotRenderer.render(req.length > 2 ? req : null, res.length > 2 ? res : null, s, o, null, null, ctx);
            image.setImage(img);
            notes.addAll(o.notes);
            info.setText(img.getWidth() + " x " + img.getHeight() + " px" + (notes.isEmpty() ? "" : "   |   " + String.join("; ", notes)));
        } catch (Exception e) {
            image.setImage(null);
            info.setText("Preview failed: " + e.getMessage());
        }
    }

    private static Color orElse(Color c, Color d) { return c != null ? c : d != null ? d : Color.GRAY; }

    private void fill(JTextPane pane, Settings s, Tester.Report rq, Tester.Report rs, Color fg, Color bg, int def) {
        pane.setBackground(bg);
        pane.setForeground(fg);
        StyledDocument d = new DefaultStyledDocument();
        try {
            section(d, "REQUEST", rq, s, fg, bg, def);
            section(d, "RESPONSE", rs, s, fg, bg, def);
        } catch (BadLocationException e) {
            // cannot happen: appending only
        }
        pane.setDocument(d);
        pane.setCaretPosition(0);
    }

    private void section(StyledDocument d, String title, Tester.Report r, Settings s, Color fg, Color bg, int def) throws BadLocationException {
        SimpleAttributeSet plain = base(fg, false);
        SimpleAttributeSet bold = base(fg, false);
        StyleConstants.setBold(bold, true);
        d.insertString(d.getLength(), "=== " + title + " ===\n", bold);
        if (r == null) { d.insertString(d.getLength(), "(empty)\n\n", plain); return; }
        int n = 0;
        for (Tester.Row row : r.rows()) {
            if (n++ >= MAX_ROWS) { d.insertString(d.getLength(), "... " + (r.rows().size() - MAX_ROWS) + " more lines\n", plain); break; }
            if (row.removed()) {
                SimpleAttributeSet a = base(REMOVED, false);
                StyleConstants.setStrikeThrough(a, true);
                d.insertString(d.getLength(), "- " + row.text(), a);
                SimpleAttributeSet why = base(REMOVED, false);
                StyleConstants.setItalic(why, true);
                d.insertString(d.getLength(), "    <- removed by " + row.reason() + "\n", why);
                continue;
            }
            d.insertString(d.getLength(), "  ", plain);
            for (Tester.Seg sg : row.segs()) {
                SimpleAttributeSet a = base(fg, false);
                if (sg.masked()) {
                    StyleConstants.setBackground(a, fg);
                } else if (sg.rule() >= 0) {
                    Rule ru = s.rules.get(sg.rule());
                    int rgb = ru.color().isBlank() ? def : shot.core.Highlighter.parseColor(ru.color(), def);
                    StyleConstants.setBackground(a, blend(new Color(rgb), bg, 0.45));
                    StyleConstants.setBold(a, true);
                }
                d.insertString(d.getLength(), sg.text(), a);
            }
            d.insertString(d.getLength(), "\n", plain);
        }
        d.insertString(d.getLength(), "\n", plain);
    }

    private static SimpleAttributeSet base(Color fg, boolean bold) {
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setForeground(a, fg);
        StyleConstants.setFontFamily(a, Font.MONOSPACED);
        StyleConstants.setFontSize(a, 12);
        StyleConstants.setBold(a, bold);
        return a;
    }

    private void fillLegend(Settings s, int[] counts, Color fg, int def) {
        StyledDocument d = new DefaultStyledDocument();
        try {
            SimpleAttributeSet plain = base(fg, false);
            d.insertString(0, "Legend:  ", plain);
            SimpleAttributeSet k = base(fg, false);
            d.insertString(d.getLength(), "kept line   ", k);
            SimpleAttributeSet rm = base(REMOVED, false);
            StyleConstants.setStrikeThrough(rm, true);
            d.insertString(d.getLength(), "removed line", rm);
            d.insertString(d.getLength(), s.maskEnabled ? "   " : "\n", plain);
            if (s.maskEnabled) {
                SimpleAttributeSet m = base(fg, false);
                StyleConstants.setBackground(m, fg);
                d.insertString(d.getLength(), "masked", m);
                d.insertString(d.getLength(), "\n", plain);
            }
            for (int i = 0; i < s.rules.size(); i++) {
                Rule r = s.rules.get(i);
                int rgb = r.color().isBlank() ? def : shot.core.Highlighter.parseColor(r.color(), def);
                SimpleAttributeSet sw = base(new Color(rgb), true);
                d.insertString(d.getLength(), "██ ", sw);
                String err = r.error();
                String line = r.label() + "  [" + r.target() + "/" + r.scope() + "]  "
                        + (!r.enabled() ? "disabled" : err != null ? "INVALID: " + err : counts[i] + (counts[i] == 1 ? " match" : " matches")) + "\n";
                d.insertString(d.getLength(), line, err != null ? base(REMOVED, false) : plain);
            }
            if (s.rules.isEmpty()) d.insertString(d.getLength(), "No highlight rules defined.\n", plain);
        } catch (BadLocationException e) {
            // appending only
        }
        legend.setDocument(d);
        legend.setCaretPosition(0);
    }
}
