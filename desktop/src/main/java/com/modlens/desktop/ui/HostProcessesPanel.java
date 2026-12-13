package com.modlens.desktop.ui;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/** Samples accessible OS process counters while the page is visible, so other programs competing with the game show up. */
final class HostProcessesPanel extends JPanel {
    private record Sample(long pid, String name, Instant start, Long cpuNanos) {}
    private record Usage(Sample sample, Double percent) {}
    private record Snapshot(long time, Map<Long, Sample> samples) {}

    private final Ui.ReadOnlyModel model = new Ui.ReadOnlyModel(
            new String[]{"Process", "PID", "CPU (% of one core)"}, String.class, Long.class, Double.class);
    private final JTable table = Ui.table(model);
    private final TableRowSorter<Ui.ReadOnlyModel> sorter = new TableRowSorter<>(model);
    private final JCheckBox javaOnly = new JCheckBox("Java processes only");
    private final JLabel status = Ui.muted("Sampling every 1.5 seconds while this page is open.");
    private final LongSupplier minecraftPid;
    private String query = "";
    private Snapshot previous;
    private boolean busy;

    HostProcessesPanel(LongSupplier minecraftPid) {
        super(new BorderLayout(0, Ui.px(8)));
        this.minecraftPid = minecraftPid;
        setOpaque(false);

        JTextField search = Ui.searchField("Search processes", text -> { query = text; applyFilter(); });
        javaOnly.addActionListener(e -> applyFilter());
        JPanel toolbar = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        toolbar.add(Ui.row(search, javaOnly), BorderLayout.WEST);
        toolbar.add(legend(), BorderLayout.EAST);
        add(toolbar, BorderLayout.NORTH);

        table.setRowSorter(sorter);
        sorter.setSortKeys(List.of(new RowSorter.SortKey(2, SortOrder.DESCENDING)));
        table.getAccessibleContext().setAccessibleName("Processes");
        Ui.column(table, 0, 280, new HighlightRenderer(false));
        Ui.column(table, 1, 80, new HighlightRenderer(true));
        Ui.column(table, 2, 140, new HighlightRenderer(true));
        add(Ui.scroll(table), BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);

        var timer = new Timer(1500, event -> sample());
        addHierarchyListener(event -> {
            if (isShowing()) {
                if (!timer.isRunning()) {
                    timer.start();
                    sample();
                }
            } else {
                timer.stop();
                previous = null;
            }
        });
    }

    private static JComponent legend() {
        JLabel label = Ui.muted("Minecraft is shown in bold with a dot");
        label.setIcon(Icons.dot(Ui.ACCENT_TEXT));
        return label;
    }

    private void applyFilter() {
        RowFilter<Ui.ReadOnlyModel, Integer> text = Ui.contains(query);
        RowFilter<Ui.ReadOnlyModel, Integer> java = new RowFilter<>() {
            @Override public boolean include(Entry<? extends Ui.ReadOnlyModel, ? extends Integer> entry) {
                return entry.getStringValue(0).toLowerCase(Locale.ROOT).startsWith("java"); // java and javaw
            }
        };
        if (text != null && javaOnly.isSelected()) sorter.setRowFilter(RowFilter.andFilter(List.of(text, java)));
        else if (text != null) sorter.setRowFilter(text);
        else sorter.setRowFilter(javaOnly.isSelected() ? java : null);
    }

    private final class HighlightRenderer extends DefaultTableCellRenderer {
        private final boolean number;

        HighlightRenderer(boolean number) { this.number = number; }

        @Override public Component getTableCellRendererComponent(JTable grid, Object value, boolean selected,
                                                                 boolean focused, int row, int column) {
            super.getTableCellRendererComponent(grid, value, selected, focused, row, column);
            setHorizontalAlignment(number ? RIGHT : LEFT);
            if (value == null) setText(number ? "—" : "");
            else if (value instanceof Double d) setText(String.format("%.1f", d));
            Object pid = grid.getModel().getValueAt(grid.convertRowIndexToModel(row), 1);
            boolean game = pid instanceof Long id && id == minecraftPid.getAsLong();
            setFont(game ? grid.getFont().deriveFont(Font.BOLD) : grid.getFont());
            setIcon(game && column == 0 ? Icons.dot(Ui.ACCENT_TEXT) : null);
            if (!selected) setForeground(game ? Ui.ACCENT_TEXT : grid.getForeground());
            if (game) getAccessibleContext().setAccessibleDescription("Minecraft");
            return this;
        }
    }

    private void sample() {
        if (busy) return;
        busy = true;
        new SwingWorker<Snapshot, Void>() {
            @Override protected Snapshot doInBackground() {
                Map<Long, Sample> samples = new HashMap<>();
                try (var processes = ProcessHandle.allProcesses()) {
                    processes.forEach(process -> {
                        var info = process.info();
                        var name = info.command().map(path -> Path.of(path).getFileName().toString()).orElse(null);
                        if (name == null) return; // Not readable by this user: no name and no counters to show.
                        samples.put(process.pid(), new Sample(process.pid(), name, info.startInstant().orElse(null),
                                info.totalCpuDuration().map(Duration::toNanos).orElse(null)));
                    });
                }
                return new Snapshot(System.nanoTime(), samples);
            }

            @Override protected void done() {
                try {
                    if (!isShowing()) return;
                    Snapshot current = get();
                    List<Usage> rows = current.samples.values().stream().map(next -> {
                        Sample old = previous == null ? null : previous.samples.get(next.pid);
                        Double usage = null;
                        if (old != null && next.start != null && next.start.equals(old.start)
                                && old.cpuNanos != null && next.cpuNanos != null && next.cpuNanos >= old.cpuNanos) {
                            usage = Math.round(1000.0 * (next.cpuNanos - old.cpuNanos) / (current.time - previous.time)) / 10.0;
                        }
                        return new Usage(next, usage);
                    }).sorted(Comparator.comparing(Usage::percent, Comparator.nullsLast(Comparator.reverseOrder()))).toList();

                    long selectedPid = -1;
                    int selectedRow = table.getSelectedRow();
                    if (selectedRow >= 0) selectedPid = (Long) model.getValueAt(table.convertRowIndexToModel(selectedRow), 1);
                    model.setRowCount(0);
                    for (var row : rows) model.addRow(new Object[]{row.sample.name, row.sample.pid, row.percent});
                    if (selectedPid >= 0) {
                        for (int i = 0; i < model.getRowCount(); i++) {
                            if ((Long) model.getValueAt(i, 1) == selectedPid) {
                                int view = table.convertRowIndexToView(i);
                                if (view >= 0) table.setRowSelectionInterval(view, view);
                                break;
                            }
                        }
                    }
                    status.setText(previous == null
                            ? "Measuring… CPU use appears after the second sample."
                            : rows.size() + " processes you can read · updated every 1.5 seconds while this page is open");
                    previous = current;
                } catch (Exception ex) {
                    status.setText("Could not read processes: " + (ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage()));
                } finally {
                    busy = false;
                }
            }
        }.execute();
    }
}
