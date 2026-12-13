package com.modlens.desktop.ui;

import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import com.modlens.core.model.TelemetryBatch;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/** Live frame rate, tick time, memory and world size, as tiles, charts and a raw sample table. */
final class LiveSessionPage extends JPanel {

    private static final Map<String, Long> RANGES = Map.of("1 min", 60_000L, "5 min", 300_000L, "15 min", 900_000L);
    private static final String[] GROUPS = {"All metrics", "Frame rate", "Tick time", "Memory", "World and chunks"};
    private static final int MAX_ROWS = 1000;
    private static final double MB = 1024.0 * 1024.0;

    private final AppContext ctx;
    private final Ui.Stat fpsTile = new Ui.Stat("Frame rate");
    private final Ui.Stat tickTile = new Ui.Stat("Server tick time");
    private final Ui.Stat memoryTile = new Ui.Stat("Memory in use");
    private final Ui.Stat worldTile = new Ui.Stat("World");
    private final JProgressBar memoryBar = new JProgressBar(0, 100);

    private final TimeSeriesChart fpsChart = new TimeSeriesChart("Frame rate", TimeSeriesChart.Aggregate.LOWEST,
            v -> String.format("%.0f fps", v), v -> String.format("%.0f", v));
    private final TimeSeriesChart tickChart = new TimeSeriesChart("Server tick time", TimeSeriesChart.Aggregate.HIGHEST,
            v -> String.format("%.1f ms", v), v -> String.format("%.0f", v));
    private final TimeSeriesChart memoryChart = new TimeSeriesChart("Memory in use", TimeSeriesChart.Aggregate.LATEST,
            v -> String.format("%,.0f MB", v), v -> String.format("%,.0f", v));

    private final Ui.ReadOnlyModel samples = new Ui.ReadOnlyModel(
            new String[]{"Time", "Metric", "Value", "Unit", "Group"}, Long.class, String.class, Double.class, String.class, String.class);
    private final JTable sampleTable = Ui.table(samples);
    private final TableRowSorter<Ui.ReadOnlyModel> sampleSorter = new TableRowSorter<>(samples);
    private final JLabel sampleCount = Ui.muted("0 samples");
    private final JToggleButton pauseTable = new JToggleButton("Pause table");
    private final JComboBox<String> groupFilter = new JComboBox<>(GROUPS);
    private String search = "";

    private final CardLayout views = new CardLayout();
    private final JPanel content = Ui.transparent(views);
    private final JPanel tableControls;
    private final JLabel emptyTitle;
    private final JLabel emptyBody;
    private String view = "Charts";
    private boolean hasData;

    private final ArrayDeque<double[]> recentTicks = new ArrayDeque<>();
    private long chunks = -1, entities = -1, pendingTasks = 0;
    private double heapUsedMb = -1, heapMaxMb = -1;

    LiveSessionPage(AppContext ctx) {
        super(new BorderLayout(0, Ui.px(Ui.GAP_LARGE) - Ui.px(4)));
        this.ctx = ctx;
        setOpaque(false);

        // One row of controls above everything they scope.
        JPanel controls = Ui.row();
        controls.add(Ui.muted("Time range"));
        controls.add(Ui.segmented("Time range", RANGES.keySet().stream().sorted((a, b) -> Long.compare(RANGES.get(a), RANGES.get(b)))
                .toArray(String[]::new), "1 min", this::setRange));
        controls.add(Box.createHorizontalStrut(Ui.px(Ui.GAP)));
        controls.add(Ui.muted("View"));
        controls.add(Ui.segmented("View", new String[]{"Charts", "Raw samples"}, "Charts", this::setView));
        tableControls = Ui.row();
        tableControls.setBorder(null);
        groupFilter.getAccessibleContext().setAccessibleName("Metric");
        groupFilter.addActionListener(e -> applyFilter());
        JTextField searchField = Ui.searchField("Search samples", text -> { search = text; applyFilter(); });
        JButton clear = Ui.button("Clear view", this::clearView);
        clear.setToolTipText("Clears the charts and the table. Measurements used for findings are kept.");
        tableControls.add(groupFilter);
        tableControls.add(searchField);
        tableControls.add(pauseTable);
        tableControls.add(clear);
        tableControls.add(sampleCount);
        tableControls.setVisible(false);
        controls.add(tableControls);

        // Stat tiles
        JPanel tiles = Ui.transparent(new GridLayout(1, 4, Ui.px(10), 0));
        memoryBar.setStringPainted(false);
        memoryBar.setPreferredSize(new Dimension(Ui.px(80), Ui.px(6)));
        memoryBar.getAccessibleContext().setAccessibleName("Memory in use");
        JPanel memoryCaption = Ui.transparent(new BorderLayout(0, Ui.px(4)));
        memoryCaption.add(memoryBar, BorderLayout.NORTH);
        memoryTile.remove(memoryTile.caption);
        memoryCaption.add(memoryTile.caption, BorderLayout.SOUTH);
        memoryTile.add(memoryCaption, BorderLayout.SOUTH);
        tiles.add(fpsTile);
        tiles.add(tickTile);
        tiles.add(memoryTile);
        tiles.add(worldTile);
        resetTiles();

        JPanel north = Ui.transparent(new BorderLayout(0, Ui.px(10)));
        north.add(controls, BorderLayout.NORTH);
        north.add(tiles, BorderLayout.CENTER);
        add(north, BorderLayout.NORTH);

        // Charts: three small multiples on the same time scale, one axis each.
        tickChart.setReference(50, "50 ms limit (20 TPS)");
        // In a short window the charts keep a readable height and the page scrolls instead of squashing them.
        JPanel chartStack = new Ui.ScrollablePanel(new GridLayout(3, 1, 0, Ui.px(10))) {
            @Override public boolean getScrollableTracksViewportHeight() {
                return getParent() instanceof JViewport viewport && viewport.getHeight() >= getPreferredSize().height;
            }
        };
        chartStack.setOpaque(false);
        chartStack.add(fpsChart);
        chartStack.add(tickChart);
        chartStack.add(memoryChart);
        JScrollPane charts = new JScrollPane(chartStack);
        charts.setBorder(null);
        charts.setOpaque(false);
        charts.getViewport().setOpaque(false);
        charts.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        charts.getVerticalScrollBar().setUnitIncrement(Ui.px(16));

        // Raw samples: the table view of the same data.
        sampleTable.setRowSorter(sampleSorter);
        sampleTable.removeColumn(sampleTable.getColumnModel().getColumn(4));
        SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss.SSS");
        Ui.column(sampleTable, 0, 110, new DefaultTableCellRenderer() {
            @Override protected void setValue(Object value) {
                setText(value instanceof Long time ? clock.format(new Date(time)) : "");
            }
        });
        Ui.column(sampleTable, 1, 220, null);
        Ui.column(sampleTable, 2, 120, Ui.numbers("%,.2f"));
        Ui.column(sampleTable, 3, 80, null);

        JPanel empty = Ui.transparent(new BorderLayout());
        JPanel emptyBox = Ui.emptyState("Waiting for Minecraft",
                "Start Minecraft with the Modlens mod installed. This page connects on its own and shows frame rate, "
                        + "server tick time and memory as you play.",
                Ui.button("Find game manually…", ctx::findGame));
        empty.add(emptyBox);
        emptyTitle = findLabel(emptyBox, 0);
        emptyBody = findLabel(emptyBox, 1);

        content.add(empty, "empty");
        content.add(charts, "Charts");
        content.add(Ui.scroll(sampleTable), "Raw samples");
        add(content, BorderLayout.CENTER);
        views.show(content, "empty");
    }

    private static JLabel findLabel(JPanel emptyState, int index) {
        JPanel box = (JPanel) emptyState.getComponent(0);
        int seen = 0;
        for (Component component : box.getComponents()) {
            if (component instanceof JLabel label && seen++ == index) return label;
        }
        return new JLabel();
    }

    void setConnected(boolean connected) {
        if (hasData) return;
        emptyTitle.setText(connected ? "Connected — waiting for measurements" : "Waiting for Minecraft");
        emptyBody.setText("<html><div style='text-align:center'>" + (connected
                ? "Measurements arrive about twice a second once a world is loaded."
                : "Start Minecraft with the Modlens mod installed. This page connects on its own and shows frame rate, "
                + "server tick time and memory as you play.") + "</div></html>");
    }

    /** A new game session: start from empty charts. */
    void reset() {
        hasData = false;
        for (TimeSeriesChart chart : List.of(fpsChart, tickChart, memoryChart)) chart.clear();
        samples.setRowCount(0);
        sampleCount.setText("0 samples");
        recentTicks.clear();
        chunks = entities = -1;
        pendingTasks = 0;
        heapUsedMb = heapMaxMb = -1;
        resetTiles();
        views.show(content, "empty");
    }

    private void resetTiles() {
        fpsTile.set("—", "Frames drawn per second");
        tickTile.set("—", "Time the server spends on each tick");
        tickTile.status(null, null);
        memoryTile.set("—", "Java heap");
        memoryTile.status(null, null);
        memoryBar.setValue(0);
        worldTile.set("—", "Loaded chunks and entities");
    }

    private void clearView() {
        for (TimeSeriesChart chart : List.of(fpsChart, tickChart, memoryChart)) chart.clear();
        samples.setRowCount(0);
        sampleCount.setText("0 samples");
    }

    private void setRange(String range) {
        long window = RANGES.get(range);
        for (TimeSeriesChart chart : List.of(fpsChart, tickChart, memoryChart)) chart.setWindow(window);
    }

    private void setView(String name) {
        view = name;
        tableControls.setVisible(name.equals("Raw samples"));
        if (hasData) views.show(content, name);
        revalidate();
    }

    private void applyFilter() {
        String group = (String) groupFilter.getSelectedItem();
        List<RowFilter<Ui.ReadOnlyModel, Integer>> filters = new ArrayList<>();
        if (group != null && !group.equals(GROUPS[0])) filters.add(RowFilter.regexFilter("^" + java.util.regex.Pattern.quote(group) + "$", 4));
        RowFilter<Ui.ReadOnlyModel, Integer> text = Ui.contains(search);
        if (text != null) filters.add(text);
        sampleSorter.setRowFilter(filters.isEmpty() ? null : RowFilter.andFilter(filters));
    }

    /** Called on the event thread for every batch from the game. */
    void onBatch(TelemetryBatch batch) {
        for (MetricSample sample : batch.samples()) {
            double value = sample.value();
            long time = sample.timestampEpochMs() > 0 ? sample.timestampEpochMs() : batch.batchTimestampEpochMs();
            switch (sample.type()) {
                case FPS -> {
                    fpsChart.add(time, value);
                    fpsTile.set(String.format("%.0f fps", value), "Frames drawn per second");
                }
                case TICK_TIME_MS -> {
                    tickChart.add(time, value);
                    recentTicks.addLast(new double[]{time, value});
                }
                case HEAP_USED_BYTES -> {
                    heapUsedMb = value / MB;
                    memoryChart.add(time, heapUsedMb);
                }
                case HEAP_MAX_BYTES -> heapMaxMb = value / MB;
                case LOADED_CHUNKS -> chunks = Math.round(value);
                case ENTITY_COUNT -> entities = Math.round(value);
                case CHUNK_PENDING_TASKS -> pendingTasks = Math.round(value);
                default -> { }
            }
        }
        updateTickTile();
        updateMemoryTile();
        updateWorldTile();
        for (TimeSeriesChart chart : List.of(fpsChart, tickChart, memoryChart)) chart.refresh();
        if (!pauseTable.isSelected()) appendRows(batch);
        if (!hasData && !batch.samples().isEmpty()) {
            hasData = true;
            views.show(content, view);
        }
    }

    private void updateTickTile() {
        if (recentTicks.isEmpty()) return;
        double newest = recentTicks.peekLast()[0];
        while (!recentTicks.isEmpty() && recentTicks.peekFirst()[0] < newest - 1000) recentTicks.removeFirst();
        double average = recentTicks.stream().mapToDouble(sample -> sample[1]).average().orElse(0);
        double tps = Math.min(20.0, 1000.0 / Math.max(50.0, average));
        tickTile.set(String.format("%.1f ms", average), String.format("%.1f ticks per second, last second", tps));
        tickTile.caption.putClientProperty("fixedTip", Boolean.TRUE);
        tickTile.caption.setToolTipText("Average tick time over the last second. Minecraft aims for 20 ticks per second, "
                + "which needs each tick to take 50 ms or less.");
        if (average < 35) tickTile.status(Ui.Status.GOOD, "Good");
        else if (average < 50) tickTile.status(Ui.Status.WARNING, "Strained");
        else tickTile.status(Ui.Status.BAD, "Overloaded");
    }

    private void updateMemoryTile() {
        if (heapUsedMb < 0) return;
        if (heapMaxMb > 0) {
            int percent = (int) Math.round(heapUsedMb * 100 / heapMaxMb);
            memoryBar.setValue(Math.min(100, percent));
            memoryTile.set(String.format("%,.0f MB", heapUsedMb), String.format("of %,.0f MB (%d%%)", heapMaxMb, percent));
            memoryChart.setReference(heapMaxMb, String.format("Maximum %,.0f MB", heapMaxMb));
            if (percent >= 90) memoryTile.status(Ui.Status.WARNING, "Nearly full");
            else memoryTile.status(null, null);
        } else {
            memoryTile.set(String.format("%,.0f MB", heapUsedMb), "Java heap");
        }
    }

    private void updateWorldTile() {
        if (chunks < 0 && entities < 0) return;
        String value = chunks >= 0 ? Ui.grouped(chunks) + " chunks" : "—";
        String caption = (entities >= 0 ? Ui.grouped(entities) + " entities" : "Entities not reported yet")
                + " · " + Ui.grouped(pendingTasks) + " chunk tasks waiting";
        worldTile.set(value, caption);
    }

    private void appendRows(TelemetryBatch batch) {
        List<MetricSample> list = batch.samples();
        for (int i = list.size() - 1; i >= 0; i--) {
            MetricSample sample = list.get(i);
            boolean bytes = sample.type().getUnit().equals("bytes");
            if (samples.getRowCount() >= MAX_ROWS) samples.removeRow(samples.getRowCount() - 1);
            long time = sample.timestampEpochMs() > 0 ? sample.timestampEpochMs() : batch.batchTimestampEpochMs();
            samples.insertRow(0, new Object[]{time, sample.type().getDisplayName(),
                    bytes ? sample.value() / MB : sample.value(), bytes ? "MB" : sample.type().getUnit(), group(sample.type())});
        }
        sampleCount.setText(Ui.grouped(samples.getRowCount()) + " samples");
    }

    private static String group(MetricType type) {
        return switch (type) {
            case FPS, FRAME_TIME_NS -> "Frame rate";
            case TICK_TIME_MS -> "Tick time";
            case HEAP_USED_BYTES, HEAP_MAX_BYTES -> "Memory";
            default -> "World and chunks";
        };
    }
}
