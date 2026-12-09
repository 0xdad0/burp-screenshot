package shot.burp;

import shot.core.*;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * "Edit and capture" window for one message: request/response panes showing exactly what will be rendered, manual
 * highlights (independent of the rules), per-capture header toggles, mask / pretty / rules switches, live preview of the
 * real renderer output, promote-to-rule and output buttons. All state is per capture and not persisted (except rules
 * added through "Save as rule...").
 */
final class EditorWindow extends JDialog {
    private static final Color ERR = new Color(0xE5484D), OK = new Color(0x2E9E5B);

    private final String profile;
    private final Settings s;
    private final byte[] req, res;
    private final Map<String, String> ctx;
    private final Runnable persist;
    private final Consumer<String> log;
    private final Overrides ov = new Overrides();
    private final ManualModel mm = new ManualModel();
    private final Doc[] docs = new Doc[2];
    private final Display[] disp = new Display[2];
    private Sel pendingSel;

    private final JTextPane[] panes = new JTextPane[2];
    private final JPanel paneArea = new JPanel(new BorderLayout());
    private final JComboBox<Settings.Mode> mode = new JComboBox<>(Settings.Mode.values());
    private final JCheckBox rulesCb = new JCheckBox("Also apply profile rules", true), maskCb = new JCheckBox("Mask"),
            prettyCb = new JCheckBox("Pretty-print JSON/XML/HTML"), wordCb = new JCheckBox("Double-click highlights word");
    private final JComboBox<Shapes.Style> styleBox = new JComboBox<>(Shapes.Style.values());
    private int rgb = -1;
    private final JButton colorBtn = new JButton("Color: default");
    private final JSpinner widthSp;
    private final JSpinner imgW; // image width per message for THIS capture
    private final JLabel totalHint = new JLabel();
    private final DefaultListModel<Manual> listModel = new DefaultListModel<>();
    private final JList<Manual> list = new JList<>(listModel);
    private final JButton undoBtn = new JButton("Undo"), redoBtn = new JButton("Redo");
    private final ImagePanel image = new ImagePanel();
    private final JLabel status = new JLabel(" ");
    private final javax.swing.Timer debounce = new javax.swing.Timer(250, e -> renderImage());
    private boolean updating;

    EditorWindow(Frame owner, String profile, Settings s, byte[] req, byte[] res, Map<String, String> ctx, Opts initial, Sel sel,
                 Runnable persist, Consumer<String> log) {
        super(owner, "Burp Screenshot: edit highlights  " + ctx.getOrDefault("method", "") + " " + ctx.getOrDefault("path", ""), false);
        this.profile = profile; this.s = s; this.req = req; this.res = res; this.ctx = ctx; this.persist = persist; this.log = log;
        this.pendingSel = sel;
        ov.wantMaps = true;
        widthSp = new JSpinner(new SpinnerNumberModel(s.borderWidth, 1, 20, 1));
        imgW = new JSpinner(new SpinnerNumberModel(initial.width != null ? initial.width : s.width, Settings.MIN_WIDTH, Settings.MAX_WIDTH, 50));
        mode.setSelectedItem(initial.mode);
        styleBox.setSelectedItem(initial.style != null ? initial.style : s.hlStyle);
        maskCb.setSelected(s.maskEnabled);
        prettyCb.setSelected(s.prettyJson);

        Font font = ShotRenderer.font(s.fontFamily, s.fontSize);
        for (int i = 0; i < 2; i++) {
            panes[i] = new JTextPane() { // no wrapping: long lines scroll, one row per displayed line
                @Override public boolean getScrollableTracksViewportWidth() {
                    return getParent() == null || getUI().getPreferredSize(this).width <= getParent().getWidth();
                }
            };
            panes[i].setEditorKit(new NoWrapKit());
            panes[i].setEditable(false);
            panes[i].setFont(font);
            panes[i].setCaret(new DefaultCaret() { { setBlinkRate(0); } @Override public void setSelectionVisible(boolean v) { super.setSelectionVisible(true); } });
            final int side = i;
            panes[i].addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { popup(e, side); }
                @Override public void mouseReleased(MouseEvent e) { popup(e, side); }
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && wordCb.isSelected() && !e.isPopupTrigger()) SwingUtilities.invokeLater(() -> highlightSelection(side));
                    else if (e.getClickCount() == 1 && !e.isPopupTrigger() && panes[side].getSelectionStart() == panes[side].getSelectionEnd()) pickManual(side, e);
                }
            });
        }

        // ---- toolbar
        JPanel t1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        t1.add(new JLabel("Layout")); t1.add(mode); t1.add(new JLabel("Multi-line highlights")); t1.add(styleBox); t1.add(rulesCb); t1.add(maskCb); t1.add(prettyCb);
        JButton resetHdr = new JButton("Reset header toggles");
        resetHdr.addActionListener(e -> { ov.resetHeaders(); refreshDocs(); });
        t1.add(resetHdr);
        JButton wReset = new JButton("Reset"), wSave = new JButton("Save width in profile");
        wReset.setToolTipText("Back to the profile width");
        wReset.addActionListener(e -> imgW.setValue(s.width));
        wSave.addActionListener(e -> {
            s.width = (Integer) imgW.getValue();
            persist.run();
            setStatus("Width " + s.width + " px saved in profile " + profile + ".", false);
        });
        imgW.addChangeListener(e -> { updateHint(); scheduleImage(); });
        JPanel t3 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        t3.add(new JLabel("Image width (px per message)")); t3.add(imgW); t3.add(totalHint); t3.add(wReset); t3.add(wSave);
        JButton color = colorBtn, defColor = new JButton("Default");
        color.addActionListener(e -> {
            Color c = JColorChooser.showDialog(this, "Highlight color", new Color(rgb >= 0 ? rgb : shot.core.Highlighter.parseColor(s.borderColor, 0xE02020)));
            if (c != null) { rgb = c.getRGB() & 0xFFFFFF; updateColorBtn(); }
        });
        defColor.addActionListener(e -> { rgb = -1; updateColorBtn(); });
        JButton hl = new JButton("Highlight selection (Ctrl+H)");
        hl.addActionListener(e -> highlightSelection(activePane()));
        JButton maskSel = new JButton("Mask selection"), collapse = new JButton("Collapse lines");
        maskSel.setToolTipText("Replace the selected text with a solid bar in this capture only (precise redaction, no rule needed)");
        collapse.setToolTipText("Replace the lines of the selection with [... N lines omitted ...] in this capture only");
        maskSel.addActionListener(e -> markSelection(activePane(), Manual.MASK, "mask"));
        collapse.addActionListener(e -> markSelection(activePane(), Manual.COLLAPSE, "collapse"));
        undoBtn.addActionListener(e -> { if (mm.undo()) refreshDocs(); });
        redoBtn.addActionListener(e -> { if (mm.redo()) refreshDocs(); });
        JPanel t2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        t2.add(new JLabel("New highlights:")); t2.add(color); t2.add(defColor); t2.add(new JLabel("Border")); t2.add(widthSp);
        t2.add(hl); t2.add(wordCb); t2.add(maskSel); t2.add(collapse); t2.add(undoBtn); t2.add(redoBtn);
        JPanel north = new JPanel(new GridLayout(3, 1));
        north.add(t1);
        north.add(t3);
        north.add(t2);
        for (JCheckBox cb : new JCheckBox[]{rulesCb, maskCb, prettyCb}) cb.addActionListener(e -> optionsChanged());
        mode.addActionListener(e -> { arrange(); updateHint(); scheduleImage(); });
        styleBox.addActionListener(e -> { paintHighlights(0); paintHighlights(1); scheduleImage(); });
        updateColorBtn();

        // ---- side panel: manual highlights
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foc) {
                JLabel c = (JLabel) super.getListCellRendererComponent(l, v, i, sel, foc);
                Manual m = (Manual) v;
                String flat = m.text().replace("\n", " / ");
                String t = m.isMask() ? "(masked)" : flat.length() > 28 ? flat.substring(0, 25) + "..." : flat; // never echo masked text
                String where = m.hidden() ? "-" : m.multiLine() ? (m.line0() + 1) + "-" + (m.line1() + 1) : String.valueOf(m.line0() + 1);
                c.setText((m.request() ? "Req" : "Res") + "  line" + (m.multiLine() ? "s " : " ") + where + "  \"" + t + "\"  "
                        + (m.isMask() ? "MASK" : m.isCollapse() ? "COLLAPSE" : m.rgb() < 0 ? "default" : String.format("#%06X", m.rgb()))
                        + (m.isMask() || m.isCollapse() ? "" : "  w" + m.width()) + (m.hidden() ? "  (hidden)" : ""));
                if (m.hidden() && !sel) c.setForeground(UIManager.getColor("Label.disabledForeground"));
                return c;
            }
        });
        list.addListSelectionListener(e -> { if (!updating) { paintHighlights(0); paintHighlights(1); } });
        JButton rm = new JButton("Remove"), clr = new JButton("Clear all");
        rm.addActionListener(e -> {
            List<Integer> ids = new ArrayList<>();
            for (Manual m : list.getSelectedValuesList()) ids.add(m.id());
            mm.remove(ids);
            refreshDocs();
        });
        clr.addActionListener(e -> { mm.clear(); refreshDocs(); });
        JPanel lb = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        lb.add(rm); lb.add(clr);
        JPanel side = new JPanel(new BorderLayout());
        side.setBorder(BorderFactory.createTitledBorder("Manual highlights (this capture only)"));
        JScrollPane lsp = new JScrollPane(list);
        lsp.setPreferredSize(new Dimension(300, 200));
        side.add(lsp, BorderLayout.CENTER);
        side.add(lb, BorderLayout.SOUTH);

        // ---- preview
        JComboBox<String> zoom = new JComboBox<>(new String[]{"Fit width", "100%", "50%"});
        zoom.addActionListener(e -> {
            image.zoom = zoom.getSelectedIndex() == 0 ? 0 : zoom.getSelectedIndex() == 1 ? 1.0 : 0.5;
            image.revalidate();
            image.repaint();
        });
        JPanel zp = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        zp.add(new JLabel("Live preview (the real renderer)   Zoom")); zp.add(zoom);
        JPanel preview = new JPanel(new BorderLayout());
        preview.add(zp, BorderLayout.NORTH);
        JScrollPane is = new JScrollPane(image);
        is.setPreferredSize(new Dimension(300, 280));
        preview.add(is, BorderLayout.CENTER);

        JSplitPane top = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, paneArea, side);
        top.setResizeWeight(0.8);
        JSplitPane main = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, preview);
        main.setResizeWeight(0.6);

        // ---- bottom buttons
        JButton promote = new JButton("Save as rule..."), save = new JButton("Save image"), copy = new JButton("Copy image"),
                cancel = new JButton("Close"), txReq = new JButton("Copy request text"), txRes = new JButton("Copy response text"),
                txBoth = new JButton("Copy both as text");
        promote.addActionListener(e -> saveAsRule());
        save.addActionListener(e -> deliver(true, false));
        copy.addActionListener(e -> deliver(false, true));
        txReq.addActionListener(e -> copyText(TextCopy.Which.REQUEST));
        txRes.addActionListener(e -> copyText(TextCopy.Which.RESPONSE));
        txBoth.addActionListener(e -> copyText(TextCopy.Which.BOTH));
        cancel.addActionListener(e -> dispose());
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        btns.add(promote); btns.add(txReq); btns.add(txRes); btns.add(txBoth); btns.add(save); btns.add(copy); btns.add(cancel);
        JPanel south = new JPanel(new BorderLayout());
        status.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        south.add(status, BorderLayout.CENTER);
        south.add(btns, BorderLayout.EAST);

        setLayout(new BorderLayout());
        add(north, BorderLayout.NORTH);
        add(main, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        // JTextPane binds Ctrl+H to delete-previous-char (a no-op beep when read-only) in its own WHEN_FOCUSED map, which wins
        // over a root pane WHEN_IN_FOCUSED_WINDOW binding, so the shortcut must be installed on the panes themselves.
        KeyStroke ctrlH = KeyStroke.getKeyStroke(KeyEvent.VK_H, InputEvent.CTRL_DOWN_MASK);
        AbstractAction ctrlHAction = new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                Object src = e.getSource();
                highlightSelection(src == panes[0] ? 0 : src == panes[1] ? 1 : activePane());
            }
        };
        for (JTextPane p : panes) {
            p.getInputMap(JComponent.WHEN_FOCUSED).put(ctrlH, "hl");
            p.getActionMap().put("hl", ctrlHAction);
        }
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ctrlH, "hl");
        getRootPane().getActionMap().put("hl", ctrlHAction);
        debounce.setRepeats(false);
        arrange();
        refreshDocs();
        setSize(1250, 860);
        setLocationRelativeTo(owner);
    }

    // ---------- state -> view

    private void arrange() {
        paneArea.removeAll();
        Settings.Mode m = (Settings.Mode) mode.getSelectedItem();
        JScrollPane a = titled("Request", panes[0]), b = titled("Response", panes[1]);
        switch (m) {
            case REQUEST -> paneArea.add(a);
            case RESPONSE -> paneArea.add(b);
            case SIDE -> { JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, a, b); sp.setResizeWeight(0.5); paneArea.add(sp); }
            case STACKED -> { JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, a, b); sp.setResizeWeight(0.5); paneArea.add(sp); }
        }
        paneArea.revalidate();
        paneArea.repaint();
    }

    private static JScrollPane titled(String t, JTextPane p) {
        JScrollPane sp = new JScrollPane(p);
        sp.setBorder(BorderFactory.createTitledBorder(t));
        sp.setPreferredSize(new Dimension(420, 260));
        return sp;
    }

    private void updateColorBtn() {
        colorBtn.setText(rgb < 0 ? "Color: default" : String.format("Color: #%06X", rgb));
        colorBtn.setForeground(rgb < 0 ? UIManager.getColor("Button.foreground") : new Color(rgb));
    }

    private void optionsChanged() {
        ov.applyRules = rulesCb.isSelected();
        ov.mask = maskCb.isSelected() == s.maskEnabled ? null : maskCb.isSelected();
        ov.pretty = prettyCb.isSelected() == s.prettyJson ? null : prettyCb.isSelected();
        refreshDocs();
    }

    /** Re-prepares both messages with the current overrides and manual highlights and refreshes panes, list and preview. */
    private void refreshDocs() {
        ov.manual.clear();
        ov.manual.addAll(mm.list());
        List<String> notes = new ArrayList<>();
        List<String> shared = HeaderFilter.readShared(s.sharedHeadersFile, notes);
        byte[][] raws = {req, res};
        List<Manual> resolved = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            docs[i] = raws[i] == null || raws[i].length == 0 ? null : Prep.prepare(raws[i], i == 0, s, new Prep.Ctx(shared, null, null, ov));
            disp[i] = docs[i] == null ? null : Display.of(docs[i]);
            if (docs[i] != null) resolved.addAll(docs[i].manual);
        }
        mm.updateResolved(resolved);
        if (pendingSel != null) { // Burp editor selection becomes a manual highlight (once)
            Sel ps = pendingSel;
            pendingSel = null;
            Doc d = docs[ps.request() ? 0 : 1];
            List<Manual> ms = d == null ? List.of() : Manual.fromSource(d, ps.request(), ps.start(), ps.end(), -1, (Integer) widthSp.getValue());
            if (ms.isEmpty()) {
                log.accept("editor selection could not be mapped to a manual highlight (hidden header or out of range)");
                setStatus("Editor selection could not be mapped; select the text in the pane instead.", true);
            } else {
                mm.add(ms);
                refreshDocs();
                return;
            }
        }
        for (int i = 0; i < 2; i++) fillPane(i);
        updating = true;
        List<Integer> sel = new ArrayList<>();
        for (Manual m : list.getSelectedValuesList()) sel.add(m.id());
        listModel.clear();
        List<Integer> idx = new ArrayList<>();
        for (Manual m : mm.list()) {
            listModel.addElement(m);
            if (sel.contains(m.id())) idx.add(listModel.size() - 1);
        }
        list.setSelectedIndices(idx.stream().mapToInt(Integer::intValue).toArray());
        updating = false;
        paintHighlights(0);
        paintHighlights(1);
        updateHint();
        undoBtn.setEnabled(mm.canUndo());
        redoBtn.setEnabled(mm.canRedo());
        if (!notes.isEmpty()) setStatus(String.join("; ", notes), true);
        scheduleImage();
    }

    private void fillPane(int i) {
        JTextPane p = panes[i];
        Display d = disp[i];
        Color fg = orElse(UIManager.getColor("TextPane.foreground"), UIManager.getColor("Label.foreground"));
        p.setBackground(orElse(UIManager.getColor("TextPane.background"), UIManager.getColor("Panel.background")));
        p.setForeground(fg);
        StyledDocument sd = new DefaultStyledDocument();
        if (d == null) {
            try { sd.insertString(0, i == 0 ? "(no request)" : "(no response)", null); } catch (BadLocationException ignored) { }
            p.setDocument(sd);
            return;
        }
        try {
            SimpleAttributeSet base = new SimpleAttributeSet();
            StyleConstants.setForeground(base, fg);
            sd.insertString(0, d.text, base);
            for (int r = 0; r < d.rows.size(); r++) {
                Display.Row row = d.rows.get(r);
                if (row.removed() || row.mark() == '+') {
                    SimpleAttributeSet a = new SimpleAttributeSet();
                    StyleConstants.setForeground(a, row.removed() ? ERR : OK);
                    StyleConstants.setStrikeThrough(a, row.removed());
                    int st = d.rowStart(r), en = d.rowStart(r + 1) - 1;
                    sd.setCharacterAttributes(st, Math.max(0, en - st), a, false);
                    if (row.note() != null) { // the note itself is italic and never struck through
                        SimpleAttributeSet n = new SimpleAttributeSet();
                        StyleConstants.setItalic(n, true);
                        StyleConstants.setStrikeThrough(n, false);
                        int ns = st + Display.PREFIX + row.text().length();
                        sd.setCharacterAttributes(ns, Math.max(0, en - ns), n, false);
                    }
                }
            }
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
        p.setDocument(sd);
        p.setCaretPosition(0);
    }

    private static Color orElse(Color c, Color d) { return c != null ? c : d != null ? d : Color.GRAY; }

    /** Rule highlights (translucent fill in the rule colour) and manual ones (coloured border), drawn as painters. */
    private void paintHighlights(int i) {
        JTextPane p = panes[i];
        Display d = disp[i];
        Doc doc = docs[i];
        p.getHighlighter().removeAllHighlights();
        if (d == null) return;
        int def = shot.core.Highlighter.parseColor(s.borderColor, 0xE02020);
        try {
            for (int r = 0; r < d.rows.size(); r++) {
                Display.Row row = d.rows.get(r);
                if (row.removed() || row.docLine() < 0) continue;
                for (Doc.Span sp : doc.lines.get(row.docLine()).spans) {
                    if (sp.rule() < 0 || sp.rule() >= s.rules.size()) continue;
                    Rule ru = s.rules.get(sp.rule());
                    int c = ru.color().isBlank() ? def : shot.core.Highlighter.parseColor(ru.color(), def);
                    int off = d.rowStart(r) + Display.PREFIX;
                    p.getHighlighter().addHighlight(off + sp.start(), off + sp.end(), new Box(new Color(c), 0, true, false, null, null));
                }
            }
            List<Integer> selIds = new ArrayList<>();
            for (Manual m : list.getSelectedValuesList()) selIds.add(m.id());
            Shapes.Style style = (Shapes.Style) styleBox.getSelectedItem();
            for (Manual m : mm.list()) {
                if (m.request() != (i == 0) || m.hidden()) continue;
                List<int[]> ranges = new ArrayList<>();
                for (int[] pc : Manual.pieces(doc, m)) {
                    int off = d.paneOffset(pc[0], pc[1]);
                    if (off >= 0) ranges.add(new int[]{off, off + (pc[2] - pc[1])});
                }
                if (ranges.isEmpty()) continue;
                int c = m.isMask() ? 0x555555 : m.isCollapse() ? 0x3366CC : m.rgb() >= 0 ? m.rgb() : def;
                // ONE highlight over the whole range: the painter draws a single shape for all rows of the selection
                p.getHighlighter().addHighlight(ranges.get(0)[0], ranges.get(ranges.size() - 1)[1],
                        new Box(new Color(c), m.width() > 0 ? m.width() : s.borderWidth, false, selIds.contains(m.id()), style, ranges));
            }
        } catch (BadLocationException e) {
            // positions come from the same text; ignore
        }
        p.repaint();
    }

    /** Editor kit whose paragraphs never wrap, so one displayed line is always one visual row (highlight boxes rely on it). */
    private static final class NoWrapKit extends StyledEditorKit {
        private final ViewFactory base = super.getViewFactory();

        @Override public ViewFactory getViewFactory() {
            return elem -> {
                View v = base.create(elem);
                if (v instanceof ParagraphView) {
                    return new ParagraphView(elem) {
                        @Override public void layout(int width, int height) { super.layout(Short.MAX_VALUE, height); }
                        @Override public float getMinimumSpan(int axis) { return super.getPreferredSpan(axis); }
                    };
                }
                return v;
            };
        }
    }

    /** Painter: translucent fill (rules) or rounded border plus faint fill (manual; thicker and dashed when selected). */
    private static final class Box implements javax.swing.text.Highlighter.HighlightPainter {
        private final Color color;
        private final int width;
        private final boolean fillOnly, selected;
        private final Shapes.Style style;
        private final List<int[]> ranges;

        Box(Color color, int width, boolean fillOnly, boolean selected, Shapes.Style style, List<int[]> ranges) {
            this.color = color; this.width = width; this.fillOnly = fillOnly; this.selected = selected; this.style = style; this.ranges = ranges;
        }

        @Override public void paint(Graphics g, int p0, int p1, Shape bounds, JTextComponent c) {
            try {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                List<Shapes.Row> rows = new ArrayList<>();
                if (fillOnly) { // rule highlight: translucent fill on a single row
                    Rectangle2D a = c.modelToView2D(p0), b = c.modelToView2D(p1);
                    if (a != null && b != null) {
                        g2.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 95));
                        g2.fill(new RoundRectangle2D.Double(a.getX(), a.getY() + 1, Math.max(2, b.getX() - a.getX()), a.getHeight() - 2, 4, 4));
                    }
                    g2.dispose();
                    return;
                }
                for (int[] r : ranges) {
                    Rectangle2D a = c.modelToView2D(r[0]), b = c.modelToView2D(r[1]);
                    if (a == null || b == null) continue;
                    rows.add(new Shapes.Row(a.getX(), Math.max(a.getX() + 2, b.getX()), a.getY(), a.getY() + a.getHeight() - 1));
                }
                Shapes.Geometry geo = Shapes.build(style, rows, 2);
                Color fill = new Color(color.getRed(), color.getGreen(), color.getBlue(), selected ? 70 : 35);
                g2.setStroke(selected ? new BasicStroke(width + 1, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{5f, 3f}, 0f)
                        : new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                if (geo.polygon() != null) {
                    java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
                    boolean first = true;
                    for (Shapes.Pt pt : geo.polygon()) {
                        if (first) path.moveTo(pt.x(), pt.y()); else path.lineTo(pt.x(), pt.y());
                        first = false;
                    }
                    path.closePath();
                    g2.setColor(fill);
                    g2.fill(path);
                    g2.setColor(color);
                    g2.draw(path);
                } else {
                    for (Shapes.Rect r : geo.rects()) {
                        RoundRectangle2D.Double rr = new RoundRectangle2D.Double(r.x(), r.y(), r.w(), r.h(), 8, 8);
                        g2.setColor(fill);
                        g2.fill(rr);
                        g2.setColor(color);
                        g2.draw(rr);
                    }
                }
                g2.dispose();
            } catch (BadLocationException e) {
                // ignore
            }
        }
    }

    // ---------- actions

    private int activePane() {
        Component f = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        for (int i = 0; i < 2; i++) if (f == panes[i] && panes[i].getSelectionStart() != panes[i].getSelectionEnd()) return i;
        for (int i = 0; i < 2; i++) if (panes[i].getSelectionStart() != panes[i].getSelectionEnd()) return i;
        return 0;
    }

    private void highlightSelection(int i) { markSelection(i, rgb, "highlight"); }

    /** Adds the pane selection as one per-capture edit: a highlight (colour), Manual.MASK or Manual.COLLAPSE. */
    private void markSelection(int i, int kind, String what) {
        if (disp[i] == null) return;
        int a = panes[i].getSelectionStart(), b = panes[i].getSelectionEnd();
        if (a == b) { setStatus("Select some text in the request or response pane first.", true); return; }
        boolean plain = kind >= -1;
        List<Manual> ms = Manual.fromSegments(docs[i], i == 0, disp[i].segments(a, b), kind, plain ? (Integer) widthSp.getValue() : 0);
        if (ms.isEmpty()) { setStatus("Nothing to " + what + ": the selection only covers removed lines or markers.", true); return; }
        mm.add(ms);
        setStatus("Added 1 " + what + (ms.get(0).multiLine() ? " spanning " + (ms.get(0).line1() - ms.get(0).line0() + 1) + " lines." : "."), false);
        panes[i].select(b, b);
        refreshDocs();
    }

    private Manual manualAt(int side, int off) {
        for (Manual m : mm.list()) {
            if (m.request() != (side == 0) || m.hidden()) continue;
            for (int[] pc : Manual.pieces(docs[side], m)) {
                int s0 = disp[side].paneOffset(pc[0], pc[1]);
                if (off >= s0 && off <= s0 + (pc[2] - pc[1])) return m;
            }
        }
        return null;
    }

    private void pickManual(int side, MouseEvent e) {
        if (disp[side] == null) return;
        Manual m = manualAt(side, panes[side].viewToModel2D(e.getPoint()));
        if (m != null) list.setSelectedValue(m, true);
        else list.clearSelection();
    }

    private void popup(MouseEvent e, int side) {
        if (!e.isPopupTrigger() || disp[side] == null) return;
        int off = panes[side].viewToModel2D(e.getPoint());
        int row = disp[side].rowAt(off);
        JPopupMenu m = new JPopupMenu();
        if (row >= 0 && disp[side].rows.get(row).hdr() > 0) {
            Display.Row r = disp[side].rows.get(row);
            JMenuItem t = new JMenuItem(r.removed() ? "Restore this header for this capture" : "Remove this header for this capture");
            t.addActionListener(a -> { ov.setRemoved(side == 0, r.hdr(), !r.removed()); refreshDocs(); });
            m.add(t);
        }
        boolean hasSel = panes[side].getSelectionStart() != panes[side].getSelectionEnd();
        JMenuItem h = new JMenuItem("Highlight selection");
        h.setEnabled(hasSel);
        h.addActionListener(a -> highlightSelection(side));
        m.add(h);
        JMenuItem mk = new JMenuItem("Mask selection"), co = new JMenuItem("Collapse lines of selection");
        mk.setEnabled(hasSel);
        co.setEnabled(hasSel);
        mk.addActionListener(a -> markSelection(side, Manual.MASK, "mask"));
        co.addActionListener(a -> markSelection(side, Manual.COLLAPSE, "collapse"));
        m.add(mk);
        m.add(co);
        JMenuItem rule = new JMenuItem("Save as rule...");
        rule.setEnabled(hasSel || manualAt(side, off) != null);
        rule.addActionListener(a -> { Manual mm0 = hasSel ? null : manualAt(side, off); if (mm0 != null) list.setSelectedValue(mm0, true); saveAsRule(side); });
        m.add(rule);
        Manual under = manualAt(side, off);
        if (under != null) {
            JMenuItem rem = new JMenuItem("Remove this manual highlight");
            rem.addActionListener(a -> { mm.remove(List.of(under.id())); refreshDocs(); });
            m.add(rem);
        }
        m.show(panes[side], e.getX(), e.getY());
    }

    private void saveAsRule() { saveAsRule(activePane()); }

    /** Pre-filled rule form from a selected manual highlight, else from the current pane selection. */
    private void saveAsRule(int paneHint) {
        Manual m = list.getSelectedValue();
        int side;
        String text;
        Doc.Line l;
        int start, end;
        boolean multi = false;
        if (m != null && !m.hidden() && !Manual.pieces(docs[m.request() ? 0 : 1], m).isEmpty()) {
            side = m.request() ? 0 : 1;
            int[] pc = Manual.pieces(docs[side], m).get(0);
            l = docs[side].lines.get(pc[0]);
            start = pc[1]; end = pc[2];
            multi = m.multiLine();
        } else {
            side = paneHint;
            if (disp[side] == null || panes[side].getSelectionStart() == panes[side].getSelectionEnd()) {
                setStatus("Select a manual highlight in the list or some text in a pane first.", true);
                return;
            }
            List<Display.Seg> segs = disp[side].segments(panes[side].getSelectionStart(), panes[side].getSelectionEnd());
            if (segs.isEmpty()) { setStatus("The selection only covers removed lines or markers.", true); return; }
            l = docs[side].lines.get(segs.get(0).docLine());
            start = segs.get(0).start(); end = segs.get(0).end();
            multi = segs.size() > 1;
        }
        Promote.Suggestion sg = Promote.suggest(l.text, l.kind, l.nameEnd, side == 0, start, end);
        Rule r = sg.rule();
        JTextField name = new JTextField(r.name(), 28), regex = new JTextField(r.regex(), 28),
                color = new JTextField(m != null && m.rgb() >= 0 ? String.format("#%06X", m.rgb()) : "", 8);
        JComboBox<Rule.Target> target = new JComboBox<>(Rule.Target.values());
        target.setSelectedItem(r.target());
        JComboBox<Rule.Scope> scope = new JComboBox<>(Rule.Scope.values());
        scope.setSelectedItem(r.scope());
        JCheckBox lit = new JCheckBox("Literal text (regex field is matched verbatim)", r.literal());
        JSpinner w = new JSpinner(new SpinnerNumberModel(m != null ? m.width() : 0, 0, 20, 1));
        JPanel form = new JPanel(new GridBagLayout());
        String[] labels = {"Suggestion", "Name", "Target", "Scope", "Regex / text", "", "Color (#RRGGBB, empty = default)", "Border width (0 = default)"};
        JComponent[] comps = {new JLabel(sg.why() + (multi ? " (multi-line highlight: the suggestion uses its first line only)" : "")), name, target, scope, regex, lit, color, w};
        for (int i = 0; i < labels.length; i++) {
            GridBagConstraints g = new GridBagConstraints();
            g.insets = new Insets(2, 4, 2, 4);
            g.anchor = GridBagConstraints.WEST;
            g.gridy = i;
            form.add(new JLabel(labels[i]), g);
            g.gridx = 1;
            g.fill = GridBagConstraints.HORIZONTAL;
            g.weightx = 1;
            form.add(comps[i], g);
        }
        if (JOptionPane.showConfirmDialog(this, form, "Save as rule in profile \"" + profile + "\"", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        Rule nr = new Rule(true, name.getText().trim(), (Rule.Target) target.getSelectedItem(), (Rule.Scope) scope.getSelectedItem(),
                regex.getText(), lit.isSelected(), color.getText().trim(), (Integer) w.getValue());
        String err = nr.error();
        if (nr.regex().isEmpty()) err = "The pattern is empty";
        else if (!nr.color().isEmpty() && shot.core.Highlighter.parseColor(nr.color(), -1) < 0) err = "Invalid color (use #RRGGBB)";
        if (err != null) { JOptionPane.showMessageDialog(this, err, "Burp Screenshot", JOptionPane.ERROR_MESSAGE); return; }
        s.rules.add(nr);
        persist.run();
        log.accept("rule added to profile " + profile + ": " + nr.label());
        JOptionPane.showMessageDialog(this, "Rule added to profile \"" + profile + "\" and saved:\n" + nr.label(), "Burp Screenshot", JOptionPane.INFORMATION_MESSAGE);
        refreshDocs();
    }

    // ---------- rendering and output

    private Opts opts() {
        Opts o = Opts.from(s);
        o.mode = (Settings.Mode) mode.getSelectedItem();
        ov.manual.clear();
        ov.manual.addAll(mm.list());
        o.overrides = ov;
        o.width = (Integer) imgW.getValue();
        o.style = (Shapes.Style) styleBox.getSelectedItem();
        o.highlightSelection = false;
        return o;
    }

    private void scheduleImage() { debounce.restart(); }

    /** Resulting total image width, including the side-by-side fallback to stacked. */
    private void updateHint() {
        int panes = (docs[0] != null ? 1 : 0) + (docs[1] != null ? 1 : 0);
        Plan p = Plan.of(s, (Integer) imgW.getValue(), Math.max(1, panes), (Settings.Mode) mode.getSelectedItem());
        totalHint.setText("= " + p.imageWidth() + " px image" + (p.fellBack() ? " (stacked: too wide for side by side)" : ""));
    }

    private void renderImage() {
        try {
            Opts o = opts();
            BufferedImage img = ShotRenderer.render(req, res, s, o, null, null, ctx);
            image.setImage(img);
            if (!o.notes.isEmpty()) setStatus(String.join("; ", o.notes), true);
        } catch (Exception ex) {
            image.setImage(null);
            setStatus("Preview: " + ex.getMessage(), true);
        }
    }

    /** Text of this message with THIS capture's header toggles, mask and pretty-print switches, per the profile's text options. */
    private void copyText(TextCopy.Which which) {
        List<String> notes = new ArrayList<>();
        String t = TextCopy.one(s, req, res, which, ov, HeaderFilter.readShared(s.sharedHeadersFile, notes));
        if (t.isBlank()) { setStatus("Nothing to copy (message missing).", true); return; }
        String st = Output.copyText(t);
        setStatus(st, false);
        log.accept(st);
    }

    private void deliver(boolean file, boolean clip) {
        try {
            Opts o = opts();
            o.save = file; o.clipboard = clip;
            BufferedImage img = ShotRenderer.render(req, res, s, o, null, null, ctx);
            String st = Output.deliver(img, s, o, ctx); // same delivery code as the menu actions
            if (s.embedClipboard) persist.run(); // the figure counter moved
            setStatus(st, false);
            log.accept(st);
        } catch (Exception ex) {
            setStatus("Failed: " + ex.getMessage(), true);
            log.accept("failed: " + ex);
        }
    }

    private void setStatus(String t, boolean warn) {
        status.setText(t);
        status.setForeground(warn ? ERR : UIManager.getColor("Label.foreground"));
    }
}
