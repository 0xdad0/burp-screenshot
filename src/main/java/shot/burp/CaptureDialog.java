package shot.burp;

import shot.core.Opts;
import shot.core.Profiles;
import shot.core.Settings;

import javax.swing.*;
import java.awt.*;

/** Small modal dialog pre-filled from a profile (selectable). Returns null on cancel. */
final class CaptureDialog {
    record Result(String profile, Opts opts, boolean saveAsDefault, boolean edit) {}

    private CaptureDialog() {}

    static Result show(Frame parent, Profiles profiles, boolean hasSelection) {
        JComboBox<String> prof = new JComboBox<>(profiles.names().toArray(new String[0]));
        prof.setSelectedItem(profiles.activeName());
        JComboBox<Settings.Mode> mode = new JComboBox<>(Settings.Mode.values());
        JComboBox<Settings.Format> fmt = new JComboBox<>(Settings.Format.values());
        JComboBox<Settings.Theme> theme = new JComboBox<>(Settings.Theme.values());
        JCheckBox clip = new JCheckBox("Copy to clipboard"), save = new JCheckBox("Save to file"),
                obs = new JCheckBox("Save to Obsidian (attachments folder + note embed)"),
                sel = new JCheckBox("Highlight the current editor selection"), def = new JCheckBox("Remember these choices in the profile");
        sel.setEnabled(hasSelection);
        Runnable fill = () -> { // pre-fill everything from the chosen profile
            Settings s = profiles.get((String) prof.getSelectedItem());
            Opts d = Opts.from(s);
            mode.setSelectedItem(d.mode); fmt.setSelectedItem(d.format); theme.setSelectedItem(d.theme);
            clip.setSelected(d.clipboard); save.setSelected(d.save); obs.setSelected(d.obsidian);
            sel.setSelected(d.highlightSelection && hasSelection);
            save.setText("Save to file (" + s.outputDir + ")");
        };
        prof.addActionListener(a -> fill.run());
        fill.run();

        JDialog dlg = new JDialog(parent, "Burp Screenshot", true);
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(12, 12, 8, 12));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 3, 3, 3); c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL;
        String[] labels = {"Profile", "Output", "Image format", "Theme"};
        JComponent[] comps = {prof, mode, fmt, theme};
        for (int i = 0; i < labels.length; i++) {
            c.gridy = i; c.gridx = 0; c.weightx = 0; p.add(new JLabel(labels[i]), c);
            c.gridx = 1; c.weightx = 1; p.add(comps[i], c);
        }
        c.gridx = 0; c.gridwidth = 2;
        for (JCheckBox cb : new JCheckBox[]{clip, save, obs, sel, def}) { c.gridy++; p.add(cb, c); }

        final Result[] out = new Result[1];
        JButton ok = new JButton("Capture"), cancel = new JButton("Cancel");
        java.util.function.Consumer<Boolean> finish = editMode -> {
            if (!clip.isSelected() && !save.isSelected() && !obs.isSelected() && !editMode) {
                JOptionPane.showMessageDialog(dlg, "Select at least one of clipboard / file / Obsidian.");
                return;
            }
            Opts o = new Opts();
            o.mode = (Settings.Mode) mode.getSelectedItem();
            o.format = (Settings.Format) fmt.getSelectedItem();
            o.theme = (Settings.Theme) theme.getSelectedItem();
            o.clipboard = clip.isSelected(); o.save = save.isSelected(); o.obsidian = obs.isSelected();
            o.highlightSelection = sel.isSelected();
            out[0] = new Result((String) prof.getSelectedItem(), o, def.isSelected(), editMode);
            dlg.dispose();
        };
        JButton edit = new JButton("Edit highlights...");
        edit.setToolTipText("Open the interactive editor: manual highlights, per-capture header toggles and a live preview");
        edit.addActionListener(a -> finish.accept(true));
        ok.addActionListener(a -> finish.accept(false));
        cancel.addActionListener(a -> dlg.dispose());
        JPanel bp = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bp.add(cancel); bp.add(edit); bp.add(ok);
        dlg.getContentPane().add(p, BorderLayout.CENTER);
        dlg.getContentPane().add(bp, BorderLayout.SOUTH);
        dlg.getRootPane().setDefaultButton(ok);
        dlg.pack();
        dlg.setLocationRelativeTo(parent);
        dlg.setVisible(true);
        return out[0];
    }
}
