package com.modlens.desktop.ui;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Samples accessible OS process counters while the panel is visible. */
final class HostProcessesPanel extends JPanel {
    private record Sample(long pid, String name, Instant start, Long cpuNanos) {}
    private record Usage(Sample sample, Double percent) {}
    private record Snapshot(long time, Map<Long, Sample> samples) {}
    private final DefaultTableModel model = new DefaultTableModel(new String[]{"PID", "Process", "CPU % of one core"}, 0) {
        @Override public boolean isCellEditable(int row, int col) { return false; }
        @Override public Class<?> getColumnClass(int col) {
            return switch (col) { case 0 -> Long.class; case 2 -> Double.class; default -> String.class; };
        }
    };
    private Snapshot previous;
    private boolean busy;

    HostProcessesPanel() {
        super(new BorderLayout());
        JTable table = new JTable(model);
        table.setAutoCreateRowSorter(true);
        add(new JScrollPane(table));
        var timer = new Timer(1500, event -> sample());
        addHierarchyListener(event -> {
            if (isShowing()) {
                timer.start();
                sample();
            } else {
                timer.stop();
                previous = null;
            }
        });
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
                        var name = info.command().map(path -> Path.of(path).getFileName().toString()).orElse("Unavailable");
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
                    model.setRowCount(0);
                    for (var row : rows) model.addRow(new Object[]{row.sample.pid, row.sample.name, row.percent});
                    previous = current;
                } catch (Exception ex) {
                    setToolTipText(ex.toString());
                } finally { busy = false; }
            }
        }.execute();
    }
}

