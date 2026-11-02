package shot.burp;

import shot.core.*;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** The "Burp Screenshot" suite tab: every Settings field, rules table, import/export/preview. */
final class SettingsPanel extends JPanel {
    private final ScreenshotExtension ext;

    private final JSpinner width = spin(900, 200, 8000), fontSize = spin(13, 6, 72), padding = spin(14, 8, 200),
            maxBody = spin(40, 0, 100000), borderW = spin(2, 1, 20);
    private final JComboBox<String> font = new JComboBox<>(new String[]{"Consolas", "Monospaced", "Courier New", "Menlo", "DejaVu Sans Mono", "JetBrains Mono"});
    private final JCheckBox wrap = new JCheckBox("Wrap long lines (off = truncate with \"...\")"),
            rounded = new JCheckBox("Rounded highlight borders"), maskOn = new JCheckBox("Mask regex matches (solid bar, off by default)"),
            clip = new JCheckBox("Copy to clipboard"), save = new JCheckBox("Save to file"), selHl = new JCheckBox("Highlight editor selection");
    private final JTextField borderColor = new JTextField(8), outDir = new JTextField(30), template = new JTextField(30), watermark = new JTextField(30);
    private final JComboBox<Settings.Mode> mode = new JComboBox<>(Settings.Mode.values());
    private final JComboBox<Settings.Format> format = new JComboBox<>(Settings.Format.values());
    private final JComboBox<Settings.Theme> theme = new JComboBox<>(Settings.Theme.values());
    private final JTextArea remove = new JTextArea(9, 40), maskPats = new JTextArea(4, 40);
    private final DefaultTableModel rules = new DefaultTableModel(
            new Object[]{"On", "Target", "Scope", "Regex (case-insensitive)", "Color #RRGGBB (empty = default)", "Width px (0 = default)"}, 0) {
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : c == 5 ? Integer.class : String.class; }
    };
    private final JTable table = new JTable(rules);
    private final JComboBox<String> profileBox = new JComboBox<>();
    private boolean loading;
    private final JCheckBox prettyJson = new JCheckBox("Pretty-print JSON bodies (raw text if invalid)"),
            colorJson = new JCheckBox("Color JSON tokens"), showLabels = new JCheckBox("Show pane title bars"),
            showStatus = new JCheckBox("Show status line on the response bar"), obsOn = new JCheckBox("Save to Obsidian");
    private final JTextField reqLabel = new JTextField(14), resLabel = new JTextField(14), statusTpl = new JTextField(30),
            sharedFile = new JTextField(30), obsDir = new JTextField(30), obsNote = new JTextField(30), captionTpl = new JTextField(30);
    private final JSpinner figNext = spin(1, 1, 1000000);

    SettingsPanel(ScreenshotExtension ext) {
        super(new BorderLayout());
        this.ext = ext;
        font.setEditable(true);
        JComboBox<Rule.Target> tc = new JComboBox<>(Rule.Target.values());
        JComboBox<Rule.Scope> sc = new JComboBox<>(Rule.Scope.values());
        table.getColumnModel().getColumn(1).setCellEditor(new DefaultCellEditor(tc));
        table.getColumnModel().getColumn(2).setCellEditor(new DefaultCellEditor(sc));
        table.getColumnModel().getColumn(0).setMaxWidth(40);
        table.setRowHeight(24);

        profileBox.addActionListener(a -> { // switching discards unsaved form edits
            if (loading || profileBox.getSelectedItem() == null) return;
            ext.profiles().setActive((String) profileBox.getSelectedItem());
            ext.persist();
            load(ext.settings());
        });
        JPanel pb = new JPanel(new FlowLayout(FlowLayout.LEFT));
        pb.add(new JLabel("Profile:")); pb.add(profileBox);
        JButton pNew = new JButton("New"), pDup = new JButton("Duplicate"), pRen = new JButton("Rename"), pDel = new JButton("Delete");
        pNew.addActionListener(a -> newProfile(new Settings(), "New profile"));
        pDup.addActionListener(a -> newProfile(collect(), ext.profiles().activeName() + " copy"));
        pRen.addActionListener(a -> {
            String n = JOptionPane.showInputDialog(this, "New name", ext.profiles().activeName());
            if (n != null && !ext.profiles().rename(ext.profiles().activeName(), n))
                JOptionPane.showMessageDialog(this, "Name is empty or already used.");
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
        for (JButton b : new JButton[]{pNew, pDup, pRen, pDel}) pb.add(b);
        pb.add(new JLabel("  (Save settings writes the form into the selected profile; the quick action uses it)"));
        add(pb, BorderLayout.NORTH);

        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JPanel look = form("Image layout");
        row(look, "Image width (px per message)", width); row(look, "Font family", font); row(look, "Font size", fontSize);
        row(look, "Padding (px)", padding); row(look, "", wrap); row(look, "Max body lines (0 = unlimited)", maxBody);
        row(look, "Default highlight color", borderColor); row(look, "Default border width (px)", borderW); row(look, "", rounded);
        row(look, "Caption / watermark ({date} {time} {host} {method} {path})", watermark);
        box.add(look);

        JPanel out = form("Output defaults (pre-fill the dialog and drive the quick action)");
        row(out, "Output", mode); row(out, "Image format", format); row(out, "Theme", theme);
        row(out, "", clip); row(out, "", save); row(out, "", selHl);
        JButton browse = new JButton("Browse...");
        browse.addActionListener(a -> {
            JFileChooser fc = new JFileChooser(outDir.getText());
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) outDir.setText(fc.getSelectedFile().getAbsolutePath());
        });
        JPanel dirRow = new JPanel(new BorderLayout(4, 0));
        dirRow.add(outDir, BorderLayout.CENTER); dirRow.add(browse, BorderLayout.EAST);
        row(out, "Output folder", dirRow);
        row(out, "File name template ({date} {time} {host} {method} {path})", template);
        box.add(out);

        JPanel js = form("JSON, pane labels, status line");
        row(js, "", prettyJson); row(js, "", colorJson); row(js, "", showLabels);
        row(js, "Request label", reqLabel); row(js, "Response label", resLabel); row(js, "", showStatus);
        row(js, "Status template ({status} {size} {elapsed})", statusTpl);
        box.add(js);

        JPanel sh = form("Shared headers file ({\"headers\": [\"Cookie\", \"Sec-Fetch-*\"]}, re-read on every screenshot, applied in addition to the list below)");
        JButton shBrowse = new JButton("Browse..."), shCreate = new JButton("Create sample if absent");
        shBrowse.addActionListener(a -> choose(sharedFile, JFileChooser.FILES_ONLY));
        shCreate.addActionListener(a -> {
            try {
                if (sharedFile.getText().isBlank()) throw new IllegalArgumentException("Set a path first");
                JOptionPane.showMessageDialog(this, HeaderFilter.createSample(sharedFile.getText()) ? "Sample file created." : "File already exists, left untouched.");
            } catch (Exception ex) { JOptionPane.showMessageDialog(this, "Failed: " + ex.getMessage(), "Burp Screenshot", JOptionPane.ERROR_MESSAGE); }
        });
        JPanel shRow = new JPanel(new BorderLayout(4, 0));
        shRow.add(sharedFile, BorderLayout.CENTER);
        JPanel shBtn = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        shBtn.add(shBrowse); shBtn.add(shCreate);
        shRow.add(shBtn, BorderLayout.EAST);
        row(sh, "File", shRow);
        box.add(sh);

        JPanel ob = form("Obsidian embed");
        row(ob, "", obsOn);
        JButton obsDirB = new JButton("Browse..."), obsNoteB = new JButton("Browse...");
        obsDirB.addActionListener(a -> choose(obsDir, JFileChooser.DIRECTORIES_ONLY));
        obsNoteB.addActionListener(a -> choose(obsNote, JFileChooser.FILES_ONLY));
        row(ob, "Attachments folder (absolute)", withButton(obsDir, obsDirB));
        row(ob, "Note (.md, absolute; empty = image only)", withButton(obsNote, obsNoteB));
        row(ob, "Caption template ({fig} {method} {path} ...)", captionTpl);
        row(ob, "Next figure number {fig}", figNext);
        box.add(ob);

        JPanel rm = new JPanel(new BorderLayout());
        rm.setBorder(BorderFactory.createTitledBorder("Headers to remove (one per line; name with * wildcard, or re:<regex>; case-insensitive; # = comment)"));
        rm.add(new JScrollPane(remove));
        box.add(rm);

        JPanel hl = new JPanel(new BorderLayout());
        hl.setBorder(BorderFactory.createTitledBorder("Highlight rules (red border by default). Scope: LINE = start/header line, NAME, VALUE, BODY, ANY"));
        JScrollPane ts = new JScrollPane(table);
        ts.setPreferredSize(new Dimension(700, 150));
        hl.add(ts, BorderLayout.CENTER);
        JButton add = new JButton("Add rule"), del = new JButton("Remove selected");
        add.addActionListener(a -> rules.addRow(new Object[]{true, Rule.Target.BOTH.name(), Rule.Scope.ANY.name(), "", "", 0}));
        del.addActionListener(a -> {
            if (table.isEditing()) table.getCellEditor().stopCellEditing();
            int[] rows = table.getSelectedRows();
            for (int i = rows.length - 1; i >= 0; i--) rules.removeRow(rows[i]);
        });
        JPanel rb = new JPanel(new FlowLayout(FlowLayout.LEFT));
        rb.add(add); rb.add(del);
        hl.add(rb, BorderLayout.SOUTH);
        box.add(hl);

        JPanel mk = new JPanel(new BorderLayout());
        mk.setBorder(BorderFactory.createTitledBorder("Masking patterns (regex, one per line; applied only if masking is enabled)"));
        mk.add(maskOn, BorderLayout.NORTH);
        mk.add(new JScrollPane(maskPats), BorderLayout.CENTER);
        box.add(mk);

        JPanel bt = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton saveB = new JButton("Save settings"), reset = new JButton("Reset to defaults"), imp = new JButton("Import as new profile..."),
                exp = new JButton("Export this profile..."), prev = new JButton("Preview");
        saveB.addActionListener(a -> onSave());
        reset.addActionListener(a -> load(new Settings()));
        imp.addActionListener(a -> onImport());
        exp.addActionListener(a -> onExport());
        prev.addActionListener(a -> onPreview());
        for (JButton b : new JButton[]{saveB, prev, reset, imp, exp}) bt.add(b);
        box.add(bt);

        add(new JScrollPane(box), BorderLayout.CENTER);
        refreshProfiles();
        load(ext.settings());
        addHierarchyListener(e -> { // the counter advances while captures run: show the current value when the tab is shown
            if (isShowing() && !loading) figNext.setValue(ext.settings().figNext);
        });
    }

    private static JPanel withButton(JTextField f, JButton b) {
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.add(f, BorderLayout.CENTER); p.add(b, BorderLayout.EAST);
        return p;
    }

    private void choose(JTextField target, int mode) {
        JFileChooser fc = new JFileChooser(target.getText().isBlank() ? null : new File(target.getText()));
        fc.setFileSelectionMode(mode);
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) target.setText(fc.getSelectedFile().getAbsolutePath());
    }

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

    private static JSpinner spin(int v, int min, int max) { return new JSpinner(new SpinnerNumberModel(v, min, max, 1)); }

    private static JPanel form(String title) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        return p;
    }

    private static void row(JPanel p, String label, JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 4, 2, 4); g.anchor = GridBagConstraints.WEST; g.gridy = p.getComponentCount() / 2;
        g.gridx = 0; p.add(new JLabel(label), g);
        g.gridx = 1; g.weightx = 1; g.fill = c instanceof JSpinner || c instanceof JCheckBox || c instanceof JComboBox ? GridBagConstraints.NONE : GridBagConstraints.HORIZONTAL;
        p.add(c, g);
    }

    private void load(Settings s) {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
        width.setValue(s.width); fontSize.setValue(s.fontSize); padding.setValue(s.padding); maxBody.setValue(s.maxBodyLines);
        borderW.setValue(s.borderWidth); font.setSelectedItem(s.fontFamily); wrap.setSelected(s.wrap); rounded.setSelected(s.rounded);
        borderColor.setText(s.borderColor); outDir.setText(s.outputDir); template.setText(s.filenameTemplate); watermark.setText(s.watermark);
        mode.setSelectedItem(s.mode); format.setSelectedItem(s.format); theme.setSelectedItem(s.theme);
        clip.setSelected(s.clipboard); save.setSelected(s.save); selHl.setSelected(s.highlightSelection);
        maskOn.setSelected(s.maskEnabled);
        prettyJson.setSelected(s.prettyJson); colorJson.setSelected(s.colorJson); showLabels.setSelected(s.showLabels);
        reqLabel.setText(s.requestLabel); resLabel.setText(s.responseLabel); showStatus.setSelected(s.showStatus);
        statusTpl.setText(s.statusTemplate); sharedFile.setText(s.sharedHeadersFile);
        obsOn.setSelected(s.saveToObsidian); obsDir.setText(s.obsidianAttachmentsFolder); obsNote.setText(s.obsidianNote);
        captionTpl.setText(s.captionTemplate); figNext.setValue(s.figNext);
        remove.setText(String.join("\n", s.removeHeaders)); maskPats.setText(String.join("\n", s.maskPatterns));
        rules.setRowCount(0);
        for (Rule r : s.rules) rules.addRow(new Object[]{r.enabled(), r.target().name(), r.scope().name(), r.regex(), r.color(), r.width()});
    }

    private Settings collect() {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
        Settings s = new Settings();
        s.width = (Integer) width.getValue(); s.fontSize = (Integer) fontSize.getValue(); s.padding = (Integer) padding.getValue();
        s.maxBodyLines = (Integer) maxBody.getValue(); s.borderWidth = (Integer) borderW.getValue();
        s.fontFamily = String.valueOf(font.getEditor().getItem()).trim(); s.wrap = wrap.isSelected(); s.rounded = rounded.isSelected();
        s.borderColor = borderColor.getText().trim(); s.outputDir = outDir.getText().trim();
        s.filenameTemplate = template.getText().trim(); s.watermark = watermark.getText();
        s.mode = (Settings.Mode) mode.getSelectedItem(); s.format = (Settings.Format) format.getSelectedItem();
        s.theme = (Settings.Theme) theme.getSelectedItem();
        s.clipboard = clip.isSelected(); s.save = save.isSelected(); s.highlightSelection = selHl.isSelected();
        s.maskEnabled = maskOn.isSelected();
        s.prettyJson = prettyJson.isSelected(); s.colorJson = colorJson.isSelected(); s.showLabels = showLabels.isSelected();
        s.requestLabel = reqLabel.getText(); s.responseLabel = resLabel.getText(); s.showStatus = showStatus.isSelected();
        s.statusTemplate = statusTpl.getText(); s.sharedHeadersFile = sharedFile.getText().trim();
        s.saveToObsidian = obsOn.isSelected(); s.obsidianAttachmentsFolder = obsDir.getText().trim();
        s.obsidianNote = obsNote.getText().trim(); s.captionTemplate = captionTpl.getText(); s.figNext = (Integer) figNext.getValue();
        s.removeHeaders = lines(remove.getText()); s.maskPatterns = lines(maskPats.getText());
        s.rules = new ArrayList<>();
        for (int i = 0; i < rules.getRowCount(); i++) {
            String rx = String.valueOf(rules.getValueAt(i, 3));
            if (rx.isEmpty()) continue;
            s.rules.add(new Rule(Boolean.TRUE.equals(rules.getValueAt(i, 0)),
                    Settings.en(Rule.Target.class, rules.getValueAt(i, 1), Rule.Target.BOTH),
                    Settings.en(Rule.Scope.class, rules.getValueAt(i, 2), Rule.Scope.ANY), rx,
                    String.valueOf(rules.getValueAt(i, 4) == null ? "" : rules.getValueAt(i, 4)).trim(),
                    rules.getValueAt(i, 5) instanceof Number n ? n.intValue() : 0));
        }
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
            try { Pattern.compile(r.regex(), Pattern.CASE_INSENSITIVE); }
            catch (RuntimeException e) { return "Invalid highlight regex: " + r.regex() + "\n" + e.getMessage(); }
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

    private void onSave() {
        Settings s = collect();
        String err = validate(s);
        if (err != null) { JOptionPane.showMessageDialog(this, err, "Burp Screenshot", JOptionPane.ERROR_MESSAGE); return; }
        ext.profiles().put(ext.profiles().activeName(), s);
        ext.persist();
        JOptionPane.showMessageDialog(this, "Settings saved to profile " + ext.profiles().activeName() + ".", "Burp Screenshot", JOptionPane.INFORMATION_MESSAGE);
    }

    private void onExport() {
        Settings s = collect();
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("burp-screenshot-settings.json"));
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

    private void onPreview() {
        Settings s = collect();
        String err = validate(s);
        if (err != null) { JOptionPane.showMessageDialog(this, err, "Burp Screenshot", JOptionPane.ERROR_MESSAGE); return; }
        try {
            var ctx = Names.ctx(LocalDateTime.now(), "shop.example.com", "POST", "/api/v1/login");
            ctx.put("elapsed", "85 ms");
            Opts po = Opts.from(s);
            var img = ShotRenderer.render(Sample.request(), Sample.response(), s, po, null, null, ctx);
            if (!po.notes.isEmpty()) JOptionPane.showMessageDialog(this, String.join("\n", po.notes), "Burp Screenshot", JOptionPane.WARNING_MESSAGE);
            JDialog d = new JDialog(SwingUtilities.getWindowAncestor(this), "Preview (sample message, unsaved settings)", Dialog.ModalityType.MODELESS);
            JScrollPane sp = new JScrollPane(new JLabel(new ImageIcon(img)));
            sp.setPreferredSize(new Dimension(Math.min(img.getWidth() + 30, 1400), Math.min(img.getHeight() + 30, 800)));
            d.add(sp);
            d.pack();
            d.setLocationRelativeTo(this);
            d.setVisible(true);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Preview failed: " + e, "Burp Screenshot", JOptionPane.ERROR_MESSAGE);
        }
    }
}
