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
 * The "Burp Screenshot" suite tab. Sections: Profiles, Output, Layout, Side by side, JSON and labels, Headers,
 * Highlights, Masking, Regex tester (collapsible), Obsidian. The action bar (save/reset/import/export) is always visible.
 */
final class SettingsPanel extends JPanel {
    private final ScreenshotExtension ext;
    private boolean loading;

    // profiles
    private final JComboBox<String> profileBox = new JComboBox<>();
    // output
    private final Settings.Mode[] modes = Settings.Mode.values();
    private final JRadioButton[] modeBtns = new JRadioButton[modes.length];
    private final JComboBox<Settings.Format> format = new JComboBox<>(Settings.Format.values());
    private final JComboBox<Settings.Theme> theme = new JComboBox<>(Settings.Theme.values());
    private final JCheckBox clip = new JCheckBox("Copy to clipboard"), save = new JCheckBox("Save to file"),
            selHl = new JCheckBox("Highlight the editor selection (exact occurrence)");
    private final JTextField outDir = new JTextField(34), template = new JTextField(34), watermark = new JTextField(34);
    // layout
    private final JSpinner width = spin(900, 200, 8000), fontSize = spin(13, 6, 72), padding = spin(14, 8, 200),
            maxBody = spin(40, 0, 100000), borderW = spin(2, 1, 20);
    private final JComboBox<String> font = new JComboBox<>(new String[]{"Consolas", "Monospaced", "Courier New", "Menlo", "DejaVu Sans Mono", "JetBrains Mono"});
    private final JCheckBox wrap = new JCheckBox("Wrap long lines (off = truncate with \"...\")"), rounded = new JCheckBox("Rounded highlight borders");
    private final JTextField borderColor = new JTextField(8);
    private final JComboBox<Shapes.Style> hlStyle = new JComboBox<>(Shapes.Style.values());
    // side by side
    private final JSpinner ratio = spin(50, 20, 80), gap = spin(1, 0, 200), maxTotal = spin(2400, 0, 20000);
    private final JCheckBox stretch = new JCheckBox("Both panes share the same height (off = separate cards of natural height)");
    // json and labels
    private final JCheckBox prettyJson = new JCheckBox("Pretty-print JSON bodies (raw text if invalid)"), colorJson = new JCheckBox("Color JSON tokens"),
            showLabels = new JCheckBox("Show pane title bars"), showStatus = new JCheckBox("Show status line on the response bar");
    private final JTextField reqLabel = new JTextField(14), resLabel = new JTextField(14), statusTpl = new JTextField(30);
    // headers
    private final JTextArea remove = new JTextArea(8, 40);
    private final JTextField sharedFile = new JTextField(34);
    // highlights, masking
    private final RulesPanel rulesPanel = new RulesPanel();
    private final JCheckBox maskOn = new JCheckBox("Mask regex matches with a solid bar (off by default)");
    private final JTextArea maskPats = new JTextArea(4, 40);
    // obsidian
    private final JCheckBox obsOn = new JCheckBox("Save to Obsidian");
    private final JTextField obsDir = new JTextField(34), obsNote = new JTextField(34), captionTpl = new JTextField(34);
    private final JSpinner figNext = spin(1, 1, 1000000);
    private final TesterPanel tester;

    SettingsPanel(ScreenshotExtension ext) {
        super(new BorderLayout());
        this.ext = ext;
        font.setEditable(true);
        remove.setLineWrap(false);

        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // --- Profiles
        JPanel prof = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        prof.setBorder(BorderFactory.createTitledBorder("Profiles"));
        profileBox.setPrototypeDisplayValue("a long profile name here");
        profileBox.addActionListener(a -> { // switching discards unsaved form edits
            if (loading || profileBox.getSelectedItem() == null) return;
            ext.profiles().setActive((String) profileBox.getSelectedItem());
            ext.persist();
            load(ext.settings());
        });
        prof.add(new JLabel("Active profile:")); prof.add(profileBox);
        JButton pNew = new JButton("New"), pDup = new JButton("Duplicate"), pRen = new JButton("Rename"), pDel = new JButton("Delete");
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
        for (JButton b : new JButton[]{pNew, pDup, pRen, pDel}) prof.add(b);
        prof.add(new JLabel("Save settings writes the form into this profile; the quick action uses it."));
        box.add(left(prof));

        // --- Output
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
        row(out, "Layout mode", modeRow);
        row(out, "Image format", format); row(out, "Theme", theme);
        row(out, "", clip); row(out, "", save); row(out, "", selHl);
        row(out, "Output folder", withButton(outDir, browse(outDir, JFileChooser.DIRECTORIES_ONLY)));
        row(out, "File name template ({date} {time} {host} {method} {path})", template);
        row(out, "Caption / watermark (same placeholders)", watermark);
        box.add(left(out));

        // --- Layout
        JPanel lay = section("Layout");
        row(lay, "Image width (px per message)", width); row(lay, "Font family", font); row(lay, "Font size", fontSize);
        row(lay, "Padding (px)", padding); row(lay, "", wrap); row(lay, "Max body lines (0 = unlimited)", maxBody);
        JButton pick = new JButton("Pick...");
        pick.addActionListener(a -> {
            Color c = JColorChooser.showDialog(this, "Default highlight color", new Color(Highlighter.parseColor(borderColor.getText(), 0xE02020)));
            if (c != null) borderColor.setText(String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue()));
        });
        row(lay, "Default highlight color", withButton(borderColor, pick));
        row(lay, "Default border width (px)", borderW); row(lay, "", rounded);
        row(lay, "Multi-line highlight style (wrapped or multi-line)", hlStyle);
        box.add(left(lay));

        // --- Side by side
        JPanel sbs = section("Side by side (used when the layout mode is side by side)");
        row(sbs, "Request pane share (% of 2 x width)", ratio); row(sbs, "Gap between panes (px)", gap);
        row(sbs, "", stretch);
        row(sbs, "Fall back to stacked above (px, 0 = never)", maxTotal);
        box.add(left(sbs));

        // --- JSON and labels
        JPanel js = section("JSON, pane labels, status line");
        row(js, "", prettyJson); row(js, "", colorJson); row(js, "", showLabels);
        row(js, "Request label", reqLabel); row(js, "Response label", resLabel); row(js, "", showStatus);
        row(js, "Status template ({status} {size} {elapsed})", statusTpl);
        box.add(left(js));

        // --- Headers
        JPanel hd = new JPanel(new BorderLayout(0, 4));
        hd.setBorder(BorderFactory.createTitledBorder("Headers"));
        JScrollPane rs = new JScrollPane(remove);
        rs.setPreferredSize(new Dimension(500, 130));
        JPanel rmv = new JPanel(new BorderLayout(0, 2));
        rmv.add(new JLabel("Remove these headers (one per line; name with * wildcard, or re:<regex>; case-insensitive; # = comment)"), BorderLayout.NORTH);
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
        shp.add(new JLabel("Shared headers file ({\"headers\": [...]}, re-read on every screenshot, applied in addition to the list above)"), BorderLayout.NORTH);
        shp.add(shRow, BorderLayout.CENTER);
        hd.add(shp, BorderLayout.SOUTH);
        box.add(left(hd));

        // --- Highlights
        JPanel hl = new JPanel(new BorderLayout());
        hl.setBorder(BorderFactory.createTitledBorder("Highlights (rules; red border by default; scope LINE = start and header lines)"));
        hl.add(rulesPanel);
        rulesPanel.defaultColor = () -> borderColor.getText();
        box.add(left(hl));

        // --- Masking
        JPanel mk = new JPanel(new BorderLayout(0, 4));
        mk.setBorder(BorderFactory.createTitledBorder("Masking (regex per line, applied only when enabled)"));
        mk.add(maskOn, BorderLayout.NORTH);
        JScrollPane ms = new JScrollPane(maskPats);
        ms.setPreferredSize(new Dimension(500, 80));
        mk.add(ms, BorderLayout.CENTER);
        box.add(left(mk));

        // --- Tester
        tester = new TesterPanel(() -> collect(false), rulesPanel::setCounts, ext::lastMessage);
        JPanel tw = new JPanel(new BorderLayout());
        tw.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        tw.add(tester);
        box.add(left(tw));

        // --- Obsidian
        JPanel ob = section("Obsidian");
        row(ob, "", obsOn);
        row(ob, "Attachments folder (absolute)", withButton(obsDir, browse(obsDir, JFileChooser.DIRECTORIES_ONLY)));
        row(ob, "Note (.md, absolute; empty = image only)", withButton(obsNote, browse(obsNote, JFileChooser.FILES_ONLY)));
        row(ob, "Caption template ({fig} {method} {path} ...)", captionTpl);
        row(ob, "Next figure number {fig}", figNext);
        box.add(left(ob));

        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.add(box, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(wrapper);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        scroll.setBorder(null);
        add(scroll, BorderLayout.CENTER);

        // --- Action bar (always visible)
        JButton saveB = new JButton("Save settings"), reset = new JButton("Reset to defaults"),
                imp = new JButton("Import as new profile..."), exp = new JButton("Export this profile...");
        saveB.addActionListener(a -> onSave());
        reset.addActionListener(a -> load(new Settings()));
        imp.addActionListener(a -> onImport());
        exp.addActionListener(a -> onExport());
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        for (JButton b : new JButton[]{saveB, reset, imp, exp}) bar.add(b);
        add(bar, BorderLayout.SOUTH);

        refreshProfiles();
        load(ext.settings());
        rulesPanel.onChange = tester::schedule;
        hook(box, tester::schedule); // any edit of any control refreshes the tester (debounced)
        addHierarchyListener(e -> { // the counter advances while captures run; refresh state when the tab is shown
            if (isShowing() && !loading) {
                figNext.setValue(ext.settings().figNext);
                tester.updateLastState();
            }
        });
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

    /** Left-aligned, full width, never stretched vertically. */
    private static JPanel left(JPanel p) {
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return p;
    }

    private static void row(JPanel p, String label, JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 6, 2, 6);
        g.anchor = GridBagConstraints.WEST;
        g.gridy = p.getComponentCount() / 2;
        g.gridx = 0;
        p.add(new JLabel(label), g);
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
            clip.setSelected(s.clipboard); save.setSelected(s.save); selHl.setSelected(s.highlightSelection);
            outDir.setText(s.outputDir); template.setText(s.filenameTemplate); watermark.setText(s.watermark);
            width.setValue(s.width); fontSize.setValue(s.fontSize); padding.setValue(s.padding); maxBody.setValue(s.maxBodyLines);
            borderW.setValue(s.borderWidth); font.setSelectedItem(s.fontFamily); wrap.setSelected(s.wrap); rounded.setSelected(s.rounded);
            borderColor.setText(s.borderColor); hlStyle.setSelectedItem(s.hlStyle);
            ratio.setValue(s.sideRatio); gap.setValue(s.sideGap); stretch.setSelected(s.sideStretch); maxTotal.setValue(s.maxTotalWidth);
            prettyJson.setSelected(s.prettyJson); colorJson.setSelected(s.colorJson); showLabels.setSelected(s.showLabels);
            reqLabel.setText(s.requestLabel); resLabel.setText(s.responseLabel); showStatus.setSelected(s.showStatus);
            statusTpl.setText(s.statusTemplate);
            remove.setText(String.join("\n", s.removeHeaders)); sharedFile.setText(s.sharedHeadersFile);
            rulesPanel.setRules(s.rules);
            maskOn.setSelected(s.maskEnabled); maskPats.setText(String.join("\n", s.maskPatterns));
            obsOn.setSelected(s.saveToObsidian); obsDir.setText(s.obsidianAttachmentsFolder); obsNote.setText(s.obsidianNote);
            captionTpl.setText(s.captionTemplate); figNext.setValue(s.figNext);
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
        s.clipboard = clip.isSelected(); s.save = save.isSelected(); s.highlightSelection = selHl.isSelected();
        s.outputDir = outDir.getText().trim(); s.filenameTemplate = template.getText().trim(); s.watermark = watermark.getText();
        s.width = (Integer) width.getValue(); s.fontSize = (Integer) fontSize.getValue(); s.padding = (Integer) padding.getValue();
        s.maxBodyLines = (Integer) maxBody.getValue(); s.borderWidth = (Integer) borderW.getValue();
        s.fontFamily = String.valueOf(font.getEditor().getItem()).trim(); s.wrap = wrap.isSelected(); s.rounded = rounded.isSelected();
        s.borderColor = borderColor.getText().trim(); s.hlStyle = (Shapes.Style) hlStyle.getSelectedItem();
        s.sideRatio = (Integer) ratio.getValue(); s.sideGap = (Integer) gap.getValue(); s.sideStretch = stretch.isSelected();
        s.maxTotalWidth = (Integer) maxTotal.getValue();
        s.prettyJson = prettyJson.isSelected(); s.colorJson = colorJson.isSelected(); s.showLabels = showLabels.isSelected();
        s.requestLabel = reqLabel.getText(); s.responseLabel = resLabel.getText(); s.showStatus = showStatus.isSelected();
        s.statusTemplate = statusTpl.getText();
        s.removeHeaders = lines(remove.getText()); s.sharedHeadersFile = sharedFile.getText().trim();
        s.rules = rulesPanel.rules(commit);
        s.maskEnabled = maskOn.isSelected(); s.maskPatterns = lines(maskPats.getText());
        s.saveToObsidian = obsOn.isSelected(); s.obsidianAttachmentsFolder = obsDir.getText().trim();
        s.obsidianNote = obsNote.getText().trim(); s.captionTemplate = captionTpl.getText(); s.figNext = (Integer) figNext.getValue();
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
        if (s.outputDir.isEmpty() || s.filenameTemplate.isEmpty()) return "Output folder and file name template must not be empty.";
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
        JOptionPane.showMessageDialog(this, "Settings saved to profile " + ext.profiles().activeName() + ".", "Burp Screenshot", JOptionPane.INFORMATION_MESSAGE);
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
            String n = fc.getSelectedFile().getName().replaceFirst("(?i)\\.json$", "");
            n = ext.profiles().add(n, s);
            ext.profiles().setActive(n);
            ext.persist();
            refreshProfiles();
            load(s);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Import failed: " + e.getMessage(), "Burp Screenshot", JOptionPane.ERROR_MESSAGE);
        }
    }
}
