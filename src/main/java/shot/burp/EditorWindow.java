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
 * "Screenshot mode" window for one message (laid out like the Caido one): output buttons on top, a settings sidebar
 * (template, headers to hide, layout, width, metadata, highlights, redactions), URL bar, request/response panes with line numbers
 * showing exactly what will be rendered, and an optional live preview of the real renderer output. All state is per capture and not persisted (except rules
 * added through "Save as rule...").
 */
final class EditorWindow extends JDialog {
    private static final Color ERR = new Color(0xE5484D), OK = new Color(0x2E9E5B);

    private static final int GAP = 8;
    private static final Color ACCENT = new Color(0xE8A23A), DANGER = new Color(0xD9363E), ON_ACCENT = new Color(0x1E1E1E);

    private enum Scope {
        BOTH("Both"), REQUEST("Request"), RESPONSE("Response");
        private final String label;
        Scope(String l) { label = l; }
        @Override public String toString() { return label; }
    }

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
    private final JScrollPane[] scrolls = new JScrollPane[2];
    private final Gutter[] gutters = new Gutter[2];
    private final JPanel paneArea = new JPanel(new BorderLayout()), center = new JPanel(new BorderLayout());
    private final Segmented<Settings.Mode> modeSeg;
    private record Scale(int k) { @Override public String toString() { return k + "x"; } }

    private final Segmented<Scale> scaleSeg;
    private final Segmented<Scope> hdrScope = new Segmented<>(List.of(Scope.values()), 3, Scope.BOTH);
    private final JTextArea hdrArea = new JTextArea(7, 20) {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!getText().isEmpty()) return; // placeholder, so an empty list does not look like a rendering problem
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(getFont());
            g2.setColor(orElse(UIManager.getColor("Label.disabledForeground"), Color.GRAY));
            Insets in = getInsets();
            int y = in.top + g2.getFontMetrics().getAscent();
            for (String l : new String[]{"No headers hidden.", "Examples:", "Cookie", "Sec-Fetch-*", "re:^X-.*", "!Accept  (always show)"}) {
                g2.drawString(l, in.left, y);
                y += g2.getFontMetrics().getHeight();
            }
            g2.dispose();
        }
    };
    private final JLabel hdrInfo = muted(" ");
    private final JSpinner rowsSp;
    /** Header removal text per side (0 request, 1 response); starts as the profile list. */
    private final String[] hdr = new String[2];
    private boolean loadingHdr;
    private final Switch rulesSw = new Switch(true), maskSw = new Switch(false), prettySw = new Switch(false), wordSw = new Switch(false),
            tsSw = new Switch(false), infoSw = new Switch(false), urlSw = new Switch(false);
    private final JComboBox<Shapes.Style> styleBox = new JComboBox<>(Shapes.Style.values());
    private int rgb = -1;
    private final JButton colorBtn = new JButton("Color: default");
    private final JSpinner widthSp;
    private final JSpinner imgW; // image width per message for THIS capture
    private final JLabel totalHint = new JLabel();
    private final DefaultListModel<Manual> listModel = new DefaultListModel<>(), redModel = new DefaultListModel<>();
    private final JList<Manual> list = new JList<>(listModel), redList = new JList<>(redModel);
    private final JLabel noHl = muted("No highlights configured"), noRed = muted("No redactions configured");
    private final JButton undoBtn = new JButton("Undo"), redoBtn = new JButton("Redo");
    private final JToggleButton previewBtn = new JToggleButton("Preview");
    private final JPanel preview = new JPanel(new BorderLayout());
    private final ImagePanel image = new ImagePanel();
    private final JLabel status = new JLabel(" "), metrics = new JLabel(" ");
    private final javax.swing.Timer debounce = new javax.swing.Timer(250, e -> renderImage()),
            docDebounce = new javax.swing.Timer(300, e -> refreshDocs());
    private boolean updating;

    EditorWindow(Frame owner, String profile, Settings s, byte[] req, byte[] res, Map<String, String> ctx, Opts initial, Sel sel,
                 Runnable persist, Consumer<String> log) {
        super(owner, "Screenshot Mode  " + ctx.getOrDefault("method", "") + " " + ctx.getOrDefault("path", ""), false);
        this.profile = profile; this.s = s; this.req = req; this.res = res; this.ctx = ctx; this.persist = persist; this.log = log;
        this.pendingSel = sel;
        ov.wantMaps = true;
        widthSp = new JSpinner(new SpinnerNumberModel(s.borderWidth, 1, 20, 1));
        rowsSp = new JSpinner(new SpinnerNumberModel(initial.maxBodyLines != null ? initial.maxBodyLines : s.maxBodyLines, 0, 100000, 5));
        imgW = new JSpinner(new SpinnerNumberModel(initial.width != null ? initial.width : s.width, Settings.MIN_WIDTH, Settings.MAX_WIDTH, 50));
        modeSeg = new Segmented<>(List.of(Settings.Mode.SIDE, Settings.Mode.STACKED, Settings.Mode.REQUEST, Settings.Mode.RESPONSE), 2, initial.mode);
        int k0 = Math.min(Settings.MAX_SCALE, Math.max(1, initial.scale != null ? initial.scale : s.scale));
        List<Scale> scales = new ArrayList<>();
        for (int k = 1; k <= Settings.MAX_SCALE; k++) scales.add(new Scale(k));
        scaleSeg = new Segmented<>(scales, scales.size(), new Scale(k0));
        styleBox.setSelectedItem(initial.style != null ? initial.style : s.hlStyle);
        maskSw.setSelected(s.maskEnabled);
        prettySw.setSelected(s.prettyJson);
        infoSw.setSelected(s.showStatus);
        urlSw.setSelected(initial.showUrl != null ? initial.showUrl : s.showUrl);
        hdr[0] = hdr[1] = profileHeaders();
        hdrArea.setText(hdr[0]);

        Font font = ShotRenderer.font(s.fontFamily, s.fontSize);
        for (int i = 0; i < 2; i++) {
            panes[i] = new JTextPane(); // long lines wrap at any character, like Caido
            panes[i].setEditorKit(new WrapKit());
            panes[i].setEditable(false);
            panes[i].setFont(font);
            panes[i].setCaret(new DefaultCaret() { { setBlinkRate(0); } @Override public void setSelectionVisible(boolean v) { super.setSelectionVisible(true); } });
            final int side = i;
            panes[i].addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { popup(e, side); }
                @Override public void mouseReleased(MouseEvent e) { popup(e, side); }
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && wordSw.isSelected() && !e.isPopupTrigger()) SwingUtilities.invokeLater(() -> highlightSelection(side));
                    else if (e.getClickCount() == 1 && !e.isPopupTrigger() && panes[side].getSelectionStart() == panes[side].getSelectionEnd()) pickManual(side, e);
                }
            });
            scrolls[i] = new JScrollPane(panes[i]);
            scrolls[i].setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, sep()));
            scrolls[i].setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            gutters[i] = new Gutter(i);
            scrolls[i].setRowHeaderView(gutters[i]);
        }

        // ---- top bar: title, the two output actions, preview toggle
        JLabel title = new JLabel("Screenshot Mode");
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 5f));
        JButton save = new JButton("Save Screenshot"), copy = new JButton("Copy To Clipboard"), close = new JButton("Close");
        save.setBackground(DANGER);
        save.setForeground(Color.WHITE);
        save.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        copy.setContentAreaFilled(false);
        copy.setForeground(orElse(UIManager.getColor("Label.foreground"), Color.BLACK));
        copy.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(DANGER), BorderFactory.createEmptyBorder(7, 15, 7, 15)));
        save.addActionListener(e -> deliver(true, false));
        copy.addActionListener(e -> deliver(false, true));
        close.addActionListener(e -> dispose());
        previewBtn.setToolTipText("Show the rendered image (the real renderer) under the panes");
        previewBtn.addActionListener(e -> layoutCenter());
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 8)), right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        left.add(title); left.add(save); left.add(copy);
        right.add(previewBtn); right.add(close);
        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, sep()));
        topBar.add(left, BorderLayout.WEST);
        topBar.add(right, BorderLayout.EAST);

        // ---- sidebar: sections separated by a rule, rows GAP apart, equal-width button groups
        Col sb = new Col();
        sb.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        // Template = the active profile
        sb.section("Template");
        JLabel prof = new JLabel(profile);
        prof.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(sep()), BorderFactory.createEmptyBorder(6, 10, 6, 10)));
        JButton reset = new JButton("Reset"), update = new JButton("Update");
        reset.setToolTipText("Back to the template: width, quality, layout, headers, masking, pretty-print and response info (highlights are kept)");
        update.setToolTipText("Save width, quality, layout, multi-line style, headers, masking, pretty-print, response info and URL bar into profile " + profile);
        reset.setBackground(ACCENT); reset.setForeground(ON_ACCENT);
        update.setBackground(DANGER); update.setForeground(Color.WHITE);
        reset.addActionListener(e -> resetToTemplate());
        update.addActionListener(e -> updateTemplate());
        sb.add(border(prof, group(6, reset, update)), GAP);

        // Headers to hide
        sb.section("Headers to Hide");
        sb.add(muted("One per line. ! prefix = always show"), 0);
        sb.add(hdrScope, GAP);
        hdrArea.setFont(font.deriveFont(13f));
        hdrArea.setMargin(new Insets(8, 10, 8, 10));
        hdrArea.setBackground(textBg()); // same colours as the panes: always readable, whatever the look and feel does to text areas
        hdrArea.setForeground(textFg());
        hdrArea.setCaretColor(textFg());
        hdrArea.setLineWrap(false);
        hdrArea.getAccessibleContext().setAccessibleName("Headers to hide");
        JScrollPane hs = new JScrollPane(hdrArea);
        hs.setBorder(BorderFactory.createLineBorder(sep()));
        hs.setPreferredSize(new Dimension(10, 170));
        sb.add(hs, GAP);
        sb.add(hdrInfo, 6);
        JButton resetHdr = new JButton("Reset header toggles");
        resetHdr.setToolTipText("Undo the per-line Remove/Restore choices made through the right-click menu");
        resetHdr.addActionListener(e -> { ov.resetHeaders(); refreshDocs(); });
        sb.add(resetHdr, GAP);

        // Layout, width, quality
        sb.section("Layout");
        sb.add(modeSeg, GAP);
        sb.section("Content Width");
        sb.add(labeled("Width", imgW, false, "px per message"), GAP);
        sb.section("Rows to Display");
        sb.add(labeled("Body rows", rowsSp, false, "(0 = all)"), GAP);
        sb.add(muted("Longer bodies are cut around the highlights"), 6);
        sb.section("Image Quality");
        sb.add(scaleSeg, GAP);
        sb.add(totalHint, 6);

        // Metadata
        sb.section("Metadata");
        sb.add(toggleRow("Show Full URL", urlSw, "Complete URL (scheme, host, port, path, query) on a bar above the panes of the image"), GAP);
        sb.add(toggleRow("Show Timestamp", tsSw, "Capture time in the bottom caption of the image"), GAP);
        sb.add(toggleRow("Show Response Info", infoSw, "HTTP status, size and time on the response bar"), GAP);
        sb.add(toggleRow("Pretty-print JSON/XML/HTML", prettySw, null), GAP);

        // Highlights
        sb.section("Highlights");
        JButton addHl = plus("Highlight the selected text (Ctrl+H)");
        addHl.addActionListener(e -> highlightSelection(activePane()));
        sb.add(hrow(GAP, new JLabel("Select text in a pane, then press +"), addHl), 0);
        JButton defColor = new JButton("Default");
        colorBtn.addActionListener(e -> {
            Color c = JColorChooser.showDialog(this, "Highlight color", new Color(rgb >= 0 ? rgb : shot.core.Highlighter.parseColor(s.borderColor, 0xE02020)));
            if (c != null) { rgb = c.getRGB() & 0xFFFFFF; updateColorBtn(); }
        });
        defColor.addActionListener(e -> { rgb = -1; updateColorBtn(); });
        sb.add(grid(GAP, colorBtn, defColor), GAP);
        sb.add(labeled("Border", widthSp, false, null), GAP);
        sb.add(labeled("Multi-line", styleBox, true, null), GAP);
        sb.add(toggleRow("Apply profile rules", rulesSw, "Off renders only your manual highlights"), GAP);
        sb.add(toggleRow("Double-click highlights word", wordSw, null), GAP);
        undoBtn.addActionListener(e -> { if (mm.undo()) refreshDocs(); });
        redoBtn.addActionListener(e -> { if (mm.redo()) refreshDocs(); });
        sb.add(grid(GAP, undoBtn, redoBtn), GAP);
        styleList(list);
        sb.add(noHl, 12);
        sb.add(list, 12);
        JButton rm = new JButton("Remove"), clr = new JButton("Clear"), promote = new JButton("Save as rule...");
        rm.addActionListener(e -> removeSelected(list));
        clr.addActionListener(e -> clearAll(listModel));
        promote.addActionListener(e -> saveAsRule());
        sb.add(grid(GAP, rm, clr), GAP);
        sb.add(promote, GAP);

        // Redactions
        sb.section("Redactions");
        JButton addRed = plus("Replace the selected text with a solid bar, this capture only");
        addRed.addActionListener(e -> markSelection(activePane(), Manual.MASK, "mask"));
        sb.add(hrow(GAP, new JLabel("Select text in a pane, then press +"), addRed), 0);
        JButton collapse = new JButton("Collapse lines of selection");
        collapse.setToolTipText("Replace the lines of the selection with [... N lines omitted ...] in this capture only");
        collapse.addActionListener(e -> markSelection(activePane(), Manual.COLLAPSE, "collapse"));
        sb.add(collapse, GAP);
        sb.add(toggleRow("Apply profile masking", maskSw, "The masking regexes of the profile (Settings > Highlight)"), GAP);
        styleList(redList);
        sb.add(noRed, 12);
        sb.add(redList, 12);
        JButton rm2 = new JButton("Remove"), clr2 = new JButton("Clear");
        rm2.addActionListener(e -> removeSelected(redList));
        clr2.addActionListener(e -> clearAll(redModel));
        sb.add(grid(GAP, rm2, clr2), GAP);

        // Copy as text
        sb.section("Copy as Text");
        JButton txReq = new JButton("Request"), txRes = new JButton("Response"), txBoth = new JButton("Both");
        txReq.addActionListener(e -> copyText(TextCopy.Which.REQUEST));
        txRes.addActionListener(e -> copyText(TextCopy.Which.RESPONSE));
        txBoth.addActionListener(e -> copyText(TextCopy.Which.BOTH));
        sb.add(grid(GAP, txReq, txRes, txBoth), GAP);
        padButtons(sb);
        JScrollPane side = new JScrollPane(sb, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        side.setBorder(BorderFactory.createEmptyBorder());
        side.getVerticalScrollBar().setUnitIncrement(16);
        side.setMinimumSize(new Dimension(300, 100));

        // ---- right side: URL bar, panes (and optional preview), footer
        JTextField url = new JTextField(ctx.getOrDefault("url", ctx.getOrDefault("host", "") + ctx.getOrDefault("path", "")));
        url.setEditable(false);
        url.setFont(font);
        JPanel urlRow = new JPanel(new BorderLayout(8, 0));
        urlRow.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        urlRow.add(new JLabel("URL"), BorderLayout.WEST);
        urlRow.add(url, BorderLayout.CENTER);

        JComboBox<String> zoom = new JComboBox<>(new String[]{"Fit width", "100%", "50%"});
        zoom.addActionListener(e -> {
            image.zoom = zoom.getSelectedIndex() == 0 ? 0 : zoom.getSelectedIndex() == 1 ? 1.0 : 0.5;
            image.revalidate();
            image.repaint();
        });
        JPanel zp = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        zp.add(new JLabel("Live preview (the real renderer)   Zoom")); zp.add(zoom);
        preview.add(zp, BorderLayout.NORTH);
        JScrollPane is = new JScrollPane(image);
        is.setPreferredSize(new Dimension(300, 280));
        preview.add(is, BorderLayout.CENTER);

        status.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        metrics.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 12));
        metrics.setForeground(UIManager.getColor("Label.disabledForeground"));
        metrics.setText(metricsText());
        JPanel footer = new JPanel(new BorderLayout());
        footer.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, sep()), BorderFactory.createEmptyBorder(4, 0, 4, 0)));
        footer.add(status, BorderLayout.CENTER);
        footer.add(metrics, BorderLayout.EAST);

        JPanel rightSide = new JPanel(new BorderLayout());
        rightSide.add(urlRow, BorderLayout.NORTH);
        rightSide.add(center, BorderLayout.CENTER);
        rightSide.add(footer, BorderLayout.SOUTH);
        JSplitPane body = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, side, rightSide);
        body.setDividerLocation(420);
        body.setResizeWeight(0);

        setLayout(new BorderLayout());
        add(topBar, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);

        // ---- wiring
        for (Switch sw : new Switch[]{rulesSw, maskSw, prettySw, tsSw, infoSw, urlSw}) sw.addActionListener(e -> optionsChanged());
        modeSeg.onChange(() -> { arrange(); updateHint(); scheduleImage(); });
        scaleSeg.onChange(() -> { updateHint(); scheduleImage(); });
        rowsSp.addChangeListener(e -> { // the panes show the whole message, only the image is cut: show the preview so the effect is visible
            if (!previewBtn.isSelected()) { previewBtn.setSelected(true); layoutCenter(); }
            scheduleImage();
        });
        hdrScope.onChange(this::loadHdrArea);
        hdrArea.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { hdrEdited(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { hdrEdited(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { hdrEdited(); }
        });
        imgW.addChangeListener(e -> { updateHint(); scheduleImage(); });
        styleBox.addActionListener(e -> { paintHighlights(0); paintHighlights(1); scheduleImage(); });
        wireList(list, redList);
        wireList(redList, list);
        updateColorBtn();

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
        docDebounce.setRepeats(false);
        arrange();
        layoutCenter();
        refreshDocs();
        setSize(1380, 880);
        setLocationRelativeTo(owner);
    }

    // ---------- small UI pieces

    private static Color sep() {
        Color c = UIManager.getColor("Separator.foreground");
        return c != null ? c : Color.GRAY;
    }

    private static JLabel muted(String t) {
        JLabel l = new JLabel(t);
        Color c = UIManager.getColor("Label.disabledForeground");
        l.setForeground(c != null ? c : Color.GRAY);
        return l;
    }

    private static JLabel heading(String t) {
        JLabel l = new JLabel(t);
        l.setFont(l.getFont().deriveFont(Font.BOLD, l.getFont().getSize2D() + 1f));
        return l;
    }

    private static JButton plus(String tip) {
        JButton b = new JButton("+");
        b.setToolTipText(tip);
        b.setFont(b.getFont().deriveFont(Font.BOLD, 16f));
        b.setBackground(ACCENT);
        b.setForeground(ON_ACCENT);
        b.setFocusPainted(false);
        b.setMargin(new Insets(0, 0, 0, 0));
        Dimension d = new Dimension(40, 30);
        b.setPreferredSize(d);
        b.setMinimumSize(d);
        b.setMaximumSize(d); // BoxLayout would otherwise shrink it to the text size
        b.getAccessibleContext().setAccessibleName(tip);
        return b;
    }

    /** Equal-width columns, gap px apart. */
    private static JPanel grid(int gap, JComponent... cs) {
        JPanel p = new JPanel(new GridLayout(1, cs.length, gap, 0));
        for (JComponent c : cs) p.add(c);
        return p;
    }

    /** Left component stretches, right ones keep their size (gap px apart). */
    private static JPanel hrow(int gap, JComponent first, JComponent... rest) {
        JPanel p = new JPanel(new BorderLayout(gap, 0));
        p.add(first, BorderLayout.CENTER);
        p.add(group(gap, rest), BorderLayout.EAST);
        return p;
    }

    /** Components side by side at their own size, gap px apart. */
    private static JPanel group(int gap, JComponent... cs) {
        JPanel r = new JPanel();
        r.setLayout(new BoxLayout(r, BoxLayout.X_AXIS));
        for (int i = 0; i < cs.length; i++) {
            if (i > 0) r.add(javax.swing.Box.createHorizontalStrut(gap));
            r.add(cs[i]);
        }
        return r;
    }

    private static JPanel border(JComponent left, JPanel right) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        p.add(left, BorderLayout.CENTER);
        p.add(right, BorderLayout.EAST);
        return p;
    }

    /** "Label  [component]" with a fixed label column; optional trailing text. */
    private static JPanel labeled(String label, JComponent c, boolean stretch, String after) {
        JPanel p = new JPanel(new BorderLayout(10, 0));
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(80, 24));
        p.add(l, BorderLayout.WEST);
        if (stretch) p.add(c, BorderLayout.CENTER);
        else {
            JPanel w = new JPanel(new BorderLayout(8, 0));
            w.add(c, BorderLayout.WEST);
            if (after != null) w.add(new JLabel(after), BorderLayout.CENTER);
            p.add(w, BorderLayout.CENTER);
        }
        return p;
    }

    /** Same inner padding on every text button of the sidebar (the "+" keeps its own). */
    private static void padButtons(Container c) {
        for (Component k : c.getComponents()) {
            if (k instanceof AbstractButton b && !(k instanceof JCheckBox) && !"+".equals(b.getText())) b.setMargin(new Insets(5, 12, 5, 12));
            if (k instanceof Container cc) padButtons(cc);
        }
    }

    private static JPanel toggleRow(String label, Switch sw, String tip) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        JLabel l = new JLabel(label);
        p.add(l, BorderLayout.WEST);
        p.add(sw, BorderLayout.EAST);
        sw.getAccessibleContext().setAccessibleName(label);
        if (tip != null) { l.setToolTipText(tip); sw.setToolTipText(tip); }
        return p;
    }

    private void styleList(JList<Manual> l) {
        l.setBorder(BorderFactory.createLineBorder(sep()));
        l.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> jl, Object v, int i, boolean sel, boolean foc) {
                JLabel c = (JLabel) super.getListCellRendererComponent(jl, v, i, sel, foc);
                Manual m = (Manual) v;
                String flat = m.text().replace("\n", " / ");
                String t = m.isMask() ? "(masked)" : flat.length() > 28 ? flat.substring(0, 25) + "..." : flat; // never echo masked text
                String where = m.hidden() ? "-" : m.multiLine() ? (m.line0() + 1) + "-" + (m.line1() + 1) : String.valueOf(m.line0() + 1);
                c.setText((m.request() ? "Req" : "Res") + "  line" + (m.multiLine() ? "s " : " ") + where + "  \"" + t + "\"  "
                        + (m.isMask() ? "MASK" : m.isCollapse() ? "COLLAPSE" : m.rgb() < 0 ? "default" : String.format("#%06X", m.rgb()))
                        + (m.isMask() || m.isCollapse() ? "" : "  w" + m.width()) + (m.hidden() ? "  (hidden)" : ""));
                c.setToolTipText(c.getText());
                if (m.hidden() && !sel) c.setForeground(UIManager.getColor("Label.disabledForeground"));
                return c;
            }
        });
    }

    /** Selecting in one list clears the other, then repaints the pane highlights (the selected one is drawn dashed). */
    private void wireList(JList<Manual> me, JList<Manual> other) {
        me.addListSelectionListener(e -> {
            if (updating) return;
            if (!me.isSelectionEmpty()) { updating = true; other.clearSelection(); updating = false; }
            paintHighlights(0);
            paintHighlights(1);
        });
    }

    /**
     * Vertical stack of sidebar rows: full width, natural height, each row its own gap above. Not a GridBagLayout: that one switches
     * the whole column to minimum sizes as soon as one row is wider than the viewport (bigger fonts), collapsing every row to nothing.
     */
    private static final class Col extends JPanel implements Scrollable {
        private static final String GAP_KEY = "col.gap";

        Col() {
            super(new LayoutManager() {
                @Override public void addLayoutComponent(String n, Component c) { }
                @Override public void removeLayoutComponent(Component c) { }
                @Override public Dimension preferredLayoutSize(Container p) {
                    int w = 0, h = 0;
                    for (Component c : p.getComponents()) {
                        if (!c.isVisible()) continue;
                        Dimension d = c.getPreferredSize();
                        w = Math.max(w, d.width);
                        h += gap(c) + d.height;
                    }
                    Insets in = p.getInsets();
                    return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
                }
                @Override public Dimension minimumLayoutSize(Container p) { return new Dimension(0, preferredLayoutSize(p).height); }
                @Override public void layoutContainer(Container p) {
                    Insets in = p.getInsets();
                    int y = in.top, w = p.getWidth() - in.left - in.right;
                    for (Component c : p.getComponents()) {
                        if (!c.isVisible()) continue;
                        y += gap(c);
                        int h = c.getPreferredSize().height;
                        c.setBounds(in.left, y, Math.max(0, w), h);
                        y += h;
                    }
                }
                private int gap(Component c) { return c instanceof JComponent j && j.getClientProperty(GAP_KEY) instanceof Integer g ? g : 0; }
            });
        }

        private boolean first = true;

        /** Rule (except above the first section) and a bold heading. */
        void section(String title) {
            if (!first) {
                add(new JSeparator(), 18);
                add(heading(title), 14);
            } else add(heading(title), 0);
            first = false;
        }

        void add(JComponent c, int topGap) {
            c.putClientProperty(GAP_KEY, topGap);
            super.add(c);
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 120; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** Row of exclusive toggle buttons; the selected one is filled with the accent colour. */
    private static final class Segmented<T> extends JPanel {
        private final List<T> vals;
        private final List<JToggleButton> btns = new ArrayList<>();
        private T cur;
        private Runnable change = () -> { };

        Segmented(List<T> vals, int cols, T initial) {
            super(new GridLayout(0, cols, 3, 3));
            this.vals = vals;
            ButtonGroup g = new ButtonGroup();
            for (T v : vals) {
                JToggleButton b = new JToggleButton(String.valueOf(v)) { // own background: the selected colour must not depend on the L&F
                    @Override protected void paintComponent(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        Color base = orElse(UIManager.getColor("Button.background"), Color.LIGHT_GRAY);
                        g2.setColor(isSelected() ? ACCENT : isRolloverEnabled() && getModel().isRollover() ? base.brighter() : base);
                        g2.fillRoundRect(0, 0, getWidth(), getHeight(), 6, 6);
                        g2.setColor(isSelected() ? ACCENT : sep());
                        g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                        g2.dispose();
                        super.paintComponent(g);
                    }
                };
                b.setContentAreaFilled(false);
                b.setFocusPainted(false);
                b.setRolloverEnabled(true);
                b.addItemListener(e -> paint(b));
                b.addActionListener(e -> { cur = v; change.run(); });
                g.add(b);
                btns.add(b);
                add(b);
            }
            set(initial);
        }

        void onChange(Runnable r) { change = r; }

        T get() { return cur; }

        /** Selects without firing the change listener. */
        void set(T v) {
            cur = v;
            for (int i = 0; i < vals.size(); i++) btns.get(i).setSelected(vals.get(i).equals(v));
        }

        private static void paint(JToggleButton b) {
            b.setForeground(b.isSelected() ? ON_ACCENT : UIManager.getColor("Button.foreground"));
        }
    }

    /** On/off switch (a check box underneath, so selection, actions and accessibility work as usual). */
    private static final class Switch extends JCheckBox {
        Switch(boolean on) {
            super("", on);
            setOpaque(false);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override public Dimension getPreferredSize() { return new Dimension(42, 24); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = 38, h = 20, x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
            g2.setColor(isSelected() ? ACCENT : new Color(0x6B6B6B));
            g2.fillRoundRect(x, y, w, h, h, h);
            g2.setColor(isSelected() ? ON_ACCENT : Color.WHITE);
            g2.fillOval(isSelected() ? x + w - h + 3 : x + 3, y + 3, h - 6, h - 6);
            if (hasFocus()) { g2.setColor(ACCENT); g2.drawRoundRect(x - 2, y - 2, w + 3, h + 3, h + 4, h + 4); }
            g2.dispose();
        }
    }

    /** Line numbers (one per displayed row, removed header rows included) next to a pane. */
    private final class Gutter extends JComponent {
        private final int side;

        Gutter(int side) { this.side = side; }

        @Override public Dimension getPreferredSize() {
            int n = disp[side] == null ? 1 : disp[side].rows.size();
            return new Dimension(getFontMetrics(panes[side].getFont()).stringWidth(String.valueOf(Math.max(n, 99))) + 18, 1);
        }

        @Override protected void paintComponent(Graphics g) {
            g.setColor(panes[side].getBackground());
            g.fillRect(0, 0, getWidth(), getHeight());
            Display d = disp[side];
            if (d == null) return;
            g.setFont(panes[side].getFont());
            g.setColor(orElse(UIManager.getColor("Label.disabledForeground"), Color.GRAY));
            FontMetrics fm = g.getFontMetrics();
            Rectangle clip = g.getClipBounds();
            try {
                for (int r = 0; r < d.rows.size(); r++) {
                    Rectangle2D a = panes[side].modelToView2D(d.rowStart(r));
                    if (a == null || a.getY() + a.getHeight() < clip.y) continue;
                    if (a.getY() > clip.y + clip.height) break;
                    String num = String.valueOf(r + 1);
                    g.drawString(num, getWidth() - 8 - fm.stringWidth(num), (int) (a.getY() + (a.getHeight() - fm.getHeight()) / 2) + fm.getAscent());
                }
            } catch (BadLocationException ignored) {
                // positions come from the same document
            }
        }
    }

    // ---------- state -> view

    private Settings.Mode mode() { return modeSeg.get(); }

    private void arrange() {
        paneArea.removeAll();
        JPanel a = titled("Request", 0), b = titled("Response", 1);
        switch (mode()) {
            case REQUEST -> paneArea.add(a);
            case RESPONSE -> paneArea.add(b);
            case SIDE -> { JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, a, b); sp.setResizeWeight(0.5); paneArea.add(sp); }
            case STACKED -> { JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, a, b); sp.setResizeWeight(0.5); paneArea.add(sp); }
        }
        paneArea.revalidate();
        paneArea.repaint();
    }

    private JPanel titled(String t, int i) {
        JLabel l = new JLabel(t);
        l.setFont(l.getFont().deriveFont(Font.BOLD, l.getFont().getSize2D() + 2f));
        l.setBorder(BorderFactory.createEmptyBorder(6, 8, 4, 8));
        JPanel p = new JPanel(new BorderLayout());
        p.add(l, BorderLayout.NORTH);
        p.add(scrolls[i], BorderLayout.CENTER);
        p.setPreferredSize(new Dimension(420, 260));
        return p;
    }

    /** Panes only, or panes above the rendered preview. */
    private void layoutCenter() {
        center.removeAll();
        if (previewBtn.isSelected()) {
            JSplitPane v = new JSplitPane(JSplitPane.VERTICAL_SPLIT, paneArea, preview);
            v.setResizeWeight(0.6);
            center.add(v);
            scheduleImage();
        } else center.add(paneArea);
        center.revalidate();
        center.repaint();
    }

    private void updateColorBtn() {
        colorBtn.setText(rgb < 0 ? "Color: default" : String.format("Color: #%06X", rgb));
        colorBtn.setForeground(rgb < 0 ? UIManager.getColor("Button.foreground") : new Color(rgb));
    }

    // ---------- headers to hide (per side, this capture only)

    private String profileHeaders() { return String.join("\n", lines(String.join("\n", s.removeHeaders))); }

    private static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        for (String l : text.split("\\R")) if (!l.isBlank()) out.add(l.trim());
        return out;
    }

    /** null when the text equals the profile list (the profile keeps applying), else the list for this capture. */
    private List<String> hideOverride(String text) {
        List<String> l = lines(text);
        return l.equals(lines(profileHeaders())) ? null : l;
    }

    private void loadHdrArea() {
        Scope sc = hdrScope.get();
        String t = sc == Scope.REQUEST ? hdr[0] : sc == Scope.RESPONSE ? hdr[1] : hdr[0];
        if (sc == Scope.BOTH && !hdr[0].equals(hdr[1])) { // sides differ: show the union, applied only once edited
            List<String> u = lines(hdr[0]);
            for (String l : lines(hdr[1])) if (!u.contains(l)) u.add(l);
            t = String.join("\n", u);
        }
        loadingHdr = true;
        hdrArea.setText(t);
        loadingHdr = false;
    }

    private void hdrEdited() {
        if (loadingHdr) return;
        Scope sc = hdrScope.get();
        if (sc != Scope.RESPONSE) hdr[0] = hdrArea.getText();
        if (sc != Scope.REQUEST) hdr[1] = hdrArea.getText();
        docDebounce.restart();
    }

    private void syncOverrides() {
        ov.applyRules = rulesSw.isSelected();
        ov.mask = maskSw.isSelected() == s.maskEnabled ? null : maskSw.isSelected();
        ov.pretty = prettySw.isSelected() == s.prettyJson ? null : prettySw.isSelected();
        ov.status = infoSw.isSelected() == s.showStatus ? null : infoSw.isSelected();
        ov.timestamp = tsSw.isSelected();
        ov.hideReq = hideOverride(hdr[0]);
        ov.hideRes = hideOverride(hdr[1]);
        ov.manual.clear();
        ov.manual.addAll(mm.list());
    }

    private void optionsChanged() { refreshDocs(); }

    // ---------- template (profile)

    private void resetToTemplate() {
        imgW.setValue(s.width);
        scaleSeg.set(new Scale(s.scale));
        rowsSp.setValue(s.maxBodyLines);
        modeSeg.set(s.mode);
        styleBox.setSelectedItem(s.hlStyle);
        maskSw.setSelected(s.maskEnabled);
        prettySw.setSelected(s.prettyJson);
        infoSw.setSelected(s.showStatus);
        urlSw.setSelected(s.showUrl);
        tsSw.setSelected(false);
        hdr[0] = hdr[1] = profileHeaders();
        ov.resetHeaders();
        loadHdrArea();
        arrange();
        refreshDocs();
        setStatus("Back to the settings of profile " + profile + ".", false);
    }

    private void updateTemplate() {
        s.width = (Integer) imgW.getValue();
        s.scale = scaleSeg.get().k();
        s.maxBodyLines = (Integer) rowsSp.getValue();
        s.mode = mode();
        s.hlStyle = (Shapes.Style) styleBox.getSelectedItem();
        s.maskEnabled = maskSw.isSelected();
        s.prettyJson = prettySw.isSelected();
        s.showStatus = infoSw.isSelected();
        s.showUrl = urlSw.isSelected();
        boolean same = lines(hdr[0]).equals(lines(hdr[1]));
        if (same) s.removeHeaders = lines(hdr[0]);
        persist.run();
        refreshDocs();
        setStatus("Profile " + profile + " updated" + (same ? "." : " (the headers were not saved: request and response lists differ, a profile has one list)."), !same);
        log.accept("profile " + profile + " updated from the screenshot mode window");
    }

    // ---------- model <-> view

    private static boolean redaction(Manual m) { return m.isMask() || m.isCollapse(); }

    private List<Manual> selectedManuals() {
        List<Manual> l = new ArrayList<>(list.getSelectedValuesList());
        l.addAll(redList.getSelectedValuesList());
        return l;
    }

    private Manual selectedManual() {
        Manual m = list.getSelectedValue();
        return m != null ? m : redList.getSelectedValue();
    }

    private void selectManual(Manual m) { (redaction(m) ? redList : list).setSelectedValue(m, true); }

    private void removeSelected(JList<Manual> l) {
        List<Integer> ids = new ArrayList<>();
        for (Manual m : l.getSelectedValuesList()) ids.add(m.id());
        mm.remove(ids);
        refreshDocs();
    }

    private void clearAll(DefaultListModel<Manual> model) {
        List<Integer> ids = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) ids.add(model.get(i).id());
        mm.remove(ids);
        refreshDocs();
    }

    private static void reselect(JList<Manual> l, DefaultListModel<Manual> model, List<Integer> ids) {
        int[] idx = new int[model.size()];
        int n = 0;
        for (int i = 0; i < model.size(); i++) if (ids.contains(model.get(i).id())) idx[n++] = i;
        l.setSelectedIndices(java.util.Arrays.copyOf(idx, n));
    }

    /** Re-prepares both messages with the current overrides and manual highlights and refreshes panes, lists and preview. */
    private void refreshDocs() {
        docDebounce.stop();
        syncOverrides();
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
        hdrInfo.setText(hdrSummary());
        List<Integer> sel = new ArrayList<>();
        for (Manual m : selectedManuals()) sel.add(m.id());
        updating = true;
        listModel.clear();
        redModel.clear();
        for (Manual m : mm.list()) (redaction(m) ? redModel : listModel).addElement(m);
        reselect(list, listModel, sel);
        reselect(redList, redModel, sel);
        updating = false;
        noHl.setVisible(listModel.isEmpty());
        list.setVisible(!listModel.isEmpty());
        noRed.setVisible(redModel.isEmpty());
        redList.setVisible(!redModel.isEmpty());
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
        Point keep = scrolls[i].getViewport().getViewPosition();
        Color fg = textFg();
        p.setBackground(textBg());
        p.setForeground(fg);
        StyledDocument sd = new DefaultStyledDocument();
        if (d == null) {
            try { sd.insertString(0, i == 0 ? "(no request)" : "(no response)", null); } catch (BadLocationException ignored) { }
            p.setDocument(sd);
            gutters[i].revalidate();
            gutters[i].repaint();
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
        SimpleAttributeSet hang = new SimpleAttributeSet(); // wrapped rows line up with the text, not with the 2 char marker
        float w = p.getFontMetrics(p.getFont()).charWidth(' ') * Display.PREFIX;
        StyleConstants.setLeftIndent(hang, w);
        StyleConstants.setFirstLineIndent(hang, -w);
        sd.setParagraphAttributes(0, sd.getLength(), hang, false);
        p.setDocument(sd);
        p.setCaretPosition(0);
        gutters[i].revalidate();
        gutters[i].repaint();
        SwingUtilities.invokeLater(() -> scrolls[i].getViewport().setViewPosition(keep)); // keep the scroll position across refreshes
    }

    private static Color textFg() { return orElse(UIManager.getColor("TextPane.foreground"), UIManager.getColor("Label.foreground")); }

    private static Color textBg() { return orElse(UIManager.getColor("TextPane.background"), UIManager.getColor("Panel.background")); }

    /** "Request: 4 hidden, 5 shown | Response: 2 hidden, 4 shown" for the current header lists. */
    private String hdrSummary() {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            if (docs[i] == null) continue;
            long shown = docs[i].lines.stream().filter(l -> l.hdr > 0).count();
            parts.add((i == 0 ? "Request: " : "Response: ") + docs[i].removed.size() + " hidden, " + shown + " shown");
        }
        return parts.isEmpty() ? " " : "<html>" + String.join("<br>", parts) + "</html>";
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
            for (Manual m : selectedManuals()) selIds.add(m.id());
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

    /** Editor kit that wraps long lines at any character (no minimum width), so nothing is ever cut off or needs sideways scrolling. */
    private static final class WrapKit extends StyledEditorKit {
        private final ViewFactory base = super.getViewFactory();

        @Override public ViewFactory getViewFactory() {
            return elem -> {
                View v = base.create(elem);
                if (v instanceof LabelView) {
                    return new LabelView(elem) {
                        @Override public float getMinimumSpan(int axis) { return axis == View.X_AXIS ? 0 : super.getMinimumSpan(axis); }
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

        /** One row per visual line of the text range [s,e): a line wrapped by the pane gives several. */
        private static void rowsOf(JTextComponent c, int s, int e, List<Shapes.Row> out) throws BadLocationException {
            if (e <= s) return;
            FontMetrics fm = c.getFontMetrics(c.getFont());
            String txt = c.getDocument().getText(s, e - s);
            Rectangle2D st = c.modelToView2D(s);
            if (st == null) return;
            double x0 = st.getX(), y0 = st.getY(), h = st.getHeight();
            for (int p = s + 1; p <= e; p++) {
                Rectangle2D q = c.modelToView2D(p);
                if (q == null || Math.abs(q.getY() - y0) <= 1) continue;
                double x1 = c.modelToView2D(p - 1).getX() + fm.charWidth(txt.charAt(p - 1 - s)); // right edge of the last char on the row
                out.add(new Shapes.Row(x0, Math.max(x0 + 2, x1), y0, y0 + h - 1));
                x0 = q.getX(); y0 = q.getY(); h = q.getHeight();
            }
            Rectangle2D end = c.modelToView2D(e);
            if (end != null && Math.abs(end.getY() - y0) <= 1 && end.getX() > x0 + 0.5) out.add(new Shapes.Row(x0, Math.max(x0 + 2, end.getX()), y0, y0 + h - 1));
        }

        @Override public void paint(Graphics g, int p0, int p1, Shape bounds, JTextComponent c) {
            try {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                List<Shapes.Row> rows = new ArrayList<>();
                if (fillOnly) { // rule highlight: translucent fill, one rect per visual row (a wrapped match has several)
                    rowsOf(c, p0, p1, rows);
                    g2.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 95));
                    for (Shapes.Row r : rows) g2.fill(new RoundRectangle2D.Double(r.x0(), r.top() + 1, r.x1() - r.x0(), r.bottom() - r.top() - 1, 4, 4));
                    g2.dispose();
                    return;
                }
                for (int[] r : ranges) rowsOf(c, r[0], r[1], rows);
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
        if (m != null) selectManual(m);
        else { list.clearSelection(); redList.clearSelection(); }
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
        rule.addActionListener(a -> { Manual mm0 = hasSel ? null : manualAt(side, off); if (mm0 != null) selectManual(mm0); saveAsRule(side); });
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
        Manual m = selectedManual();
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
        o.mode = mode();
        syncOverrides();
        o.overrides = ov;
        o.width = (Integer) imgW.getValue();
        o.scale = scaleSeg.get().k();
        o.maxBodyLines = (Integer) rowsSp.getValue();
        o.showUrl = urlSw.isSelected();
        o.style = (Shapes.Style) styleBox.getSelectedItem();
        o.highlightSelection = false;
        return o;
    }

    private void scheduleImage() { debounce.restart(); }

    /** Resulting total image width, including the side-by-side fallback to stacked. */
    private void updateHint() {
        int panes = (docs[0] != null ? 1 : 0) + (docs[1] != null ? 1 : 0);
        Plan p = Plan.of(s, (Integer) imgW.getValue(), Math.max(1, panes), mode());
        int k = scaleSeg.get().k();
        totalHint.setText(p.imageWidth() * k + " px wide, " + 96 * k + " dpi" + (p.fellBack() ? " (stacked: too wide for side by side)" : ""));
    }

    private void renderImage() {
        if (!previewBtn.isSelected()) return;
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

    /** "2,027 bytes | 1270ms" for the response, like the Caido footer. */
    private String metricsText() {
        if (res == null || res.length == 0) return " ";
        String ms = ctx.getOrDefault("elapsed", "").replace(" ", "");
        return String.format(java.util.Locale.ROOT, "%,d bytes", res.length) + (ms.isEmpty() ? "" : " | " + ms);
    }

    private void setStatus(String t, boolean warn) {
        status.setText(t);
        status.setForeground(warn ? ERR : UIManager.getColor("Label.foreground"));
    }
}
