package com.modlens.desktop.ui;

import com.modlens.core.profiler.model.ExecutionHotspot;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.protocol.RecordingStatusPayload;

import javax.swing.*;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Records Java CPU samples and garbage collection pauses in the game, then shows where the time went. */
final class ProfilerPage extends JPanel {

    private static final String[] INTERVALS = {"20 ms · balanced", "10 ms · more detail", "50 ms · lowest overhead"};
    private static final int[] INTERVAL_MS = {20, 10, 50};
    private static final int TYPE = 6, MOD = 5;

    private final AppContext ctx;
    private final Consumer<String> testMod;
    private final JTextField name = new JTextField("Profiling session", 16);
    private final JComboBox<String> interval = new JComboBox<>(INTERVALS);
    private final JButton start = Ui.primary(new JButton("Start recording"));
    private final JButton stop = new JButton("Stop and analyze");
    private final Ui.Pill state = new Ui.Pill("Idle", Ui.SURFACE_ALT, Ui.MUTED);
    private Timer elapsedTimer;
    private long recordingStarted;

    private final CardLayout cards = new CardLayout();
    private final JPanel body = Ui.transparent(cards);
    private final Ui.Stat samplesTile = new Ui.Stat("CPU samples");
    private final Ui.Stat gcTile = new Ui.Stat("Garbage collection pauses");
    private final BarList modShare = new BarList();
    private final JLabel noSamplesHint = Ui.muted(" ");
    private final Ui.ReadOnlyModel hotspots = new Ui.ReadOnlyModel(
            new String[]{"#", "Method", "Class", "Samples", "Share", "Mod", "Type"},
            Integer.class, String.class, String.class, Long.class, Double.class, String.class, String.class);
    private final JTable hotspotTable = Ui.table(hotspots);
    private final TableRowSorter<Ui.ReadOnlyModel> sorter = new TableRowSorter<>(hotspots);
    private final JButton inspect = new JButton("Inspect sampled stacks…");
    private final JButton test = new JButton("Test selected mod");
    private ProfilingReport report;

    ProfilerPage(AppContext ctx, Consumer<String> testMod) {
        super(new BorderLayout(0, Ui.px(12)));
        this.ctx = ctx;
        this.testMod = testMod;
        setOpaque(false);

        start.addActionListener(e -> start());
        stop.addActionListener(e -> stop());
        start.setMnemonic('R');
        interval.getAccessibleContext().setAccessibleName("Sample interval");
        name.getAccessibleContext().setAccessibleName("Session name");
        JPanel controls = Ui.row(Ui.fieldLabel("Session name", name), name, Ui.fieldLabel("Sample interval", interval), interval,
                start, stop, state);
        add(controls, BorderLayout.NORTH);

        body.add(Ui.emptyState("No profile yet",
                "Load a world, start a recording, play the part that feels slow for 30 seconds or more, then stop it. "
                        + "Modlens shows which mods and methods used the most CPU time."), "empty");
        body.add(buildResults(), "results");
        add(body, BorderLayout.CENTER);
        cards.show(body, "empty");
        setConnected(false);
    }

    private JComponent buildResults() {
        JPanel results = Ui.transparent(new BorderLayout(0, Ui.px(12)));

        JPanel summary = Ui.transparent(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.weighty = 1;
        c.insets = new Insets(0, 0, 0, Ui.px(10));
        JPanel left = Ui.transparent(new GridLayout(2, 1, 0, Ui.px(10)));
        left.add(samplesTile);
        left.add(gcTile);
        c.weightx = 0.35;
        summary.add(left, c);
        Ui.Card share = Ui.card(new BorderLayout(0, Ui.px(8)));
        share.add(Ui.style(Ui.muted("Share of CPU samples by mod"), "small"), BorderLayout.NORTH);
        share.add(modShare, BorderLayout.CENTER);
        share.add(noSamplesHint, BorderLayout.SOUTH);
        c.weightx = 0.65;
        c.insets = new Insets(0, 0, 0, 0);
        summary.add(share, c);
        results.add(summary, BorderLayout.NORTH);

        hotspotTable.setRowSorter(sorter);
        hotspotTable.getAccessibleContext().setAccessibleName("Hottest methods");
        Ui.column(hotspotTable, 0, 40, Ui.numbers(n -> String.valueOf(n.intValue()), ""));
        Ui.column(hotspotTable, 1, 200, null);
        Ui.column(hotspotTable, 2, 320, null);
        Ui.column(hotspotTable, 3, 80, Ui.numbers(n -> Ui.grouped(n.longValue()), "—"));
        Ui.column(hotspotTable, 4, 70, Ui.numbers("%.1f%%"));
        Ui.column(hotspotTable, 5, 120, null);
        Ui.column(hotspotTable, 6, 110, null);
        hotspotTable.getSelectionModel().addListSelectionListener(e -> updateTestButton());

        inspect.addActionListener(e -> inspectStacks());
        test.addActionListener(e -> testSelected());
        JTextField filter = Ui.searchField("Filter by method, class or mod", text -> sorter.setRowFilter(Ui.contains(text)));
        JPanel tableBar = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        tableBar.add(Ui.heading("Hottest methods"), BorderLayout.WEST);
        tableBar.add(Ui.row(filter, inspect, test), BorderLayout.EAST);

        JPanel table = Ui.transparent(new BorderLayout(0, Ui.px(6)));
        table.add(tableBar, BorderLayout.NORTH);
        table.add(Ui.scroll(hotspotTable), BorderLayout.CENTER);
        results.add(table, BorderLayout.CENTER);
        updateTestButton();
        return results;
    }

    void setConnected(boolean connected) {
        boolean recording = elapsedTimer != null;
        start.setEnabled(connected && !recording);
        stop.setEnabled(connected && recording);
        start.setToolTipText(connected ? null : "Connect to Minecraft to record");
        if (!connected) stopTimer("Idle");
    }

    private void start() {
        var client = ctx.client();
        if (client == null || !client.isAuthenticated()) return;
        String session = name.getText().strip();
        client.startRecording(session.isEmpty() ? "Profiling session" : session, INTERVAL_MS[Math.max(0, interval.getSelectedIndex())]);
        start.setEnabled(false);
    }

    private void stop() {
        var client = ctx.client();
        if (client == null || !client.isAuthenticated()) return;
        client.stopRecording();
        stop.setEnabled(false);
        stopTimer("Analyzing…");
        state.setFill(Ui.WARNING_SURFACE, Ui.WARNING);
    }

    void onRecordingStatus(RecordingStatusPayload status) {
        if (status.isRecording()) {
            start.setEnabled(false);
            stop.setEnabled(true);
            if (elapsedTimer == null) {
                recordingStarted = System.currentTimeMillis() - Math.max(0, status.elapsedMs());
                elapsedTimer = new Timer(500, e -> {
                    long seconds = (System.currentTimeMillis() - recordingStarted) / 1000;
                    state.setText(String.format("Recording %02d:%02d", seconds / 60, seconds % 60));
                });
                elapsedTimer.start();
            }
            state.setText("Recording");
            state.setFill(Ui.DANGER_SURFACE, Ui.DANGER);
        } else {
            boolean analyzing = state.getText().startsWith("Analyzing");
            stopTimer(analyzing ? "Analyzing…" : "Idle");
            start.setEnabled(ctx.isConnected());
            stop.setEnabled(false);
        }
    }

    private void stopTimer(String text) {
        if (elapsedTimer != null) {
            elapsedTimer.stop();
            elapsedTimer = null;
        }
        state.setText(text);
        state.setFill(Ui.SURFACE_ALT, Ui.MUTED);
    }

    void onReport(ProfilingReport report) {
        this.report = report;
        stopTimer("Idle");
        start.setEnabled(ctx.isConnected());
        samplesTile.set(Ui.grouped(report.totalExecutionSamples()), "over " + Ui.duration(report.durationMs()));
        gcTile.set(report.gcPauses().size() + (report.gcPauses().size() == 1 ? " pause" : " pauses"),
                String.format("%.1f ms in total with the game stopped", report.totalGcPauseMs()));

        long total = report.totalExecutionSamples();
        List<BarList.Row> rows = new ArrayList<>();
        report.samplesByMod().entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(6)
                .forEach(entry -> {
                    double percent = total > 0 ? entry.getValue() * 100.0 / total : 0;
                    rows.add(new BarList.Row(entry.getKey(), percent, String.format("%.1f%%", percent),
                            entry.getKey() + ": " + Ui.grouped(entry.getValue()) + " of " + Ui.grouped(total) + " samples"));
                });
        modShare.setRows(rows);
        noSamplesHint.setText(total == 0
                ? "No Java CPU samples were captured. Record for longer while a world is loaded and the game is in focus."
                : " ");

        hotspots.setRowCount(0);
        int rank = 1;
        for (ExecutionHotspot hotspot : report.topHotspots()) {
            hotspots.addRow(new Object[]{rank++, hotspot.method().methodName() + "()", hotspot.method().className(),
                    hotspot.sampleCount(), hotspot.percentOfTotal(), hotspot.attributedModId(),
                    hotspot.isModCode() ? "Mod code" : "Game or loader"});
        }
        inspect.setEnabled(report.stacks() != null && !report.stacks().isEmpty());
        inspect.setToolTipText(inspect.isEnabled() ? null : "This recording has no per-second stack samples");
        updateTestButton();
        cards.show(body, "results");
    }

    private void updateTestButton() {
        int view = hotspotTable.getSelectedRow();
        boolean modCode = view >= 0 && "Mod code".equals(hotspots.getValueAt(hotspotTable.convertRowIndexToModel(view), TYPE));
        test.setEnabled(modCode);
        test.setToolTipText(modCode ? "Compare the game with and without this mod in Experiments"
                : "Select a row whose type is Mod code");
    }

    private void testSelected() {
        int view = hotspotTable.getSelectedRow();
        if (view < 0) return;
        testMod.accept(String.valueOf(hotspots.getValueAt(hotspotTable.convertRowIndexToModel(view), MOD)));
    }

    private void inspectStacks() {
        if (report == null || report.stacks() == null) return;
        Ui.ReadOnlyModel model = new Ui.ReadOnlyModel(new String[]{"Second", "Thread", "Running code", "Nearest mod on stack", "Samples"},
                Long.class, String.class, String.class, String.class, Long.class);
        for (var bucket : report.stacks()) {
            model.addRow(new Object[]{bucket.epochSecond(), bucket.thread(), bucket.leafOwner(), bucket.nearestMod(), bucket.samples()});
        }
        JTable table = Ui.table(model);
        TableRowSorter<Ui.ReadOnlyModel> stackSorter = new TableRowSorter<>(model);
        table.setRowSorter(stackSorter);
        JTextField search = Ui.searchField("Filter by thread, second or mod", text -> stackSorter.setRowFilter(Ui.contains(text)));
        JPanel view = new JPanel(new BorderLayout(0, Ui.px(8)));
        view.add(search, BorderLayout.NORTH);
        JScrollPane scroll = Ui.scroll(table);
        scroll.setPreferredSize(new Dimension(Ui.px(760), Ui.px(420)));
        view.add(scroll, BorderLayout.CENTER);
        JOptionPane.showMessageDialog(this, view, "Sampled stacks", JOptionPane.PLAIN_MESSAGE);
    }
}
