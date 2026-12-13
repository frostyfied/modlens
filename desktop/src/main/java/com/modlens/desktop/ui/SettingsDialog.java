package com.modlens.desktop.ui;

import com.modlens.desktop.storage.DatabaseManager;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;

/** Appearance and the external programs Modlens starts (Python for pack tools, Prism for experiments). */
final class SettingsDialog extends JDialog {

    static final String PYTHON_KEY = "tools.python";
    static final String PRISM_KEY = "tools.prism";

    static String python(DatabaseManager db) { return value(db, PYTHON_KEY, "python"); }

    static String prism(DatabaseManager db) { return value(db, PRISM_KEY, "prismlauncher"); }

    private static String value(DatabaseManager db, String key, String fallback) {
        String saved = db.getAppSetting(key, fallback);
        return saved == null || saved.isBlank() ? fallback : saved.strip();
    }

    /** Explains a failed program start in plain words, or returns null when the program did start. */
    static String missingProgram(Throwable error, String program, String what) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof IOException && String.valueOf(cause.getMessage()).startsWith("Cannot run program")) {
                return what + " could not be started (\"" + program + "\" was not found). "
                        + "Install it, or set its location in Settings.";
            }
        }
        return null;
    }

    private SettingsDialog(Window owner, DatabaseManager db) {
        super(owner, "Settings", ModalityType.APPLICATION_MODAL);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(Ui.padding(16, 18, 12, 18));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridwidth = 3;
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;

        // Appearance
        c.insets = new Insets(0, 0, Ui.px(6), 0);
        form.add(Ui.heading("Appearance"), c);
        ButtonGroup group = new ButtonGroup();
        JPanel themes = Ui.transparent(new FlowLayout(FlowLayout.LEFT, 0, 0));
        for (Theme.Mode mode : Theme.Mode.values()) {
            JRadioButton option = new JRadioButton(mode.label(), Theme.current() == mode);
            option.addActionListener(e -> {
                db.saveAppSetting(Theme.SETTING_KEY, mode.name());
                Theme.apply(mode, true);
                pack();
            });
            group.add(option);
            themes.add(option);
            themes.add(Box.createHorizontalStrut(Ui.px(14)));
        }
        c.insets = new Insets(0, 0, Ui.px(18), 0);
        form.add(themes, c);

        // Programs
        c.insets = new Insets(0, 0, Ui.px(2), 0);
        form.add(Ui.heading("Programs"), c);
        c.insets = new Insets(0, 0, Ui.px(10), 0);
        form.add(Ui.muted("Leave a field empty to use the program found on your PATH."), c);

        JTextField python = pathField(db, PYTHON_KEY, "python");
        JTextField prism = pathField(db, PRISM_KEY, "prismlauncher");
        addProgramRow(form, 0, "Python 3.11 or newer", "Used by Server pack and Experiments", python);
        addProgramRow(form, 1, "Prism Launcher", "Used by Experiments to start Minecraft", prism);

        JButton close = Ui.primary(new JButton("Done"));
        close.addActionListener(e -> {
            db.saveAppSetting(PYTHON_KEY, python.getText().strip());
            db.saveAppSetting(PRISM_KEY, prism.getText().strip());
            dispose();
        });
        getRootPane().setDefaultButton(close);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { close.doClick(); }
        });
        getRootPane().registerKeyboardAction(e -> close.doClick(),
                KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        c.gridy = 20;
        c.insets = new Insets(Ui.px(8), 0, 0, 0);
        c.fill = GridBagConstraints.NONE;
        c.anchor = GridBagConstraints.EAST;
        form.add(close, c);

        setContentPane(form);
        setMinimumSize(new Dimension(Ui.px(520), 0));
        pack();
        setLocationRelativeTo(owner);
    }

    private static JTextField pathField(DatabaseManager db, String key, String placeholder) {
        JTextField field = new JTextField(db.getAppSetting(key, ""), 28);
        field.putClientProperty(com.formdev.flatlaf.FlatClientProperties.PLACEHOLDER_TEXT, placeholder);
        return field;
    }

    private void addProgramRow(JPanel form, int index, String name, String purpose, JTextField field) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 10 + index * 2;
        c.gridx = 0;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(0, 0, Ui.px(2), Ui.px(8));
        c.gridwidth = 3;
        JPanel heading = Ui.transparent(new FlowLayout(FlowLayout.LEFT, 0, 0));
        heading.add(Ui.fieldLabel(name, field));
        heading.add(Box.createHorizontalStrut(Ui.px(8)));
        heading.add(Ui.style(Ui.muted(purpose), "small"));
        form.add(heading, c);

        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, Ui.px(12), Ui.px(8));
        form.add(field, c);
        c.gridx = 2;
        c.gridwidth = 1;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        JButton browse = new JButton("Browse…");
        browse.getAccessibleContext().setAccessibleName("Browse for " + name);
        browse.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("Choose the " + name + " program");
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                field.setText(chooser.getSelectedFile().getAbsolutePath());
            }
        });
        form.add(browse, c);
    }

    static void open(Component parent, DatabaseManager db) {
        new SettingsDialog(SwingUtilities.getWindowAncestor(parent), db).setVisible(true);
    }
}
