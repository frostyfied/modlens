package com.modlens.desktop.ui;

import com.modlens.core.benchmark.BenchmarkComparison;
import com.modlens.core.benchmark.BenchmarkConfig;
import com.modlens.core.benchmark.BenchmarkProgressPayload;
import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.benchmark.BenchmarkScenario;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/** Repeatable in-game test runs, their history, and a side-by-side comparison of two runs. */
final class BenchmarksPage extends JPanel {

    private final AppContext ctx;
    private final List<BenchmarkResult> results = new ArrayList<>();

    private final JComboBox<BenchmarkScenario> scenario = new JComboBox<>(BenchmarkScenario.values());
    private final JSpinner warmup = new JSpinner(new SpinnerNumberModel(5, 0, 600, 1));
    private final JSpinner duration = new JSpinner(new SpinnerNumberModel(30, 5, 600, 5));
    private final JButton start = Ui.primary(new JButton("Start benchmark"));
    private final JButton cancel = new JButton("Cancel");
    private final JCheckBox pregenerate = new JCheckBox("Generate the route's chunks during warm-up", true);
    private final JCheckBox fixedStart = new JCheckBox("Start from fixed coordinates");
    private final JSpinner anchorX = coordinate(0), anchorY = coordinate(100), anchorZ = coordinate(0);
    private final JLabel status = Ui.muted("Choose a scenario and start a benchmark while a world is loaded.");
    private final JProgressBar progress = new JProgressBar(0, 100);

    private final Ui.ReadOnlyModel history = new Ui.ReadOnlyModel(new String[]{
            "Run", "Name", "Scenario", "Avg FPS", "1% low FPS", "Avg tick", "p95 tick", "p99 frame", "Frames over 50 ms",
            "TPS", "New chunks", "Loaded chunks", "Chunk p95"},
            String.class, String.class, String.class, Double.class, Double.class, Double.class, Double.class, Double.class,
            Long.class, Double.class, Long.class, Long.class, Double.class);
    private final JTable historyTable = Ui.table(history);

    private final JComboBox<String> baseline = new JComboBox<>();
    private final JComboBox<String> candidate = new JComboBox<>();
    private final Ui.Card verdict = Ui.card(new BorderLayout());
    private final JLabel verdictText = Ui.label("Pick two runs to compare", "h4");
    private final Ui.ReadOnlyModel comparison = new Ui.ReadOnlyModel(new String[]{"Measure", "Baseline", "Candidate", "Change"});
    private final JTextArea notes = Ui.paragraph("No comparison yet.");

    BenchmarksPage(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        setOpaque(false);
        JPanel page = Ui.transparent(new BorderLayout(0, Ui.px(12)));
        page.add(buildSetup(), BorderLayout.NORTH);

        // Runs on top (the table is wide), the comparison underneath: works at any window width.
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, buildHistory(), buildComparison());
        split.setResizeWeight(0.45);
        split.setBorder(null);
        split.setOpaque(false);
        page.add(split, BorderLayout.CENTER);
        add(Ui.fitOrScroll(page, 600), BorderLayout.CENTER);
        setConnected(false);
    }

    private static JSpinner coordinate(double value) {
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, -30_000_000.0, 30_000_000.0, 1.0));
        spinner.setEditor(new JSpinner.NumberEditor(spinner, "0.#"));
        ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField().setColumns(6);
        spinner.setEnabled(false);
        return spinner;
    }

    private static JPanel buttons(JComponent... parts) {
        JPanel group = Ui.transparent(new FlowLayout(FlowLayout.LEFT, Ui.px(Ui.GAP), 0));
        for (JComponent part : parts) group.add(part);
        return group;
    }

    private JComponent buildSetup() {
        Ui.Card card = Ui.card(new BorderLayout(0, Ui.px(6)));
        scenario.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, focus);
                if (value instanceof BenchmarkScenario s) {
                    setText(s.getDisplayName());
                    setToolTipText(s.getDescription());
                }
                return this;
            }
        });
        scenario.addActionListener(e -> {
            BenchmarkScenario selected = (BenchmarkScenario) scenario.getSelectedItem();
            scenario.setToolTipText(selected != null ? selected.getDescription() : null);
        });
        scenario.setSelectedIndex(0);
        start.addActionListener(e -> start());
        cancel.addActionListener(e -> cancel());
        start.setMnemonic('B');
        fixedStart.addActionListener(e -> {
            for (JSpinner spinner : List.of(anchorX, anchorY, anchorZ)) spinner.setEnabled(fixedStart.isSelected());
        });
        anchorX.getAccessibleContext().setAccessibleName("Start X");
        anchorY.getAccessibleContext().setAccessibleName("Start Y");
        anchorZ.getAccessibleContext().setAccessibleName("Start Z");

        JPanel main = Ui.row(Ui.pair("Scenario", scenario), Ui.pair("Warm-up (s)", warmup),
                Ui.pair("Measure for (s)", duration), buttons(start, cancel));
        // The coordinate fields wrap as one group, never split from their checkbox.
        JPanel coordinates = Ui.transparent(new FlowLayout(FlowLayout.LEFT, Ui.px(6), 0));
        for (Component part : List.of(fixedStart, Ui.label("X"), anchorX, Ui.label("Y"), anchorY, Ui.label("Z"), anchorZ)) {
            coordinates.add(part);
        }
        JPanel options = Ui.row(pregenerate, coordinates);
        JPanel rows = Ui.transparent(new BorderLayout());
        rows.add(main, BorderLayout.NORTH);
        rows.add(options, BorderLayout.SOUTH);
        card.add(rows, BorderLayout.NORTH);

        progress.setStringPainted(true);
        progress.setString("Ready");
        progress.getAccessibleContext().setAccessibleName("Benchmark progress");
        progress.setPreferredSize(new Dimension(Ui.px(240), progress.getPreferredSize().height));
        JPanel progressRow = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP_LARGE), 0));
        progressRow.setBorder(Ui.padding(4, 6, 0, 6));
        progressRow.add(status, BorderLayout.CENTER);
        progressRow.add(progress, BorderLayout.EAST);
        card.add(progressRow, BorderLayout.SOUTH);
        return card;
    }

    private JComponent buildHistory() {
        historyTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        historyTable.getAccessibleContext().setAccessibleName("Benchmark runs");
        historyTable.setToolTipText("Double-click a run to see every frame and tick it measured");
        Ui.column(historyTable, 0, 80, null);
        Ui.column(historyTable, 1, 160, null);
        Ui.column(historyTable, 2, 150, null);
        for (int column : new int[]{3, 4, 9}) Ui.column(historyTable, column, 80, Ui.numbers("%.1f"));
        for (int column : new int[]{5, 6}) Ui.column(historyTable, column, 80, Ui.numbers("%.1f ms"));
        Ui.column(historyTable, 7, 80, Ui.numbers("%.2f ms"));
        for (int column : new int[]{8, 10, 11}) Ui.column(historyTable, column, 90, Ui.numbers(n -> Ui.grouped(n.longValue()), "—"));
        Ui.column(historyTable, 12, 80, Ui.numbers("%.1f ms"));
        historyTable.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                int row = historyTable.rowAtPoint(event.getPoint());
                if (event.getClickCount() == 2 && row >= 0) showEvidence(results.get(historyTable.convertRowIndexToModel(row)));
            }
        });
        JPanel panel = Ui.transparent(new BorderLayout(0, Ui.px(6)));
        JPanel header = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        header.add(Ui.heading("Runs"), BorderLayout.WEST);
        header.add(Ui.style(Ui.muted("Double-click a run to see every frame and tick it measured"), "small"), BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);
        JScrollPane scroll = Ui.scroll(historyTable);
        scroll.setPreferredSize(new Dimension(Ui.px(400), Ui.px(140)));
        panel.add(scroll, BorderLayout.CENTER);
        panel.setBorder(Ui.padding(0, 0, 8, 0));
        return panel;
    }

    private JComponent buildComparison() {
        baseline.getAccessibleContext().setAccessibleName("Baseline run");
        candidate.getAccessibleContext().setAccessibleName("Candidate run");
        baseline.setPrototypeDisplayValue("a1b2c3d4 · Flight along a fixed route (100 fps)");
        candidate.setPrototypeDisplayValue("a1b2c3d4 · Flight along a fixed route (100 fps)");
        JPanel selectors = Ui.row(Ui.pair("Baseline", baseline), Ui.pair("Candidate", candidate),
                Ui.button("Compare", this::compare));

        verdict.setBorder(Ui.padding(10, 12, 10, 12));
        verdictText.setIconTextGap(Ui.px(8));
        verdict.add(verdictText, BorderLayout.CENTER);
        verdict.tint(Ui.SURFACE_ALT, Ui.BORDER);

        JTable table = Ui.table(comparison);
        table.setAutoCreateRowSorter(false);
        table.getAccessibleContext().setAccessibleName("Comparison");
        JScrollPane tableScroll = Ui.scroll(table);
        tableScroll.setPreferredSize(new Dimension(Ui.px(300), Ui.px(150)));

        // Verdict and notes on the left, the numbers on the right.
        JPanel summary = Ui.transparent(new BorderLayout(0, Ui.px(10)));
        summary.add(verdict, BorderLayout.NORTH);
        JPanel notesPanel = Ui.transparent(new BorderLayout(0, Ui.px(4)));
        notesPanel.add(Ui.heading("Notes"), BorderLayout.NORTH);
        notesPanel.add(notes, BorderLayout.CENTER);
        summary.add(notesPanel, BorderLayout.CENTER);
        summary.setPreferredSize(new Dimension(Ui.px(280), Ui.px(150)));

        JPanel content = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP_LARGE), 0));
        content.add(summary, BorderLayout.WEST);
        content.add(tableScroll, BorderLayout.CENTER);

        JPanel panel = Ui.transparent(new BorderLayout(0, Ui.px(6)));
        JPanel top = Ui.transparent(new BorderLayout(0, Ui.px(2)));
        top.add(Ui.heading("Compare two runs"), BorderLayout.NORTH);
        top.add(selectors, BorderLayout.CENTER);
        panel.add(top, BorderLayout.NORTH);
        panel.add(content, BorderLayout.CENTER);
        panel.setBorder(Ui.padding(8, 0, 0, 0));
        return panel;
    }

    // ---- Running -------------------------------------------------------------------------------

    void setConnected(boolean connected) {
        start.setEnabled(connected && !cancel.isEnabled());
        start.setToolTipText(connected ? null : "Connect to Minecraft and load a world first");
        if (!connected) cancel.setEnabled(false);
    }

    private void start() {
        var client = ctx.client();
        if (client == null || !client.isAuthenticated()) {
            JOptionPane.showMessageDialog(this, "Start Minecraft with Modlens and load a world first.", "Not connected",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        BenchmarkScenario selected = (BenchmarkScenario) scenario.getSelectedItem();
        Double x = null, y = null, z = null;
        if (fixedStart.isSelected()) {
            x = ((Number) anchorX.getValue()).doubleValue();
            y = ((Number) anchorY.getValue()).doubleValue();
            z = ((Number) anchorZ.getValue()).doubleValue();
        }
        BenchmarkConfig config = new BenchmarkConfig(null, selected.getDisplayName(), selected,
                (Integer) warmup.getValue(), (Integer) duration.getValue(), 350.0, pregenerate.isSelected(), x, y, z, 0.0f, 0.0f);
        client.startBenchmark(config);
        start.setEnabled(false);
        cancel.setEnabled(true);
        status.setText("Starting…");
        progress.setValue(0);
        progress.setString("Starting");
    }

    private void cancel() {
        var client = ctx.client();
        if (client != null && client.isOpen()) client.cancelBenchmark();
        start.setEnabled(ctx.isConnected());
        cancel.setEnabled(false);
        status.setText("Cancelled");
        progress.setString("Cancelled");
    }

    void onProgress(BenchmarkProgressPayload payload) {
        if (payload == null) return;
        int percent = (int) payload.progressPercentage();
        progress.setValue(percent);
        switch (payload.state()) {
            case WARMING_UP -> running(String.format("Warming up · %d of %d s · %.0f fps · tick %.1f ms",
                    payload.elapsedSec(), payload.totalSec(), payload.currentFps(), payload.currentMspt()), "Warming up " + percent + "%");
            case MEASURING -> running(String.format("Measuring · %d of %d s · %.0f fps · tick %.1f ms",
                    payload.elapsedSec(), payload.totalSec(), payload.currentFps(), payload.currentMspt()), "Measuring " + percent + "%");
            case COMPLETED -> finished("Finished. The run was added to the list.", "Done");
            case CANCELLED -> finished("Cancelled", "Cancelled");
            default -> { }
        }
    }

    private void running(String text, String bar) {
        status.setText(text);
        progress.setString(bar);
        start.setEnabled(false);
        cancel.setEnabled(true);
    }

    private void finished(String text, String bar) {
        status.setText(text);
        progress.setString(bar);
        if (bar.equals("Done")) progress.setValue(100);
        start.setEnabled(ctx.isConnected());
        cancel.setEnabled(false);
    }

    // ---- Results -------------------------------------------------------------------------------

    List<BenchmarkResult> results() { return List.copyOf(results); }

    /** Adds a run. A live run is saved and brought into view; stored runs are only listed. */
    void addResult(BenchmarkResult result, boolean live) {
        if (result == null || results.stream().anyMatch(run -> run.benchmarkId().equals(result.benchmarkId()))) return;
        results.add(result);
        if (live) {
            var session = ctx.session();
            ctx.db().saveBenchmarkRun(session != null ? session.sessionId() : "offline", result);
        }
        var evidence = result.evidence();
        boolean ticks = evidence == null || result.serverTickCount() > 0;
        history.addRow(new Object[]{
                result.benchmarkId(),
                result.testName() + (evidence == null ? " (older format)" : ""),
                result.scenario().getDisplayName(),
                positive(result.avgFps()),
                positive(result.p1LowFps()),
                positive(result.avgMspt()),
                ticks ? result.p95Mspt() : null,
                evidence == null || result.renderFrameCount() < 100 ? null : evidence.p99FrameMs(),
                evidence == null || result.renderFrameCount() == 0 ? null : asLong(evidence.framesOver50Ms()),
                evidence == null || result.serverTickCount() == 0 ? null : evidence.achievedTps(),
                evidence == null || result.serverTickCount() == 0 ? null : asLong(result.generatedChunks()),
                evidence == null || result.serverTickCount() == 0 ? null : asLong(result.loadedChunks()),
                evidence == null || evidence.chunkReadyMs().isEmpty() ? null : evidence.chunkP95Ms()});
        String label = String.format("%s · %s (%.0f fps)", result.benchmarkId(), result.testName(), result.avgFps());
        baseline.addItem(label);
        candidate.addItem(label);
        if (live) ctx.showPage(AppContext.BENCHMARKS);
        if (results.size() >= 2) {
            baseline.setSelectedIndex(results.size() - 2);
            candidate.setSelectedIndex(results.size() - 1);
            compare();
        }
    }

    private static Double positive(double value) { return value > 0 ? value : null; }

    private static Long asLong(Object value) { return value instanceof Number n ? n.longValue() : null; }

    private void compare() {
        int a = baseline.getSelectedIndex(), b = candidate.getSelectedIndex();
        if (a < 0 || b < 0 || a >= results.size() || b >= results.size()) return;
        BenchmarkResult runA = results.get(a), runB = results.get(b);
        BenchmarkComparison result = BenchmarkComparison.compare(runA, runB);
        var outcome = result.verdict();
        verdictText.setText(outcome.getLabel());
        if (outcome.isPositive()) {
            verdict.tint(Ui.SUCCESS_SURFACE, Ui.SUCCESS);
            verdictText.setIcon(Icons.status(Ui.Status.GOOD));
        } else if (outcome == BenchmarkComparison.ComparisonVerdict.MODERATE_REGRESSION
                || outcome == BenchmarkComparison.ComparisonVerdict.SIGNIFICANT_REGRESSION) {
            verdict.tint(Ui.DANGER_SURFACE, Ui.DANGER);
            verdictText.setIcon(Icons.status(Ui.Status.BAD));
        } else if (outcome == BenchmarkComparison.ComparisonVerdict.NEGLIGIBLE_CHANGE) {
            verdict.tint(Ui.SURFACE_ALT, Ui.BORDER);
            verdictText.setIcon(Icons.status(Ui.Status.NEUTRAL));
        } else {
            // Mixed, incompatible or inconclusive: the result needs a closer look before trusting it.
            verdict.tint(Ui.WARNING_SURFACE, Ui.WARNING);
            verdictText.setIcon(Icons.status(Ui.Status.WARNING));
        }
        comparison.setRowCount(0);
        row("Average FPS", runA.avgFps(), runB.avgFps(), "fps");
        row("1% low FPS", runA.p1LowFps(), runB.p1LowFps(), "fps");
        row("Average tick", runA.avgMspt(), runB.avgMspt(), "ms");
        row("p95 tick", runA.p95Mspt(), runB.p95Mspt(), "ms");
        if (result.caveats().isEmpty()) {
            notes.setText("Recorded settings match. Repeat paired runs to see how much results vary on their own.");
        } else {
            notes.setText("• " + String.join("\n• ", result.caveats()));
        }
    }

    private void row(String name, double base, double next, String unit) {
        comparison.addRow(new Object[]{name,
                base > 0 ? String.format("%.1f %s", base, unit) : "—",
                next > 0 ? String.format("%.1f %s", next, unit) : "—",
                base > 0 && next > 0 ? String.format("%+.1f%%", 100 * (next - base) / base) : "—"});
    }

    private void showEvidence(BenchmarkResult result) {
        var evidence = result.evidence();
        if (evidence == null) {
            JOptionPane.showMessageDialog(this, "This run was saved in an older format without individual measurements.",
                    result.testName(), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Frames", timings(evidence.frameTimesMs()));
        tabs.addTab("Ticks", timings(evidence.tickTimesMs()));
        tabs.addTab("Chunk ready", timings(evidence.chunkReadyMs()));
        tabs.addTab("Server round trip", timings(evidence.serverRoundTripMs()));
        tabs.setPreferredSize(new Dimension(Ui.px(420), Ui.px(420)));
        JOptionPane.showMessageDialog(this, tabs, result.testName(), JOptionPane.PLAIN_MESSAGE);
    }

    private static JScrollPane timings(List<Double> values) {
        Ui.ReadOnlyModel model = new Ui.ReadOnlyModel(new String[]{"Sample", "Milliseconds"}, Integer.class, Double.class);
        for (int i = 0; i < values.size(); i++) model.addRow(new Object[]{i + 1, values.get(i)});
        JTable table = Ui.table(model);
        Ui.column(table, 1, 120, Ui.numbers("%.3f"));
        return Ui.scroll(table);
    }
}
