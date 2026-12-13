package com.modlens.desktop.ui;

import com.modlens.desktop.discovery.DiscoveredInstance;
import com.modlens.desktop.discovery.InstanceDiscovery;
import com.modlens.desktop.mods.ModFileEntry;
import com.modlens.desktop.mods.ModFileManager;
import com.modlens.desktop.mods.ModMetadataReader;
import com.modlens.desktop.mods.ModToggleResult;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/** Lists the JARs in an instance's mods folder and switches them on or off (.jar / .jar.disabled). */
final class ModLibraryPage extends JPanel {

    private static final int ON = 0, MOD = 1, VERSION = 2, FILE = 3, SIZE = 4, LAST_DISABLED = 5, MODIFIED = 6;

    private final AppContext ctx;
    private final Consumer<String> onInstanceChanged;
    private final JComboBox<DiscoveredInstance> instances = new JComboBox<>();
    private final Ui.Card lockBanner = Ui.card(new BorderLayout());
    private final JLabel lockText = Ui.label("");
    private final Ui.ReadOnlyModel model = new Ui.ReadOnlyModel(
            new String[]{"Enabled", "Mod", "Version", "File", "Size", "Last disabled", "Modified"},
            Boolean.class, String.class, String.class, String.class, Long.class, Long.class, Long.class);
    private final JTable table = Ui.table(model);
    private final TableRowSorter<Ui.ReadOnlyModel> sorter = new TableRowSorter<>(model);
    private final JLabel summary = Ui.muted(" ");
    private final JLabel status = Ui.muted(" ");
    private final JButton undo = new JButton("Undo");
    private final JButton enableSelected = new JButton("Enable selected");
    private final JButton disableSelected = new JButton("Disable selected");
    private final JButton enableAll = new JButton("Enable all");
    private final JButton disableAll = new JButton("Disable all except Modlens");
    private final List<JComponent> editingControls = List.of(enableSelected, disableSelected, enableAll, disableAll, undo);

    private List<ModFileEntry> entries = List.of();
    private final Map<Path, ModMetadataReader.ModMetadata> metadata = new HashMap<>();
    private Path activeDirectory;
    private String show = "All";
    private String search = "";
    private Boolean locked;
    private Map<String, Boolean> undoState = Map.of();
    private boolean adjusting;
    private SwingWorker<?, ?> metadataWorker;

    ModLibraryPage(AppContext ctx, Consumer<String> onInstanceChanged) {
        super(new BorderLayout(0, Ui.px(10)));
        this.ctx = ctx;
        this.onInstanceChanged = onInstanceChanged;
        setOpaque(false);

        // Instance row
        instances.getAccessibleContext().setAccessibleName("Minecraft instance");
        instances.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, focus);
                if (value instanceof DiscoveredInstance instance) setText(instance.name() + "  ·  " + instance.source());
                return this;
            }
        });
        instances.addActionListener(e -> {
            if (!adjusting && instances.getSelectedItem() instanceof DiscoveredInstance instance) select(instance);
        });
        JPanel instanceRow = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        instanceRow.add(Ui.fieldLabel("Instance", instances), BorderLayout.WEST);
        instanceRow.add(instances, BorderLayout.CENTER);
        instanceRow.add(Ui.row(Ui.button("Browse…", this::browse), Ui.button("Open folder", this::openFolder),
                Ui.button("Refresh", this::refresh)), BorderLayout.EAST);

        lockBanner.setBorder(Ui.padding(8, 12, 8, 12));
        lockText.setIconTextGap(Ui.px(8));
        lockBanner.add(lockText, BorderLayout.CENTER);

        JPanel filterRow = Ui.row();
        filterRow.add(Ui.segmented("Show", new String[]{"All", "Enabled", "Disabled"}, "All", value -> { show = value; applyFilter(); }));
        filterRow.add(Ui.searchField("Search by mod name or file", text -> { search = text; applyFilter(); }));
        filterRow.add(summary);

        JPanel north = Ui.transparent(new BorderLayout(0, Ui.px(Ui.GAP)));
        north.add(instanceRow, BorderLayout.NORTH);
        north.add(lockBanner, BorderLayout.CENTER);
        north.add(filterRow, BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);

        configureTable();
        add(Ui.scroll(table), BorderLayout.CENTER);

        // Actions
        enableSelected.addActionListener(e -> apply(selectedEntries(), true));
        disableSelected.addActionListener(e -> apply(selectedEntries(), false));
        enableAll.addActionListener(e -> applyAll(true));
        disableAll.addActionListener(e -> applyAll(false));
        undo.addActionListener(e -> undo());
        undo.setVisible(false);
        enableSelected.setMnemonic(KeyEvent.VK_E);
        disableSelected.setMnemonic(KeyEvent.VK_D);
        JPanel south = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        south.add(Ui.row(enableSelected, disableSelected, Box.createHorizontalStrut(Ui.px(8)), enableAll, disableAll), BorderLayout.WEST);
        JPanel statusRow = Ui.row(status, undo);
        ((FlowLayout) statusRow.getLayout()).setAlignment(FlowLayout.RIGHT);
        south.add(statusRow, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);

        loadInstances();
    }

    // ---- Table ---------------------------------------------------------------------------------

    private void configureTable() {
        table.setRowSorter(sorter);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        table.getAccessibleContext().setAccessibleName("Mods");
        table.getAccessibleContext().setAccessibleDescription(
                "Press Space to switch the selected mods on or off. Changes can be undone.");

        Ui.column(table, ON, 90, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int col) {
                super.getTableCellRendererComponent(t, "", selected, focus, row, col);
                boolean on = Boolean.TRUE.equals(value);
                setIcon(Icons.toggle(on, !Boolean.TRUE.equals(locked)));
                setText(on ? "On" : "Off");
                setIconTextGap(Ui.px(8));
                setForeground(selected ? t.getSelectionForeground() : on ? Ui.TEXT : Ui.MUTED);
                getAccessibleContext().setAccessibleName(on ? "Enabled" : "Disabled");
                return this;
            }
        });
        table.getColumnModel().getColumn(ON).setMaxWidth(Ui.px(110));
        table.getColumnModel().getColumn(ON).setMinWidth(Ui.px(84)); // switch + "Off" must never truncate
        Ui.column(table, MOD, 260, textRenderer(false));
        Ui.column(table, VERSION, 110, textRenderer(false));
        Ui.column(table, FILE, 260, textRenderer(false));
        Ui.column(table, SIZE, 80, textRenderer(true));
        Ui.column(table, LAST_DISABLED, 140, textRenderer(true));
        Ui.column(table, MODIFIED, 140, textRenderer(true));

        // Only a click on the switch itself changes a mod; clicking elsewhere just selects the row.
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (SwingUtilities.isLeftMouseButton(e) && row >= 0 && onSwitch(e.getPoint(), row)) {
                    ModFileEntry entry = entryAt(row);
                    if (entry != null) apply(List.of(entry), !entry.isEnabled());
                }
            }

            @Override public void mouseMoved(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                boolean hand = row >= 0 && onSwitch(e.getPoint(), row) && !Boolean.TRUE.equals(locked);
                table.setCursor(hand ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            }
        };
        table.addMouseListener(mouse);
        table.addMouseMotionListener(mouse);
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("SPACE"), "toggleMods");
        table.getActionMap().put("toggleMods", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                List<ModFileEntry> selected = selectedEntries();
                if (!selected.isEmpty()) apply(selected, selected.stream().anyMatch(m -> !m.isEnabled()));
            }
        });
    }

    private DefaultTableCellRenderer textRenderer(boolean number) {
        SimpleDateFormat dates = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        return new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int col) {
                int column = t.convertColumnIndexToModel(col);
                Object shown = value;
                if (column == SIZE && value instanceof Long bytes) shown = formatSize(bytes);
                if ((column == LAST_DISABLED || column == MODIFIED) && value instanceof Long time) {
                    shown = time <= 0 ? (column == LAST_DISABLED ? "Never" : "Unknown") : dates.format(new Date(time));
                }
                if (shown == null) shown = "—";
                super.getTableCellRendererComponent(t, shown, selected, focus, row, col);
                setHorizontalAlignment(number && column == SIZE ? RIGHT : LEFT);
                boolean on = Boolean.TRUE.equals(model.getValueAt(t.convertRowIndexToModel(row), ON));
                if (!selected) setForeground(on ? Ui.TEXT : Ui.MUTED);
                return this;
            }
        };
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.0f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private boolean onSwitch(Point point, int row) {
        int column = table.columnAtPoint(point);
        if (column < 0 || table.convertColumnIndexToModel(column) != ON) return false;
        Rectangle cell = table.getCellRect(row, column, false);
        return point.x - cell.x <= Ui.px(32) + Ui.px(10);
    }

    private ModFileEntry entryAt(int viewRow) {
        int modelRow = table.convertRowIndexToModel(viewRow);
        return modelRow >= 0 && modelRow < entries.size() ? entries.get(modelRow) : null;
    }

    private List<ModFileEntry> selectedEntries() {
        List<ModFileEntry> selected = new ArrayList<>();
        for (int viewRow : table.getSelectedRows()) {
            ModFileEntry entry = entryAt(viewRow);
            if (entry != null) selected.add(entry);
        }
        return selected;
    }

    // ---- Instances -----------------------------------------------------------------------------

    private void loadInstances() {
        adjusting = true;
        try {
            instances.removeAllItems();
            for (DiscoveredInstance instance : InstanceDiscovery.findKnownInstances()) instances.addItem(instance);
            String saved = ctx.setting("selected_instance_mods_path", null);
            String savedName = ctx.setting("selected_instance_name", null);
            DiscoveredInstance chosen = null;
            if (saved != null && Files.isDirectory(Paths.get(saved))) {
                chosen = find(Paths.get(saved));
                if (chosen == null) {
                    chosen = new DiscoveredInstance(savedName != null ? savedName : Paths.get(saved).getFileName().toString(),
                            Paths.get(saved), "Saved");
                    instances.addItem(chosen);
                }
            }
            if (chosen == null) {
                int best = -1;
                for (int i = 0; i < instances.getItemCount(); i++) {
                    int count = countJars(instances.getItemAt(i).modsDirectory());
                    if (count > best) { best = count; chosen = instances.getItemAt(i); }
                }
            }
            if (chosen != null) instances.setSelectedItem(chosen);
        } finally {
            adjusting = false;
        }
        if (instances.getSelectedItem() instanceof DiscoveredInstance instance) select(instance);
        else refresh();
    }

    private DiscoveredInstance find(Path modsDirectory) {
        Path wanted = modsDirectory.toAbsolutePath().normalize();
        for (int i = 0; i < instances.getItemCount(); i++) {
            if (instances.getItemAt(i).modsDirectory().toAbsolutePath().normalize().equals(wanted)) return instances.getItemAt(i);
        }
        return null;
    }

    private static int countJars(Path directory) {
        if (directory == null || !Files.isDirectory(directory)) return 0;
        try (var files = Files.list(directory)) {
            return (int) files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".jar") || n.endsWith(".jar.disabled")).count();
        } catch (Exception e) {
            return 0;
        }
    }

    private void select(DiscoveredInstance instance) {
        activeDirectory = instance.modsDirectory();
        ctx.saveSetting("selected_instance_mods_path", activeDirectory.toAbsolutePath().toString());
        ctx.saveSetting("selected_instance_name", instance.name());
        onInstanceChanged.accept(instance.name());
        undoState = Map.of();
        undo.setVisible(false);
        status.setText(" ");
        refresh();
    }

    /** Selects the folder of a running game, adding it to the list if needed. */
    void selectOrAddInstanceFolder(Path modsDirectory, String label) {
        if (modsDirectory == null) return;
        DiscoveredInstance existing = find(modsDirectory);
        if (existing == null) {
            existing = new DiscoveredInstance(label, modsDirectory.toAbsolutePath().normalize(), "Running game");
            instances.addItem(existing);
        }
        if (instances.getSelectedItem() != existing) instances.setSelectedItem(existing);
    }

    Path activeModsDirectory() { return activeDirectory; }

    String instanceName() {
        return instances.getSelectedItem() instanceof DiscoveredInstance instance ? instance.name() : null;
    }

    private void browse() {
        JFileChooser chooser = new JFileChooser(activeDirectory != null ? activeDirectory.toFile() : null);
        chooser.setDialogTitle("Choose a Minecraft instance or its mods folder");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path selected = chooser.getSelectedFile().toPath();
        Path mods = selected;
        for (String candidate : new String[]{"minecraft/mods", ".minecraft/mods", "mods"}) {
            if (Files.isDirectory(selected.resolve(candidate))) { mods = selected.resolve(candidate); break; }
        }
        String name = (mods.getParent() != null && mods.getFileName().toString().equals("mods") && mods.getParent().getParent() != null
                && mods.getParent().getFileName().toString().contains("minecraft"))
                ? mods.getParent().getParent().getFileName().toString() : selected.getFileName().toString();
        selectOrAddInstanceFolder(mods, name);
    }

    private void openFolder() {
        if (activeDirectory == null || !Files.isDirectory(activeDirectory)) {
            JOptionPane.showMessageDialog(this, "The mods folder for this instance does not exist.", "Folder not found",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            Desktop.getDesktop().open(activeDirectory.toFile());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Could not open the folder: " + e.getMessage(), "Folder not opened",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    // ---- Loading -------------------------------------------------------------------------------

    void refresh() {
        updateLock();
        Set<String> selected = new HashSet<>();
        for (ModFileEntry entry : selectedEntries()) selected.add(entry.baseName());
        entries = activeDirectory != null && Files.isDirectory(activeDirectory)
                ? ModFileManager.scanMods(activeDirectory, ctx.db()) : List.of();
        model.setRowCount(0);
        for (ModFileEntry entry : entries) {
            ModMetadataReader.ModMetadata meta = metadata.get(entry.path());
            model.addRow(new Object[]{entry.isEnabled(), meta != null ? meta.displayName() : entry.baseName(),
                    meta != null ? meta.version() : null, entry.fileName(), entry.fileSizeBytes(),
                    entry.lastDisabledEpochMs(), entry.lastModifiedEpochMs()});
        }
        applyFilter();
        for (int view = 0; view < table.getRowCount(); view++) {
            ModFileEntry entry = entryAt(view);
            if (entry != null && selected.contains(entry.baseName())) table.addRowSelectionInterval(view, view);
        }
        loadMetadata();
    }

    /** Reads names and versions from the JARs in the background, then fills them in. */
    private void loadMetadata() {
        List<ModFileEntry> missing = entries.stream().filter(e -> !metadata.containsKey(e.path())).toList();
        if (missing.isEmpty()) return;
        if (metadataWorker != null) metadataWorker.cancel(true);
        metadataWorker = new SwingWorker<Map<Path, ModMetadataReader.ModMetadata>, Void>() {
            @Override protected Map<Path, ModMetadataReader.ModMetadata> doInBackground() {
                Map<Path, ModMetadataReader.ModMetadata> found = new HashMap<>();
                for (ModFileEntry entry : missing) {
                    if (isCancelled()) break;
                    ModMetadataReader.read(entry.path()).ifPresent(meta -> found.put(entry.path(), meta));
                }
                return found;
            }

            @Override protected void done() {
                if (isCancelled()) return;
                try {
                    metadata.putAll(get());
                } catch (Exception e) {
                    return;
                }
                for (int row = 0; row < entries.size() && row < model.getRowCount(); row++) {
                    ModMetadataReader.ModMetadata meta = metadata.get(entries.get(row).path());
                    if (meta == null) continue;
                    model.setValueAt(meta.displayName(), row, MOD);
                    model.setValueAt(meta.version(), row, VERSION);
                }
            }
        };
        metadataWorker.execute();
    }

    private void applyFilter() {
        List<RowFilter<Ui.ReadOnlyModel, Integer>> filters = new ArrayList<>();
        if (!show.equals("All")) {
            boolean wantOn = show.equals("Enabled");
            filters.add(new RowFilter<>() {
                @Override public boolean include(Entry<? extends Ui.ReadOnlyModel, ? extends Integer> entry) {
                    return Boolean.valueOf(wantOn).equals(entry.getValue(ON));
                }
            });
        }
        if (!search.isBlank()) {
            String needle = search.toLowerCase(Locale.ROOT);
            filters.add(new RowFilter<>() {
                @Override public boolean include(Entry<? extends Ui.ReadOnlyModel, ? extends Integer> entry) {
                    return String.valueOf(entry.getValue(MOD)).toLowerCase(Locale.ROOT).contains(needle)
                            || String.valueOf(entry.getValue(FILE)).toLowerCase(Locale.ROOT).contains(needle);
                }
            });
        }
        sorter.setRowFilter(filters.isEmpty() ? null : RowFilter.andFilter(filters));
        long on = entries.stream().filter(ModFileEntry::isEnabled).count();
        String counts = Ui.grouped(entries.size()) + " mods · " + Ui.grouped(on) + " on · " + Ui.grouped(entries.size() - on) + " off";
        summary.setText(table.getRowCount() == entries.size() ? counts : "Showing " + Ui.grouped(table.getRowCount()) + " of " + counts);
        updateButtons();
    }

    // ---- Lock ----------------------------------------------------------------------------------

    /** Called often by the main window; only repaints when the running state changes. */
    void updateLock() {
        boolean running = ctx.isMinecraftRunning();
        if (locked != null && locked == running) return;
        locked = running;
        if (running) {
            var session = ctx.session();
            String pid = session != null && session.pid() > 0 ? " (process " + session.pid() + ")" : "";
            lockText.setText("Minecraft is running" + pid + ". Close the game to enable or disable mods.");
            lockText.setIcon(Icons.lock(true, Ui.WARNING));
            lockText.setForeground(Ui.TEXT);
            lockBanner.tint(Ui.WARNING_SURFACE, Ui.WARNING);
        } else {
            lockText.setText("Minecraft is closed. Changes take effect the next time the game starts.");
            lockText.setIcon(Icons.lock(false, Ui.MUTED));
            lockText.setForeground(Ui.MUTED);
            lockBanner.tint(Ui.SURFACE_ALT, Ui.SURFACE_ALT);
        }
        updateButtons();
        table.repaint();
    }

    private void updateButtons() {
        boolean editable = !Boolean.TRUE.equals(locked);
        boolean anySelected = table.getSelectedRowCount() > 0;
        enableSelected.setEnabled(editable && anySelected);
        disableSelected.setEnabled(editable && anySelected);
        enableAll.setEnabled(editable && !entries.isEmpty());
        disableAll.setEnabled(editable && !entries.isEmpty());
        undo.setEnabled(editable);
        String reason = editable ? null : "Close Minecraft to change mods";
        for (JComponent control : editingControls) control.setToolTipText(reason);
        if (editable && !anySelected) {
            enableSelected.setToolTipText("Select one or more mods first");
            disableSelected.setToolTipText("Select one or more mods first");
        }
    }

    // ---- Changes -------------------------------------------------------------------------------

    private boolean ensureClosed() {
        updateLock();
        if (!Boolean.TRUE.equals(locked)) return true;
        JOptionPane.showMessageDialog(this, "Close Minecraft before changing mods, so no files are in use.",
                "Minecraft is running", JOptionPane.WARNING_MESSAGE);
        return false;
    }

    private void applyAll(boolean enable) {
        if (!ensureClosed() || activeDirectory == null) return;
        String question = enable ? "Enable every mod in this folder?" : "Disable every mod in this folder except Modlens?";
        int answer = JOptionPane.showConfirmDialog(this, question + "\n" + activeDirectory + "\n\nYou can undo this afterwards.",
                enable ? "Enable all mods" : "Disable all mods", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.OK_OPTION) apply(entries, enable);
    }

    private void apply(List<ModFileEntry> targets, boolean enable) {
        if (!ensureClosed()) return;
        Map<String, Boolean> previous = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();
        for (ModFileEntry entry : targets) {
            if (entry.isEnabled() == enable) continue;
            if (!enable && entry.isModlens()) {
                if (targets.size() == 1) failures.add(entry.baseName() + ": Modlens has to stay enabled to measure the game.");
                continue;
            }
            ModToggleResult result = ModFileManager.setModEnabled(entry, enable, ctx.db(), false);
            if (result.success()) previous.put(entry.baseName(), entry.isEnabled());
            else failures.add(entry.baseName() + ": " + result.message());
        }
        refresh();
        undoState = previous;
        undo.setVisible(!previous.isEmpty());
        String verb = enable ? "Enabled " : "Disabled ";
        status.setText(previous.isEmpty() && failures.isEmpty() ? "Nothing to change"
                : verb + previous.size() + (previous.size() == 1 ? " mod" : " mods")
                + (failures.isEmpty() ? "" : " · " + failures.size() + " could not be changed"));
        status.setForeground(failures.isEmpty() ? Ui.MUTED : Ui.DANGER);
        if (!failures.isEmpty()) {
            JOptionPane.showMessageDialog(this, String.join("\n", failures), "Some mods were not changed",
                    JOptionPane.WARNING_MESSAGE);
        }
    }

    private void undo() {
        if (undoState.isEmpty() || !ensureClosed()) return;
        int restored = 0;
        for (Map.Entry<String, Boolean> change : undoState.entrySet()) {
            for (ModFileEntry entry : ModFileManager.scanMods(activeDirectory, ctx.db())) {
                if (entry.baseName().equals(change.getKey())
                        && ModFileManager.setModEnabled(entry, change.getValue(), ctx.db(), false).success()) {
                    restored++;
                }
            }
        }
        undoState = Map.of();
        undo.setVisible(false);
        refresh();
        status.setText("Undid the last change (" + restored + (restored == 1 ? " mod)" : " mods)"));
        status.setForeground(Ui.MUTED);
    }
}
