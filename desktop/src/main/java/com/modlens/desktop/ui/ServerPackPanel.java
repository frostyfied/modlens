package com.modlens.desktop.ui;

import com.google.gson.*;
import com.modlens.desktop.storage.DatabaseManager;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

final class ServerPackPanel extends JPanel {
    private final DatabaseManager db;
    private final Supplier<Path> selected;
    private final JTextField source = new JTextField(34);
    private final JTextField manifest = new JTextField(30);
    private final JCheckBox online = new JCheckBox("Look up release hashes on Modrinth");
    private final JLabel status = new JLabel("Choose the client pack to scan.");
    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"Decision", "Classification", "Filename", "Mod IDs and versions", "Evidence", "Mod", "Version", "Server decision"}, 0) {
        @Override public boolean isCellEditable(int row, int column) {
            return column == 0 && rows.get(row).getAsJsonObject().get("enabled").getAsBoolean();
        }
    };
    private final JTable table = new JTable(model);
    private final JButton settings = new JButton("Source settings");
    private final JLabel sourceName = new JLabel();
    private final JButton scan = new JButton("Scan");
    private final JButton copy = new JButton("Copy exclusion list");
    private final JButton save = new JButton("Save review report");
    private final JButton export = new JButton("Create server mods folder");
    private final JButton validate = new JButton("Test exported folder");
    private JsonArray rows = new JsonArray();
    private JsonObject report;
    private Path lastExport;
    private boolean loading;
    private String scannedSource, scannedManifest;
    private boolean scannedOnline;
    private final JComboBox<String> decision = new JComboBox<>(new String[]{"Auto", "Keep", "Exclude"});
    private final JLabel modName = new JLabel("Select a mod");
    private final JLabel summary = new JLabel();
    private final JTextField search = new JTextField(16);
    private final ButtonGroup filters = new ButtonGroup();
    private final javax.swing.table.TableRowSorter<DefaultTableModel> sorter = new javax.swing.table.TableRowSorter<>(model);
    private boolean inspecting;
    private final JTextArea details = new JTextArea(4, 50);

    ServerPackPanel(DatabaseManager db, Supplier<Path> selected) {
        super(new BorderLayout(Ui.px(6), Ui.px(8)));
        this.db = db;
        this.selected = selected;
        setOpaque(false);
        JPanel header = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        Ui.style(sourceName, "h4");
        sourceName.setText("No pack scanned yet");
        settings.setText("Choose source…");
        settings.addActionListener(e -> configureSource());
        header.add(Ui.row(Ui.muted("Client pack"), sourceName, settings, scan), BorderLayout.CENTER);
        export.setText("Export server mods…");
        Ui.primary(export);
        header.add(Ui.row(export), BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel list = Ui.transparent(new BorderLayout());
        JPanel toolbar = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        toolbar.setBorder(Ui.padding(0, 0, 6, 0));
        JPanel filterRow = Ui.row();
        for (String name : List.of("All mods", "Included", "Excluded", "Needs review")) {
            JToggleButton button = new JToggleButton(name);
            button.setActionCommand(name);
            filters.add(button);
            button.setSelected(name.equals("All mods"));
            button.addActionListener(e -> refreshFilter());
            filterRow.add(button);
        }
        search.putClientProperty(com.formdev.flatlaf.FlatClientProperties.PLACEHOLDER_TEXT, "Search mods or files");
        search.putClientProperty(com.formdev.flatlaf.FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        search.getAccessibleContext().setAccessibleName("Search mods or files");
        filterRow.add(search);
        toolbar.add(filterRow, BorderLayout.CENTER);
        toolbar.add(summary, BorderLayout.EAST);
        summary.setForeground(Ui.MUTED);
        list.add(toolbar, BorderLayout.NORTH);
        table.setRowSorter(sorter);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setShowVerticalLines(false);
        table.getTableHeader().setReorderingAllowed(false);
        table.getAccessibleContext().setAccessibleName("Mods in the client pack");
        for (int i = 0; i < 5; i++) table.removeColumn(table.getColumnModel().getColumn(0));
        table.getColumnModel().getColumn(0).setPreferredWidth(Ui.px(230));
        table.getColumnModel().getColumn(0).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable grid, Object value, boolean active,
                    boolean focused, int row, int col) {
                super.getTableCellRendererComponent(grid, value, active, focused, row, col);
                setFont(grid.getFont().deriveFont(Font.BOLD));
                return this;
            }
        });
        table.getColumnModel().getColumn(2).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable grid, Object value, boolean active,
                    boolean focused, int row, int col) {
                super.getTableCellRendererComponent(grid, value, active, focused, row, col);
                String text = String.valueOf(value);
                // The word carries the meaning; the colour and shape only repeat it.
                setIcon(switch (text) {
                    case "Include" -> Icons.status(Ui.Status.GOOD);
                    case "Exclude" -> Icons.status(Ui.Status.BAD);
                    default -> null;
                });
                if (!active) setForeground(switch (text) {
                    case "Include" -> Ui.SUCCESS;
                    case "Exclude" -> Ui.DANGER;
                    default -> Ui.MUTED;
                });
                return this;
            }
        });
        list.add(Ui.scroll(table), BorderLayout.CENTER);
        Ui.Card inspector = Ui.card(new BorderLayout(0, Ui.px(12)));
        inspector.tint(Ui.SURFACE_ALT, Ui.BORDER);
        JPanel metadata = Ui.transparent(new GridLayout(0, 1, 0, Ui.px(4)));
        metadata.add(Ui.style(Ui.muted("Selected mod"), "small"));
        Ui.style(modName, "h3");
        metadata.add(modName);
        metadata.add(Ui.fieldLabel("Server decision", decision));
        metadata.add(decision);
        inspector.add(metadata, BorderLayout.NORTH);
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        details.setOpaque(false);
        details.getAccessibleContext().setAccessibleName("Details for the selected mod");
        var evidence = new JScrollPane(details);
        evidence.setBorder(null);
        evidence.setOpaque(false);
        evidence.getViewport().setOpaque(false);
        inspector.add(evidence, BorderLayout.CENTER);
        inspector.setMinimumSize(new Dimension(Ui.px(220), Ui.px(130)));
        JPanel inspectorWrap = Ui.transparent(new BorderLayout());
        inspectorWrap.setBorder(Ui.padding(0, 10, 0, 0));
        inspectorWrap.add(inspector);
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, list, inspectorWrap);
        split.setResizeWeight(.72);
        split.setDividerLocation(Ui.px(560));
        split.setBorder(null);
        split.setOpaque(false);
        add(split, BorderLayout.CENTER);
        var footer = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        footer.add(status, BorderLayout.CENTER);
        status.setForeground(Ui.MUTED);
        copy.setText("Copy exclusion list");
        save.setText("Save review…");
        validate.setText("Test export on a server…");
        footer.add(Ui.row(copy, save, validate), BorderLayout.EAST);
        add(footer, BorderLayout.SOUTH);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void changedUpdate(javax.swing.event.DocumentEvent e) { refreshFilter(); }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { refreshFilter(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { refreshFilter(); }
        });
        decision.addActionListener(e -> {
            int view = table.getSelectedRow();
            if (inspecting || loading || view < 0) return;
            int index = table.convertRowIndexToModel(view);
            model.setValueAt(decision.getSelectedItem(), index, 0);
            model.setValueAt(outcome(index), index, 7);
            refreshFilter();
        });
        scan.addActionListener(e -> scan());
        copy.addActionListener(e -> copyList());
        save.addActionListener(e -> publish(false));
        export.addActionListener(e -> publish(true));
        validate.addActionListener(e -> validateExport());
        model.addTableModelListener(e -> {
            if (loading || report == null || e.getColumn() != 0) return;
            var row = rows.get(e.getFirstRow()).getAsJsonObject();
            db.saveAppSetting(key(row), model.getValueAt(e.getFirstRow(), 0).toString());
            status.setText("Decision saved for this file hash. Dependencies will be checked on export.");
        });
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!loading && !e.getValueIsAdjusting()) inspectSelection();
        });
        source.setText(db.getAppSetting("serverpack.source", ""));
        if (source.getText().isBlank()) useSelected();
        inspectSelection();
        setBusy(false);
    }

    private void configureSource() {
        String oldSource = source.getText(), oldManifest = manifest.getText();
        boolean wasOnline = online.isSelected();
        JPanel form = new JPanel(new GridLayout(0, 1, 0, 4));
        form.add(new JLabel("Client instance or mods folder"));
        form.add(source);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton browse = new JButton("Browse folder");
        browse.addActionListener(e -> choose(source, true));
        buttons.add(browse);
        JButton use = new JButton("Use selected instance");
        use.addActionListener(e -> useSelected());
        buttons.add(use);
        form.add(buttons);
        form.add(new JLabel("Optional pack manifest"));
        form.add(manifest);
        JButton index = new JButton("Choose manifest");
        index.addActionListener(e -> choose(manifest, false));
        form.add(index);
        form.add(online);
        if (JOptionPane.showConfirmDialog(this, form, "Scan source", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) scan();
        else {
            source.setText(oldSource);
            manifest.setText(oldManifest);
            online.setSelected(wasOnline);
        }
    }

    private String outcome(int idx) {
        var row = rows.get(idx).getAsJsonObject();
        if (!row.get("enabled").getAsBoolean()) return "Disabled";
        return switch (model.getValueAt(idx, 0).toString()) {
            case "Keep" -> "Include";
            case "Exclude" -> "Exclude";
            default -> row.get("include").getAsBoolean() ? "Include" : "Exclude";
        };
    }

    private void refreshFilter() {
        String pattern = search.getText().strip().toLowerCase(java.util.Locale.ROOT);
        sorter.setRowFilter(new RowFilter<>() {
            public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                int idx = entry.getIdentifier();
                String text = (entry.getStringValue(5) + " " + entry.getStringValue(2) + " " + entry.getStringValue(3))
                        .toLowerCase(java.util.Locale.ROOT);
                return text.contains(pattern) && switch (filters.getSelection().getActionCommand()) {
                    case "Included" -> outcome(idx).equals("Include");
                    case "Excluded" -> outcome(idx).equals("Exclude");
                    case "Needs review" -> entry.getStringValue(1).equals("Needs review") && entry.getStringValue(0).equals("Auto");
                    default -> true;
                };
            }
        });
        int kept = 0, excluded = 0;
        for (int i = 0; i < model.getRowCount(); i++) {
            if (outcome(i).equals("Include")) kept++;
            if (outcome(i).equals("Exclude")) excluded++;
        }
        summary.setText(kept + " included  ·  " + excluded + " excluded");
        if (table.getRowCount() > 0 && table.getSelectedRow() < 0) table.setRowSelectionInterval(0, 0);
        inspectSelection();
    }

    private void inspectSelection() {
        int view = table.getSelectedRow();
        inspecting = true;
        try {
            decision.setEnabled(view >= 0 && table.isEnabled() && rows.get(table.convertRowIndexToModel(view)).getAsJsonObject().get("enabled").getAsBoolean());
            if (view < 0) {
                modName.setText("Select a mod");
                details.setText("");
                return;
            }
            int idx = table.convertRowIndexToModel(view);
            modName.setText(model.getValueAt(idx, 5).toString());
            decision.setSelectedItem(model.getValueAt(idx, 0));
            details.setText("Evidence\n" + model.getValueAt(idx, 4) + "\n\nClassification\n" + model.getValueAt(idx, 1)
                    + "\n\nInstalled file\n" + model.getValueAt(idx, 2) + "\n\nMod IDs and versions\n" + model.getValueAt(idx, 3));
            details.setCaretPosition(0);
        } finally { inspecting = false; }
    }

    private String key(JsonObject row) {
        return "serverpack.choice." + report.get("source").getAsString() + "." + row.get("sha256").getAsString();
    }

    private void useSelected() {
        var path = selected.get();
        if (path != null) source.setText(path.toString());
    }

    private void choose(JTextField field, boolean directory) {
        var chooser = new JFileChooser();
        chooser.setFileSelectionMode(directory ? JFileChooser.DIRECTORIES_ONLY : JFileChooser.FILES_ONLY);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) field.setText(chooser.getSelectedFile().toString());
    }

    private ArrayList<String> scanArgs() {
        var args = new ArrayList<>(List.of(source.getText().trim()));
        if (!manifest.getText().isBlank()) args.addAll(List.of("--manifest", manifest.getText().trim()));
        if (online.isSelected()) args.add("--online");
        return args;
    }

    private void scan() {
        if (source.getText().isBlank()) useSelected();
        if (source.getText().isBlank()) { status.setText("Select a source folder."); return; }
        scannedSource = source.getText().trim();
        try {
            Path folder = Path.of(scannedSource).toAbsolutePath().normalize();
            while (folder.getParent() != null && List.of("mods", ".minecraft", "minecraft").contains(folder.getFileName().toString()))
                folder = folder.getParent();
            sourceName.setText(folder.getFileName() == null ? folder.toString() : folder.getFileName().toString());
            sourceName.setToolTipText(scannedSource);
        } catch (InvalidPathException e) {
            status.setText("Choose a valid source folder.");
            return;
        }
        scannedManifest = manifest.getText();
        scannedOnline = online.isSelected();
        var args = scanArgs();
        report = null;
        lastExport = null;
        model.setRowCount(0);
        run("Scanning installed files...", args, null, null, result -> {
            report = result;
            rows = result.getAsJsonArray("rows");
            db.saveAppSetting("serverpack.source", scannedSource);
            loading = true;
            try {
                for (var entry : rows) {
                    var row = entry.getAsJsonObject();
                    var notes = new ArrayList<String>();
                    for (var signal : row.getAsJsonArray("signals")) notes.add(signal.getAsJsonArray().get(1).getAsString());
                    for (var note : row.getAsJsonArray("notes")) notes.add(note.getAsString());
                    model.addRow(new Object[]{db.getAppSetting(key(row), "Auto"), row.get("status").getAsString(),
                            row.get("filename").getAsString(), row.getAsJsonObject("mods").entrySet().stream().map(mod -> mod.getKey()
                                    + (mod.getValue().isJsonNull() ? "" : "  " + mod.getValue().getAsString()))
                                    .collect(java.util.stream.Collectors.joining(", ")), String.join("  ", notes), row.get("name").getAsString(),
                            row.getAsJsonObject("mods").entrySet().stream().map(entryValue -> entryValue.getValue().isJsonNull()
                                    ? "—" : entryValue.getValue().getAsString()).distinct().collect(java.util.stream.Collectors.joining(", ")), ""});
                    int idx = model.getRowCount() - 1;
                    model.setValueAt(outcome(idx), idx, 7);
                }
            } finally { loading = false; }
            status.setText(rows.size() + " files scanned");
            refreshFilter();
            if (!result.getAsJsonArray("issues").isEmpty() || !result.getAsJsonArray("warnings").isEmpty()) {
                details.append("\n\nScan findings\n" + result.get("issues") + "\n" + result.get("warnings"));
            }
        });
    }

    private void copyList() {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
        var lines = new ArrayList<String>();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i).getAsJsonObject();
            String choice = model.getValueAt(i, 0).toString();
            if (row.get("enabled").getAsBoolean() && ("Exclude".equals(choice) ||
                    ("Auto".equals(choice) && !row.get("include").getAsBoolean()))) {
                lines.add(row.get("filename").getAsString() + "\t" +
                        ("Exclude".equals(choice) ? "Manual exclusion" : model.getValueAt(i, 4)));
            }
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(String.join("\n", lines)), null);
        status.setText("Copied " + lines.size() + " exclusions.");
    }

    private void publish(boolean createFolder) {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
        if (!source.getText().equals(scannedSource) || !manifest.getText().equals(scannedManifest) || online.isSelected() != scannedOnline) {
            status.setText("Scan the changed selection before exporting."); return;
        }
        if (createFolder) {
            var included = new DefaultListModel<String>();
            for (int i = 0; i < model.getRowCount(); i++) {
                if (outcome(i).equals("Include")) included.addElement(model.getValueAt(i, 2).toString());
            }
            var list = new JList<>(included);
            list.setVisibleRowCount(Math.max(2, Math.min(10, included.size())));
            if (JOptionPane.showConfirmDialog(this, new JScrollPane(list), "Export " + included.size() + " server JARs",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        }
        var chooser = new JFileChooser();
        chooser.setDialogTitle(createFolder ? "Name a new server export folder" : "Save the current review");
        chooser.setSelectedFile(new java.io.File(createFolder ? "ServerPack" : "server-mods-review.json"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        var target = chooser.getSelectedFile().toPath().toAbsolutePath();
        var choices = new JsonObject();
        for (int i = 0; i < rows.size(); i++)
            choices.addProperty(rows.get(i).getAsJsonObject().get("sha256").getAsString(), model.getValueAt(i, 0).toString());
        var args = scanArgs();
        if (createFolder) args.addAll(List.of("--export", target.toString()));
        run("Checking reviewed files...", args, report, choices, result -> {
            if (!createFolder) {
                try {
                    Files.writeString(target, new GsonBuilder().setPrettyPrinting().create().toJson(result),
                            StandardOpenOption.CREATE_NEW);
                    status.setText("Saved review to " + target);
                } catch (java.io.IOException ex) { status.setText("Could not save report: " + ex.getMessage()); }
                return;
            }
            lastExport = target;
            long kept = result.getAsJsonArray("rows").asList().stream().filter(r -> r.getAsJsonObject().get("include").getAsBoolean()).count();
            status.setText("Exported " + kept + " JARs to " + target.resolve("mods"));
            details.setText("Exclusions and the full decision report are in " + target);
        });
    }

    private void validateExport() {
        var chooser = new JFileChooser(db.getAppSetting("serverpack.fixture", System.getProperty("user.home")));
        chooser.setDialogTitle("Choose an installed Forge or NeoForge server fixture");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        var fixture = chooser.getSelectedFile().toPath();
        db.saveAppSetting("serverpack.fixture", fixture.toString());
        var output = lastExport.resolveSibling(lastExport.getFileName() + "-test-" + UUID.randomUUID().toString().substring(0, 8));
        details.setText("Validation logs: " + output);
        run("Starting a disposable dedicated server...", new ArrayList<>(List.of(lastExport.toString(), "--validate-existing",
                "--fixture", fixture.toString(), "--validation-out", output.toString())), null, null, result -> {
            status.setText("Server validation: " + result.get("status").getAsString());
            details.setText("Logs: " + output);
        });
    }

    private void setBusy(boolean busy) {
        settings.setEnabled(!busy);
        scan.setEnabled(!busy);
        table.setEnabled(!busy);
        decision.setEnabled(!busy && table.getSelectedRow() >= 0 && rows.get(table.convertRowIndexToModel(table.getSelectedRow())).getAsJsonObject().get("enabled").getAsBoolean());
        source.setEnabled(!busy);
        manifest.setEnabled(!busy);
        online.setEnabled(!busy);
        copy.setEnabled(!busy && report != null);
        save.setEnabled(!busy && report != null);
        export.setEnabled(!busy && report != null);
        validate.setEnabled(!busy && lastExport != null);
    }

    private void run(String message, ArrayList<String> args, JsonObject expected, JsonObject choices,
                     java.util.function.Consumer<JsonObject> success) {
        status.setText(message);
        setBusy(true);
        String python = SettingsDialog.python(db);
        new SwingWorker<JsonObject, Void>() {
            @Override protected JsonObject doInBackground() throws Exception {
                var dir = Files.createTempDirectory("modlens-server-pack-");
                try {
                    for (String script : List.of("server_pack.py", "experiments.py")) {
                        try (var src = ServerPackPanel.class.getResourceAsStream("/" + script)) {
                            if (src == null) throw new java.io.IOException("Missing bundled " + script);
                            Files.copy(src, dir.resolve(script));
                        }
                    }
                    if (expected != null) {
                        Files.writeString(dir.resolve("expected.json"), expected.toString());
                        Files.writeString(dir.resolve("choices.json"), choices.toString());
                        args.addAll(List.of("--expected", dir.resolve("expected.json").toString(), "--decisions", dir.resolve("choices.json").toString()));
                    }
                    var cmd = new ArrayList<>(List.of(python, "-B", "-X", "utf8", dir.resolve("server_pack.py").toString()));
                    cmd.addAll(args);
                    var process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
                    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    if (process.waitFor() != 0) throw new java.io.IOException(output);
                    return JsonParser.parseString(output).getAsJsonObject();
                } finally {
                    for (String name : List.of("server_pack.py", "experiments.py", "choices.json", "expected.json"))
                        Files.deleteIfExists(dir.resolve(name));
                    Files.deleteIfExists(dir);
                }
            }
            @Override protected void done() {
                try { success.accept(get()); }
                catch (Exception e) {
                    String friendly = SettingsDialog.missingProgram(e, python, "Python 3.11 or newer");
                    status.setText(friendly != null ? friendly : "That did not work. The details are on the right.");
                    details.setText(friendly != null
                            ? friendly + "\n\nServer pack tools run as a Python script bundled with Modlens."
                            : e.getCause() == null ? e.toString() : e.getCause().getMessage());
                } finally { setBusy(false); }
            }
        }.execute();
    }
}

