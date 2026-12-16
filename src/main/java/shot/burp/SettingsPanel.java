package shot.burp;

import shot.core.*;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The "Burp Screenshot" suite tab. A fixed bar (profiles, import/export, save/reset) sits above four sub-tabs:
 * Output (layout, image, side by side, text copy), Header (removal list, shared file), Highlight (rules, appearance,
 * masking) and Test Preview (regex tester and live preview).
 */
final class SettingsPanel extends JPanel {
    private final ScreenshotExtension ext;
    private boolean loading;

    private final JComboBox<String> profileBox = new JComboBox<>();
    // output
    private final Settings.Mode[] modes = Settings.Mode.values();
    private final JRadioButton[] modeBtns = new JRadioButton[modes.length];
    private final JComboBox<Settings.Format> format = new JComboBox<>(Settings.Format.values());
    private final JComboBox<Settings.Theme> theme = new JComboBox<>(Settings.Theme.values());
    private final JCheckBox clip = new JCheckBox("Copy image to clipboard"), save = new JCheckBox("Save image to file");
    private final JTextField outDir = new JTextField(24), template = new JTextField(24), watermark = new JTextField(24),
            captionTpl = new JTextField(24);
    private final JCheckBox embed = new JCheckBox("Copy a notes embed (![[file]] + caption) instead of the image; needs \"Save image to file\"");
    private final JLabel figureLbl = new JLabel();
    // image
    private final JSpinner width = spin(900, Settings.MIN_WIDTH, Settings.MAX_WIDTH), fontSize = spin(13, 6, 72), padding = spin(14, 8, 200), maxBody = spin(40, 0, 100000);
    private final JComboBox<String> font = new JComboBox<>(new String[]{"Consolas", "Monospaced", "Courier New", "Menlo", "DejaVu Sans Mono", "JetBrains Mono"});
    private final JCheckBox wrap = new JCheckBox("Wrap long lines (off: truncate with ...)");
    private final JCheckBox prettyJson = new JCheckBox("Pretty-print JSON, XML and HTML bodies"), colorJson = new JCheckBox("Color JSON tokens"),
            showLabels = new JCheckBox("Title bars"), showStatus = new JCheckBox("Status line on the response bar (HTTP 200 OK, 1.2 KB, 85 ms)"),
            showUrl = new JCheckBox("Complete URL bar above the panes (https://host:443/path?query)");
    private final JSpinner scale = spin(2, 1, Settings.MAX_SCALE);
    private final JCheckBox callouts = new JCheckBox("Numbered badges on highlights"), calloutLegend = new JCheckBox("Legend strip under the image (rule or selection text per badge)");
    private final JTextField quickWidths = new JTextField(20), reqLabel = new JTextField(10), resLabel = new JTextField(10);
    // side by side
    private final JSpinner ratio = spin(50, 20, 80), gap = spin(1, 0, 200), maxTotal = spin(2400, 0, 20000);
    private final JCheckBox stretch = new JCheckBox("Both panes share the same height (off: separate cards)");
    // text copy
    private final JComboBox<TextCopy.Format> textFormat = new JComboBox<>(TextCopy.Format.values());
    private final JCheckBox textHeadings = new JCheckBox("Headings (## Request / ## Response, Markdown only)"),
            textProcess = new JCheckBox("Apply header removal, masks and JSON pretty-print (as in the image)"),
            textTruncate = new JCheckBox("Truncate bodies to the max body lines");
    // header
    private final JTextArea remove = new JTextArea(10, 40);
    private final JTextField sharedFile = new JTextField(24);
    // highlight
    private final RulesPanel rulesPanel = new RulesPanel();
    private final JTextField borderColor = new JTextField(8);
    private final JSpinner borderW = spin(2, 1, 20);
    private final JCheckBox rounded = new JCheckBox("Rounded borders");
    private final JComboBox<Shapes.Style> hlStyle = new JComboBox<>(Shapes.Style.values());
    private final JCheckBox maskOn = new JCheckBox("Mask regex matches with a solid bar");
    private final JTextArea maskPats = new JTextArea(5, 40);
    private final TesterPanel tester;

    SettingsPanel(ScreenshotExtension ext) {
        super(new BorderLayout());
        this.ext = ext;
        font.setEditable(true);

        // ---- fixed area: profiles and save/reset, visible on every sub-tab
        profileBox.setPrototypeDisplayValue("a long profile name here");
        profileBox.addActionListener(a -> { // switching discards unsaved form edits
            if (loading || profileBox.getSelectedItem() == null) return;
            ext.profiles().setActive((String) profileBox.getSelectedItem());
            ext.persist();
            load(ext.settings());
        });
        JButton pNew = new JButton("New"), pDup = new JButton("Duplicate"), pRen = new JButton("Rename"), pDel = new JButton("Delete"),
                imp = new JButton("Import..."), exp = new JButton("Export..."), saveB = new JButton("Save settings"), reset = new JButton("Reset to defaults");
        pNew.addActionListener(a -> newProfile(new Settings(), "New profile"));
        pDup.addActionListener(a -> newProfile(collect(false), ext.profiles().activeName() + " copy"));
        pRen.addActionListener(a -> {
            String n = JOptionPane.showInputDialog(this, "New name", ext.profiles().activeName());
            if (n != null && !ext.profiles().rename(ext.profiles().activeName(), n)) JOptionPane.showMessageDialog(this, "Name is empty or already used.");
            ext.persist();
            refreshProfiles();
        });
        pDel.addActionListener(a -> {
            if (JOptionPane.showConfirmDialog(this, "Delete profile " + ext.profiles().activeName() + "?", "Burp Screenshot",
                    JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            if (!ext.profiles().delete(ext.profiles().activeName())) JOptionPane.showMessageDialog(this, "The last profile cannot be deleted.");
            ext.persist();
            refreshProfiles();
            load(ext.settings());
        });
        imp.addActionListener(a -> onImport());
        exp.addActionListener(a -> onExport());
        saveB.addActionListener(a -> onSave());
        reset.addActionListener(a -> load(new Settings()));
        JPanel r1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3)), r2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        r1.add(new JLabel("Profile:")); r1.add(profileBox);
        for (JButton b : new JButton[]{pNew, pDup, pRen, pDel, imp, exp}) r1.add(b);
        r2.add(saveB); r2.add(reset);
        r2.add(new JLabel("Save writes the form into the selected profile; the quick action and the capture dialog use it."));
        JPanel r3 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        JTextField hotkeyField = new JTextField(ext.hotkey(), 14);
        hotkeyField.setEditable(false);
        hotkeyField.setToolTipText("Click, then press the combination (at least one of Ctrl, Alt, Shift or Meta plus a key)");
        hotkeyField.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override public void keyPressed(java.awt.event.KeyEvent e) {
                int k = e.getKeyCode();
                if (k == java.awt.event.KeyEvent.VK_CONTROL || k == java.awt.event.KeyEvent.VK_ALT || k == java.awt.event.KeyEvent.VK_SHIFT
                        || k == java.awt.event.KeyEvent.VK_META || e.getModifiersEx() == 0) return;
                String c = (e.isControlDown() ? "Ctrl+" : "") + (e.isAltDown() ? "Alt+" : "") + (e.isShiftDown() ? "Shift+" : "")
                        + (e.isMetaDown() ? "Meta+" : "") + java.awt.event.KeyEvent.getKeyText(k);
                hotkeyField.setText(c);
                e.consume();
            }
        });
        JButton hotkeyApply = new JButton("Apply");
        hotkeyApply.addActionListener(a -> {
            String err = ext.setHotkey(hotkeyField.getText().trim());
            if (err != null) { hotkeyField.setText(ext.hotkey()); JOptionPane.showMessageDialog(this, "Hotkey not accepted by Burp: " + err); }
        });
        r3.add(new JLabel("Screenshot mode hotkey:")); r3.add(hotkeyField); r3.add(hotkeyApply);
        r3.add(new JLabel("Click the field and press the combination, then Apply. Opens the screenshot mode for the selected message."));
        JPanel top = new JPanel(new GridLayout(3, 1));
        top.setBorder(BorderFactory.createTitledBorder("Profile"));
        top.add(r1); top.add(r2); top.add(r3);
        add(top, BorderLayout.NORTH);

        // ---- Output tab
        JPanel out = section("Output");
        ButtonGroup bg = new ButtonGroup();
        JPanel modeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        for (int i = 0; i < modes.length; i++) {
            JRadioButton rb = new JRadioButton(modes[i].toString());
            modeBtns[i] = rb;
            bg.add(rb);
            JLabel ic = new JLabel(new LayoutIcon(modes[i]));
            ic.setForeground(UIManager.getColor("Label.foreground"));
            ic.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            ic.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { rb.doClick(); } });
            JPanel one = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            one.add(ic); one.add(rb);
            modeRow.add(one);
        }
        row(out, "Layout", modeRow);
        row(out, "Image format", format); row(out, "Theme", theme);
        row(out, "", clip); row(out, "", save);
        row(out, "Folder", withButton(outDir, browse(outDir, JFileChooser.DIRECTORIES_ONLY)));
        row(out, "File name ({date} {time} {host} {method} {path})", template);
        row(out, "Caption (same placeholders)", watermark);
        JButton resetFig = new JButton("Reset counter to 1");
        resetFig.addActionListener(a -> { ext.settings().figureCounter = 1; ext.persist(); figureLbl.setText("Next figure number: 1"); });
        JPanel figRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        figRow.add(figureLbl); figRow.add(resetFig);
        row(out, "", embed);
        row(out, "Notes caption ({n} figure number, {host} {method} {path} ...)", captionTpl);
        row(out, "", figRow);

        JPanel img = section("Image");
        row(img, "Width (px per message)", width); row(img, "Quick widths (px, comma-separated)", quickWidths); row(img, "Font", font); row(img, "Font size", fontSize); row(img, "Padding (px)", padding);
        row(img, "", wrap); row(img, "Max body lines (0 = all)", maxBody);
        row(img, "Image scale (x pixels, 96 x scale dpi; 2 = sharp in Word/PDF)", scale);
        row(img, "", callouts); row(img, "", calloutLegend);
        row(img, "", prettyJson); row(img, "", colorJson);
        JPanel labels = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        labels.add(showLabels); labels.add(new JLabel("Request")); labels.add(reqLabel); labels.add(new JLabel("Response")); labels.add(resLabel);
        row(img, "", labels); row(img, "", showStatus); row(img, "", showUrl);

        JPanel sbs = section("Side by side");
        row(sbs, "Request share (% of 2 x width)", ratio); row(sbs, "Gap (px)", gap); row(sbs, "", stretch);
        row(sbs, "Stack instead above (px, 0 = never)", maxTotal);

        JPanel txt = section("Text copy (context menu: Copy as text)");
        row(txt, "Format", textFormat); row(txt, "", textHeadings); row(txt, "", textProcess); row(txt, "", textTruncate);

        // ---- Header tab
        JPanel hd = new JPanel(new BorderLayout(0, 6));
        hd.setBorder(BorderFactory.createTitledBorder("Header"));
        JPanel rmv = new JPanel(new BorderLayout(0, 2));
        rmv.add(new JLabel("Remove these headers (one per line; * wildcard, or re:<regex>; case-insensitive; # = comment)"), BorderLayout.NORTH);
        JScrollPane rs = new JScrollPane(remove);
        rs.setPreferredSize(new Dimension(500, 200));
        rmv.add(rs, BorderLayout.CENTER);
        hd.add(rmv, BorderLayout.CENTER);
        JButton create = new JButton("Create sample if absent");
        create.addActionListener(a -> {
            try {
                if (sharedFile.getText().isBlank()) throw new IllegalArgumentException("Set a path first");
                JOptionPane.showMessageDialog(this, HeaderFilter.createSample(sharedFile.getText()) ? "Sample file created." : "File already exists, left untouched.");
            } catch (Exception ex) { JOptionPane.showMessageDialog(this, "Failed: " + ex.getMessage(), "Burp Screenshot", JOptionPane.ERROR_MESSAGE); }
        });
        JPanel shBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        shBtns.add(browse(sharedFile, JFileChooser.FILES_ONLY)); shBtns.add(create);
        JPanel shRow = new JPanel(new BorderLayout(6, 0));
        shRow.add(sharedFile, BorderLayout.CENTER);
        shRow.add(shBtns, BorderLayout.EAST);
        JPanel shp = new JPanel(new BorderLayout(0, 2));
        shp.add(new JLabel("Shared headers file ({\"headers\": [...]}, re-read on every screenshot, applied in addition)"), BorderLayout.NORTH);
        shp.add(shRow, BorderLayout.CENTER);
        hd.add(shp, BorderLayout.SOUTH);

        // ---- Highlight tab
        JPanel hl = new JPanel(new BorderLayout());
        hl.setBorder(BorderFactory.createTitledBorder("Rules (red border by default; scope LINE = start and header lines)"));
        hl.add(rulesPanel);
        rulesPanel.defaultColor = () -> borderColor.getText();
        JPanel look = section("Appearance");
        JButton pick = new JButton("Pick...");
        pick.addActionListener(a -> {
            Color c = JColorChooser.showDialog(this, "Default highlight color", new Color(Highlighter.parseColor(borderColor.getText(), 0xE02020)));
            if (c != null) borderColor.setText(String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue()));
        });
        row(look, "Default color", withButton(borderColor, pick)); row(look, "Border width (px)", borderW); row(look, "", rounded);
        row(look, "Multi-line style", hlStyle);
        JPanel mk = new JPanel(new BorderLayout(0, 4));
        mk.setBorder(BorderFactory.createTitledBorder("Masking (regex per line; the matched text is replaced by a solid bar)"));
        mk.add(maskOn, BorderLayout.NORTH);
        JScrollPane ms = new JScrollPane(maskPats);
        ms.setPreferredSize(new Dimension(500, 90));
        mk.add(ms, BorderLayout.CENTER);

        // ---- Test Preview tab
        tester = new TesterPanel(() -> collect(false), rulesPanel::setCounts, ext::lastMessage);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Output", scroll(out, img, sbs, txt));
        tabs.addTab("Header", scroll(hd));
        tabs.addTab("Highlight", scroll(hl, look, mk));
        tabs.addTab("Test Preview", new JScrollPane(tester));
        tabs.addChangeListener(e -> { if (tabs.getSelectedIndex() == 3) tester.refresh(); });
        add(tabs, BorderLayout.CENTER);

        refreshProfiles();
        load(ext.settings());
        rulesPanel.onChange = tester::schedule;
        hook(tabs, tester::schedule); // any edit of any control refreshes the tester (debounced, only while it is showing)
        addHierarchyListener(e -> { if (isShowing() && !loading) tester.updateLastState(); });
    }

    // ---------- layout helpers

    private static JSpinner spin(int v, int min, int max) {
        JSpinner s = new JSpinner(new SpinnerNumberModel(v, min, max, 1));
        ((JSpinner.DefaultEditor) s.getEditor()).getTextField().setColumns(6);
        return s;
    }

    private static JPanel section(String title) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        return p;
    }

    /** Sections stacked at the top of a scroll pane, full width. */
    private static JScrollPane scroll(JPanel... sections) {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        for (JPanel p : sections) {
            p.setAlignmentX(Component.LEFT_ALIGNMENT);
            box.add(p);
        }
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.add(box, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(wrapper);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        sp.setBorder(null);
        return sp;
    }

    private static void row(JPanel p, String label, JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 6, 2, 6);
        g.anchor = GridBagConstraints.WEST;
        g.gridy = p.getComponentCount() / 2;
        g.gridx = 0;
        JLabel lbl = new JLabel(label);
        lbl.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8)); // a little slack so no label is clipped
        p.add(lbl, g);
        g.gridx = 1;
        g.weightx = 1;
        boolean fixed = c instanceof JSpinner || c instanceof JCheckBox || c instanceof JComboBox || c instanceof JButton;
        g.fill = fixed ? GridBagConstraints.NONE : GridBagConstraints.HORIZONTAL;
        if (c instanceof JTextField) c.setMinimumSize(new Dimension(160, c.getPreferredSize().height));
        p.add(c, g);
    }

    private static JPanel withButton(JComponent f, JComponent b) {
        JPanel p = new JPanel(new BorderLayout(6, 0));
        p.add(f, BorderLayout.CENTER);
        p.add(b, BorderLayout.EAST);
        return p;
    }

    private JButton browse(JTextField target, int mode) {
        JButton b = new JButton("Browse...");
        b.addActionListener(a -> {
            JFileChooser fc = new JFileChooser(target.getText().isBlank() ? null : new File(target.getText()));
            fc.setFileSelectionMode(mode);
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) target.setText(fc.getSelectedFile().getAbsolutePath());
        });
        return b;
    }

    /** Adds a change listener to every editable control below root. */
    private static void hook(Container root, Runnable r) {
        for (Component c : root.getComponents()) {
            if (c instanceof JTextComponent t) t.getDocument().addDocumentListener(new SimpleDoc(r));
            else if (c instanceof JSpinner s) s.addChangeListener(e -> r.run());
            else if (c instanceof JComboBox<?> cb) cb.addActionListener(e -> r.run());
            else if (c instanceof AbstractButton b) b.addActionListener(e -> r.run());
            if (c instanceof Container k && !(c instanceof JSpinner) && !(c instanceof JComboBox)) hook(k, r);
        }
    }

    // ---------- profiles

    private void refreshProfiles() {
        loading = true;
        profileBox.removeAllItems();
        for (String n : ext.profiles().names()) profileBox.addItem(n);
        profileBox.setSelectedItem(ext.profiles().activeName());
        loading = false;
    }

    private void newProfile(Settings s, String name) {
        String n = JOptionPane.showInputDialog(this, "Profile name", ext.profiles().uniqueName(name));
        if (n == null) return;
        n = ext.profiles().add(n, s);
        ext.profiles().setActive(n);
        ext.persist();
        refreshProfiles();
        load(ext.settings());
    }

    // ---------- form <-> settings

    private void load(Settings s) {
        loading = true;
        try {
            for (int i = 0; i < modes.length; i++) modeBtns[i].setSelected(modes[i] == s.mode);
            format.setSelectedItem(s.format); theme.setSelectedItem(s.theme);
            clip.setSelected(s.clipboard); save.setSelected(s.save);
            outDir.setText(s.outputDir); template.setText(s.filenameTemplate); watermark.setText(s.watermark);
            embed.setSelected(s.embedClipboard); captionTpl.setText(s.embedCaption); figureLbl.setText("Next figure number: " + s.figureCounter);
            scale.setValue(s.scale); callouts.setSelected(s.callouts); calloutLegend.setSelected(s.calloutLegend);
            quickWidths.setText(s.quickWidths); width.setValue(s.width); fontSize.setValue(s.fontSize); padding.setValue(s.padding); maxBody.setValue(s.maxBodyLines);
            font.setSelectedItem(s.fontFamily); wrap.setSelected(s.wrap);
            prettyJson.setSelected(s.prettyJson); colorJson.setSelected(s.colorJson); showLabels.setSelected(s.showLabels);
            reqLabel.setText(s.requestLabel); resLabel.setText(s.responseLabel); showStatus.setSelected(s.showStatus); showUrl.setSelected(s.showUrl);
            ratio.setValue(s.sideRatio); gap.setValue(s.sideGap); stretch.setSelected(s.sideStretch); maxTotal.setValue(s.maxTotalWidth);
            textFormat.setSelectedItem(s.textFormat); textHeadings.setSelected(s.textHeadings);
            textProcess.setSelected(s.textProcess); textTruncate.setSelected(s.textTruncate);
            remove.setText(String.join("\n", s.removeHeaders)); sharedFile.setText(s.sharedHeadersFile);
            rulesPanel.setRules(s.rules);
            borderColor.setText(s.borderColor); borderW.setValue(s.borderWidth); rounded.setSelected(s.rounded); hlStyle.setSelectedItem(s.hlStyle);
            maskOn.setSelected(s.maskEnabled); maskPats.setText(String.join("\n", s.maskPatterns));
        } finally {
            loading = false;
        }
        tester.schedule();
    }

    /** commit = finish cell edits and drop blank rules (saving); false = live values for the tester, rows kept aligned. */
    private Settings collect(boolean commit) {
        Settings s = new Settings();
        for (int i = 0; i < modes.length; i++) if (modeBtns[i].isSelected()) s.mode = modes[i];
        s.format = (Settings.Format) format.getSelectedItem(); s.theme = (Settings.Theme) theme.getSelectedItem();
        s.clipboard = clip.isSelected(); s.save = save.isSelected();
        s.outputDir = outDir.getText().trim(); s.filenameTemplate = template.getText().trim(); s.watermark = watermark.getText();
        s.embedClipboard = embed.isSelected(); s.embedCaption = captionTpl.getText(); s.figureCounter = ext.settings().figureCounter; // counter is owned by the captures
        s.scale = (Integer) scale.getValue(); s.callouts = callouts.isSelected(); s.calloutLegend = calloutLegend.isSelected();
        s.quickWidths = Settings.normalizeWidths(quickWidths.getText()); s.width = (Integer) width.getValue(); s.fontSize = (Integer) fontSize.getValue(); s.padding = (Integer) padding.getValue();
        s.maxBodyLines = (Integer) maxBody.getValue();
        s.fontFamily = String.valueOf(font.getEditor().getItem()).trim(); s.wrap = wrap.isSelected();
        s.prettyJson = prettyJson.isSelected(); s.colorJson = colorJson.isSelected(); s.showLabels = showLabels.isSelected();
        s.requestLabel = reqLabel.getText(); s.responseLabel = resLabel.getText(); s.showStatus = showStatus.isSelected(); s.showUrl = showUrl.isSelected();
        s.sideRatio = (Integer) ratio.getValue(); s.sideGap = (Integer) gap.getValue(); s.sideStretch = stretch.isSelected();
        s.maxTotalWidth = (Integer) maxTotal.getValue();
        s.textFormat = (TextCopy.Format) textFormat.getSelectedItem(); s.textHeadings = textHeadings.isSelected();
        s.textProcess = textProcess.isSelected(); s.textTruncate = textTruncate.isSelected();
        s.removeHeaders = lines(remove.getText()); s.sharedHeadersFile = sharedFile.getText().trim();
        s.rules = rulesPanel.rules(commit);
        s.borderColor = borderColor.getText().trim(); s.borderWidth = (Integer) borderW.getValue(); s.rounded = rounded.isSelected();
        s.hlStyle = (Shapes.Style) hlStyle.getSelectedItem();
        s.maskEnabled = maskOn.isSelected(); s.maskPatterns = lines(maskPats.getText());
        return s;
    }

    private static List<String> lines(String t) {
        List<String> l = new ArrayList<>();
        for (String x : t.split("\r?\n")) if (!x.isBlank()) l.add(x.strip());
        return l;
    }

    /** Returns an error description or null. */
    private static String validate(Settings s) {
        for (Rule r : s.rules) {
            String e = r.error();
            if (e != null) return "Invalid highlight regex: " + r.regex() + "\n" + e;
            if (!r.color().isEmpty() && Highlighter.parseColor(r.color(), -1) < 0) return "Invalid color (use #RRGGBB): " + r.color();
        }
        for (String m : s.maskPatterns) {
            try { Pattern.compile(m); } catch (RuntimeException e) { return "Invalid mask regex: " + m + "\n" + e.getMessage(); }
        }
        for (String h : s.removeHeaders) {
            try { if (!h.startsWith("#")) HeaderFilter.pattern(h); } catch (RuntimeException e) { return "Invalid header entry: " + h + "\n" + e.getMessage(); }
        }
        if (Highlighter.parseColor(s.borderColor, -1) < 0) return "Invalid default highlight color (use #RRGGBB): " + s.borderColor;
        if (s.outputDir.isEmpty() || s.filenameTemplate.isEmpty()) return "Folder and file name must not be empty.";
        return null;
    }

    // ---------- actions

    private void onSave() {
        Settings s = collect(true);
        String err = validate(s);
        if (err != null) { JOptionPane.showMessageDialog(this, err, "Burp Screenshot", JOptionPane.ERROR_MESSAGE); return; }
        ext.profiles().put(ext.profiles().activeName(), s);
        ext.persist();
        rulesPanel.setRules(s.rules); // blank rows dropped
        quickWidths.setText(s.quickWidths); // normalized: invalid entries dropped, defaults if empty
        JOptionPane.showMessageDialog(this, "Saved to profile " + ext.profiles().activeName() + ".", "Burp Screenshot", JOptionPane.INFORMATION_MESSAGE);
    }

    private void onExport() {
        Settings s = collect(true);
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(ext.profiles().activeName().replaceAll("[^A-Za-z0-9._-]+", "_") + ".json"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try { Files.writeString(fc.getSelectedFile().toPath(), s.toJson(), StandardCharsets.UTF_8); }
        catch (Exception e) { JOptionPane.showMessageDialog(this, "Export failed: " + e, "Burp Screenshot", JOptionPane.ERROR_MESSAGE); }
    }

    private void onImport() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            Settings s = Settings.fromJson(Files.readString(fc.getSelectedFile().toPath(), StandardCharsets.UTF_8));
            String err = validate(s);
            if (err != null) throw new IllegalArgumentException(err);
            String n = ext.profiles().add(fc.getSelectedFile().getName().replaceFirst("(?i)\\.json$", ""), s);
            ext.profiles().setActive(n);
            ext.persist();
            refreshProfiles();
            load(s);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Import failed: " + e.getMessage(), "Burp Screenshot", JOptionPane.ERROR_MESSAGE);
        }
    }
}
