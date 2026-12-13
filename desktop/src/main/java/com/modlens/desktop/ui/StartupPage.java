package com.modlens.desktop.ui;

import com.modlens.core.startup.ModStartupContribution;
import com.modlens.core.startup.StartupPhaseTiming;
import com.modlens.core.startup.StartupReport;

import javax.swing.*;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/** How long the last game start took, by phase and by mod. */
final class StartupPage extends JPanel {

    private final Ui.Stat total = new Ui.Stat("Total startup time");
    private final Ui.Stat slowest = new Ui.Stat("Busiest mod during startup");
    private final Ui.Stat phasesTile = new Ui.Stat("Longest phase");
    private final BarList phaseBars = new BarList();
    private final Ui.ReadOnlyModel phases = new Ui.ReadOnlyModel(
            new String[]{"Phase", "Duration", "Share", "What happens"}, String.class, Double.class, Double.class, String.class);
    private final Ui.ReadOnlyModel mods = new Ui.ReadOnlyModel(
            new String[]{"Rank", "Mod", "Mod ID", "CPU share", "Samples", "Busiest method"},
            Integer.class, String.class, String.class, Double.class, Long.class, String.class);
    private final CardLayout cards = new CardLayout();
    private final JPanel body = Ui.transparent(cards);

    StartupPage() {
        super(new BorderLayout(0, Ui.px(12)));
        setOpaque(false);

        JPanel tiles = Ui.transparent(new GridLayout(1, 3, Ui.px(10), 0));
        tiles.add(total);
        tiles.add(slowest);
        tiles.add(phasesTile);

        JTable phaseTable = Ui.table(phases);
        Ui.column(phaseTable, 0, 220, null);
        Ui.column(phaseTable, 1, 80, Ui.numbers("%.2f s"));
        Ui.column(phaseTable, 2, 70, Ui.numbers("%.1f%%"));
        Ui.column(phaseTable, 3, 360, null);
        phaseTable.getAccessibleContext().setAccessibleName("Startup phases");

        JTable modTable = Ui.table(mods);
        TableRowSorter<Ui.ReadOnlyModel> sorter = new TableRowSorter<>(mods);
        modTable.setRowSorter(sorter);
        modTable.getAccessibleContext().setAccessibleName("Mods by startup CPU share");
        Ui.column(modTable, 0, 50, Ui.numbers(n -> String.valueOf(n.intValue()), ""));
        Ui.column(modTable, 1, 200, null);
        Ui.column(modTable, 2, 140, null);
        Ui.column(modTable, 3, 90, Ui.numbers("%.2f%%"));
        Ui.column(modTable, 4, 80, Ui.numbers(n -> Ui.grouped(n.longValue()), "—"));
        Ui.column(modTable, 5, 300, null);

        // Bars for the shape, a table for exact numbers and what each phase covers: same data, the reader picks.
        Ui.Card phaseCard = Ui.card(new BorderLayout(Ui.px(16), Ui.px(8)));
        CardLayout phaseViews = new CardLayout();
        JPanel phaseBody = Ui.transparent(phaseViews);
        JPanel phaseHeader = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        phaseHeader.add(Ui.heading("Phases"), BorderLayout.WEST);
        phaseHeader.add(Ui.segmented("Phase view", new String[]{"Bars", "Table"}, "Bars",
                view -> phaseViews.show(phaseBody, view)), BorderLayout.EAST);
        phaseCard.add(phaseHeader, BorderLayout.NORTH);
        phaseBars.width(470);
        JPanel barsView = Ui.transparent(new BorderLayout());
        barsView.add(phaseBars, BorderLayout.NORTH);
        phaseBody.add(barsView, "Bars");
        JScrollPane phaseScroll = Ui.scroll(phaseTable);
        phaseScroll.setPreferredSize(new Dimension(Ui.px(400), Ui.px(170)));
        phaseBody.add(phaseScroll, "Table");
        phaseCard.add(phaseBody, BorderLayout.CENTER);

        JPanel modPanel = Ui.transparent(new BorderLayout(0, Ui.px(6)));
        JPanel modBar = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        modBar.add(Ui.heading("Mods by CPU time during startup"), BorderLayout.WEST);
        modBar.add(Ui.searchField("Filter mods", text -> sorter.setRowFilter(Ui.contains(text))), BorderLayout.EAST);
        modPanel.add(modBar, BorderLayout.NORTH);
        modPanel.add(Ui.scroll(modTable), BorderLayout.CENTER);

        JPanel results = Ui.transparent(new BorderLayout(0, Ui.px(12)));
        JPanel top = Ui.transparent(new BorderLayout(0, Ui.px(12)));
        top.add(tiles, BorderLayout.NORTH);
        top.add(phaseCard, BorderLayout.CENTER);
        results.add(top, BorderLayout.NORTH);
        results.add(modPanel, BorderLayout.CENTER);

        body.add(Ui.emptyState("No startup measured yet",
                "Modlens times the next game start from launch to the title screen and shows which mods kept the CPU busy. "
                        + "Start Minecraft with Modlens installed; the report appears when the title screen opens."), "empty");
        body.add(results, "results");
        add(body, BorderLayout.CENTER);
        cards.show(body, "empty");
    }

    void onReport(StartupReport report) {
        if (report == null) return;
        double seconds = report.totalBootDurationMs() / 1000.0;
        total.set(String.format("%.1f s", seconds), "From launch to the title screen");
        if (seconds < 25) total.status(Ui.Status.GOOD, "Fast");
        else if (seconds < 45) total.status(Ui.Status.WARNING, "Moderate");
        else total.status(Ui.Status.BAD, "Slow");

        report.getSlowestMod().ifPresentOrElse(
                mod -> slowest.set(mod.displayName(), String.format("%.1f%% of startup CPU samples", mod.cpuPercentOfBoot())),
                () -> slowest.set("None stood out", "No single mod dominated startup"));

        phases.setRowCount(0);
        List<BarList.Row> bars = new ArrayList<>();
        StartupPhaseTiming longest = null;
        for (StartupPhaseTiming phase : report.phases()) {
            double share = report.totalBootDurationMs() > 0 ? phase.durationMs() * 100.0 / report.totalBootDurationMs() : 0;
            phases.addRow(new Object[]{phase.phase().getDisplayName(), phase.durationMs() / 1000.0, share, phase.phase().getDescription()});
            bars.add(new BarList.Row(phase.phase().getDisplayName(), phase.durationMs(), String.format("%.1f s", phase.durationMs() / 1000.0),
                    phase.phase().getDisplayName() + ": " + String.format("%.2f s (%.1f%%)", phase.durationMs() / 1000.0, share)
                            + ". " + phase.phase().getDescription()));
            if (longest == null || phase.durationMs() > longest.durationMs()) longest = phase;
        }
        phaseBars.setRows(bars);
        if (longest != null) {
            phasesTile.set(longest.phase().getDisplayName(), String.format("%.1f s of %.1f s", longest.durationMs() / 1000.0, seconds));
        }

        mods.setRowCount(0);
        int rank = 1;
        for (ModStartupContribution mod : report.modContributions()) {
            mods.addRow(new Object[]{rank++, mod.displayName(), mod.modId(), mod.cpuPercentOfBoot(), mod.cpuSampleCount(), mod.topStartupMethod()});
        }
        cards.show(body, "results");
    }
}
