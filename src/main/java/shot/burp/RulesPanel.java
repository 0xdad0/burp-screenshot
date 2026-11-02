package shot.burp;

import shot.core.Highlighter;
import shot.core.Rule;
import shot.core.RulePresets;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellEditor;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/** Highlight rule table: inline editing, colour chooser, quick-add presets, inline regex validation, match counts. */
final class RulesPanel extends JPanel {
    static final int C_ON = 0, C_NAME = 1, C_TARGET = 2, C_SCOPE = 3, C_REGEX = 4, C_LIT = 5, C_COLOR = 6, C_WIDTH = 7, C_MATCH = 8;
    private static final Color ERR_COLOR = new Color(0xE5484D);

    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"On", "Name", "Target", "Scope", "Regex (case-insensitive)", "Literal", "Color", "Width", "Matches"}, 0) {
        @Override public Class<?> getColumnClass(int c) {
            return c == C_ON || c == C_LIT ? Boolean.class : c == C_WIDTH || c == C_MATCH ? Integer.class : String.class;
        }
        @Override public boolean isCellEditable(int r, int c) { return c != C_MATCH; }
    };
    private final JTable table = new JTable(model);
    private final JLabel msg = new JLabel(" ");
    private boolean updatingCounts;
    /** Called on any edit of the rules (not on match-count updates). */
    Runnable onChange = () -> { };
    /** Supplies the default highlight colour (hex) for swatches of rules without a colour. */
    java.util.function.Supplier<String> defaultColor = () -> "#E02020";

    RulesPanel() {
        super(new BorderLayout(0, 4));
        table.setRowHeight(24);
        table.setFillsViewportHeight(true);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        int[] w = {36, 150, 80, 70, 330, 55, 90, 50, 60};
        for (int i = 0; i < w.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
            table.getColumnModel().getColumn(i).setMinWidth(i == C_REGEX ? 120 : 32);
        }
        table.getColumnModel().getColumn(C_ON).setMaxWidth(44);
        table.getColumnModel().getColumn(C_TARGET).setCellEditor(new DefaultCellEditor(new JComboBox<>(names(Rule.Target.values()))));
        table.getColumnModel().getColumn(C_SCOPE).setCellEditor(new DefaultCellEditor(new JComboBox<>(names(Rule.Scope.values()))));
        JTextField rx = new JTextField();
        rx.getDocument().addDocumentListener(new SimpleDoc(() -> { // push the text into the model while typing
            if (table.isEditing() && table.getEditingColumn() == C_REGEX) model.setValueAt(rx.getText(), table.getEditingRow(), C_REGEX);
        }));
        table.getColumnModel().getColumn(C_REGEX).setCellEditor(new DefaultCellEditor(rx));
        table.getColumnModel().getColumn(C_REGEX).setCellRenderer(new RegexRenderer());
        table.getColumnModel().getColumn(C_COLOR).setCellRenderer(new ColorRenderer());
        table.getColumnModel().getColumn(C_COLOR).setCellEditor(new ColorEditor());
        model.addTableModelListener(e -> {
            validateAll();
            if (!updatingCounts) onChange.run();
        });
        table.getSelectionModel().addListSelectionListener(e -> validateAll());

        JScrollPane sp = new JScrollPane(table);
        sp.setPreferredSize(new Dimension(760, 170));
        sp.setMinimumSize(new Dimension(300, 120));
        add(sp, BorderLayout.CENTER);

        JButton add = new JButton("Add"), quick = new JButton("Quick add ▾"), dup = new JButton("Duplicate"), del = new JButton("Delete"),
                up = new JButton("Move up"), down = new JButton("Move down"), noColor = new JButton("Default color");
        add.addActionListener(a -> addRule(new Rule(true, "", Rule.Target.BOTH, Rule.Scope.ANY, "", false, "", 0)));
        quick.addActionListener(a -> quickMenu().show(quick, 0, quick.getHeight()));
        dup.addActionListener(a -> {
            stop();
            int r = table.getSelectedRow();
            if (r >= 0) addRule(rule(r));
        });
        del.addActionListener(a -> {
            stop();
            int[] rows = table.getSelectedRows();
            for (int i = rows.length - 1; i >= 0; i--) model.removeRow(rows[i]);
        });
        up.addActionListener(a -> move(-1));
        down.addActionListener(a -> move(1));
        noColor.addActionListener(a -> {
            stop();
            for (int r : table.getSelectedRows()) model.setValueAt("", r, C_COLOR);
        });
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        for (JButton b : new JButton[]{add, quick, dup, del, up, down, noColor}) bar.add(b);
        JPanel south = new JPanel(new BorderLayout());
        south.add(bar, BorderLayout.NORTH);
        msg.setBorder(BorderFactory.createEmptyBorder(0, 6, 2, 6));
        south.add(msg, BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);
    }

    private static String[] names(Enum<?>[] v) {
        String[] n = new String[v.length];
        for (int i = 0; i < v.length; i++) n[i] = v[i].name();
        return n;
    }

    private void stop() { if (table.isEditing()) table.getCellEditor().stopCellEditing(); }

    private void move(int d) {
        stop();
        int r = table.getSelectedRow(), t = r + d;
        if (r < 0 || t < 0 || t >= model.getRowCount()) return;
        model.moveRow(r, r, t);
        table.setRowSelectionInterval(t, t);
    }

    void addRule(Rule r) {
        stop();
        model.addRow(row(r));
        int i = model.getRowCount() - 1;
        table.setRowSelectionInterval(i, i);
        table.scrollRectToVisible(table.getCellRect(i, 0, true));
    }

    private JPopupMenu quickMenu() {
        JPopupMenu m = new JPopupMenu();
        item(m, "Header value by name...", "Header name (for example Server)", RulePresets::headerValue);
        item(m, "Entire header line by name...", "Header name", RulePresets::headerLine);
        item(m, "Cookie value by cookie name...", "Cookie name (for example session)", RulePresets::cookieValue);
        item(m, "JSON field value by key...", "JSON key (for example token)", RulePresets::jsonField);
        item(m, "Form / query parameter by name...", "Parameter name (for example id)", RulePresets::parameter);
        item(m, "Literal text (escaped for you)...", "Text to match verbatim", RulePresets::literalText);
        m.addSeparator();
        for (Object[] p : new Object[][]{{"Bearer / JWT token", (java.util.function.Supplier<Rule>) RulePresets::bearerOrJwt},
                {"URL path (request line)", (java.util.function.Supplier<Rule>) RulePresets::urlPath},
                {"Status line", (java.util.function.Supplier<Rule>) RulePresets::statusLine}}) {
            JMenuItem mi = new JMenuItem((String) p[0]);
            @SuppressWarnings("unchecked") java.util.function.Supplier<Rule> sup = (java.util.function.Supplier<Rule>) p[1];
            mi.addActionListener(a -> addRule(sup.get()));
            m.add(mi);
        }
        return m;
    }

    private void item(JPopupMenu m, String label, String prompt, java.util.function.Function<String, Rule> f) {
        JMenuItem mi = new JMenuItem(label);
        mi.addActionListener(a -> {
            String v = JOptionPane.showInputDialog(this, prompt, "Quick add", JOptionPane.QUESTION_MESSAGE);
            if (v != null && !v.isBlank()) addRule(f.apply(v));
        });
        m.add(mi);
    }

    private static Object[] row(Rule r) {
        return new Object[]{r.enabled(), r.name(), r.target().name(), r.scope().name(), r.regex(), r.literal(), r.color(), r.width(), 0};
    }

    private Rule rule(int r) {
        return new Rule(Boolean.TRUE.equals(model.getValueAt(r, C_ON)), str(r, C_NAME),
                shot.core.Settings.en(Rule.Target.class, model.getValueAt(r, C_TARGET), Rule.Target.BOTH),
                shot.core.Settings.en(Rule.Scope.class, model.getValueAt(r, C_SCOPE), Rule.Scope.ANY),
                str(r, C_REGEX), Boolean.TRUE.equals(model.getValueAt(r, C_LIT)), str(r, C_COLOR).trim(),
                model.getValueAt(r, C_WIDTH) instanceof Number n ? n.intValue() : 0);
    }

    private String str(int r, int c) { return model.getValueAt(r, c) == null ? "" : String.valueOf(model.getValueAt(r, c)); }

    /** Rows as rules, in table order. dropBlank removes rows without a pattern (use when saving, not for live preview). */
    List<Rule> rules(boolean dropBlank) {
        if (dropBlank) stop();
        List<Rule> out = new ArrayList<>();
        for (int i = 0; i < model.getRowCount(); i++) {
            Rule r = rule(i);
            if (!dropBlank || !r.regex().isEmpty()) out.add(r);
        }
        return out;
    }

    void setRules(List<Rule> rules) {
        stop();
        model.setRowCount(0);
        for (Rule r : rules) model.addRow(row(r));
    }

    /** Match counts aligned with rules(false). */
    void setCounts(int[] counts) {
        updatingCounts = true;
        try {
            for (int i = 0; i < model.getRowCount() && i < counts.length; i++) model.setValueAt(counts[i], i, C_MATCH);
        } finally {
            updatingCounts = false;
        }
        table.repaint();
    }

    /** Inline message: regex errors (all invalid rules, selected one first). */
    private void validateAll() {
        StringBuilder sb = new StringBuilder();
        int bad = 0;
        for (int i = 0; i < model.getRowCount(); i++) {
            String e = rule(i).error();
            if (e != null) {
                if (bad++ < 2) sb.append(sb.length() > 0 ? "   |   " : "").append("Rule ").append(i + 1).append(": ").append(e);
            }
        }
        if (bad > 2) sb.append("   (+").append(bad - 2).append(" more)");
        msg.setForeground(bad > 0 ? ERR_COLOR : UIManager.getColor("Label.disabledForeground"));
        msg.setText(bad > 0 ? sb.toString() : "All regexes are valid. Invalid ones are skipped in the preview and the output.");
    }

    private final class RegexRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, sel, foc, r, c);
            String err = rule(t.convertRowIndexToModel(r)).error();
            l.setBorder(err != null ? BorderFactory.createLineBorder(ERR_COLOR, 2) : BorderFactory.createEmptyBorder(1, 2, 1, 2));
            l.setToolTipText(err);
            if (err != null && !sel) l.setForeground(ERR_COLOR);
            return l;
        }
    }

    private final class ColorRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, sel, foc, r, c);
            String hex = v == null ? "" : String.valueOf(v).trim();
            int rgb = Highlighter.parseColor(hex.isEmpty() ? defaultColor.get() : hex, 0xE02020);
            Color bg = new Color(rgb);
            l.setOpaque(true);
            l.setBackground(bg);
            l.setForeground((bg.getRed() * 299 + bg.getGreen() * 587 + bg.getBlue() * 114) / 1000 > 140 ? Color.BLACK : Color.WHITE);
            l.setText(hex.isEmpty() ? "default" : hex);
            l.setHorizontalAlignment(CENTER);
            l.setBorder(BorderFactory.createLineBorder(UIManager.getColor("Table.gridColor") == null ? Color.GRAY : UIManager.getColor("Table.gridColor")));
            return l;
        }
    }

    /** A swatch button that opens a JColorChooser. */
    private final class ColorEditor extends AbstractCellEditor implements TableCellEditor {
        private final JButton button = new JButton();
        private String value = "";

        ColorEditor() {
            button.addActionListener(e -> {
                int rgb = Highlighter.parseColor(value.isEmpty() ? defaultColor.get() : value, 0xE02020);
                Color c = JColorChooser.showDialog(RulesPanel.this, "Highlight color", new Color(rgb));
                if (c != null) value = String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
                fireEditingStopped();
            });
        }

        @Override public Component getTableCellEditorComponent(JTable t, Object v, boolean sel, int r, int c) {
            value = v == null ? "" : String.valueOf(v);
            button.setText(value.isEmpty() ? "default" : value);
            return button;
        }

        @Override public Object getCellEditorValue() { return value; }
    }
}
