package com.modlens.desktop.ui;

import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.ModInfo;
import com.modlens.desktop.discovery.InstanceDiscovery;
import com.modlens.desktop.storage.StoredSession;

import javax.swing.*;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** The connected game's details and loaded mods, plus every session saved on this computer. */
final class RunHistoryPage extends JPanel {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

    private final AppContext ctx;

    private final Ui.ReadOnlyModel details = new Ui.ReadOnlyModel(new String[]{"Detail", "Value"});
    private final Ui.ReadOnlyModel mods = new Ui.ReadOnlyModel(new String[]{"Mod", "Mod ID", "Version"});
    private final TableRowSorter<Ui.ReadOnlyModel> modSorter = new TableRowSorter<>(mods);
    private final JLabel modCount = Ui.muted("Connect to Minecraft to list the mods it loaded.");

    private final Ui.ReadOnlyModel sessions = new Ui.ReadOnlyModel(new String[]{
            "Started", "Minecraft", "Loader", "Mods", "Avg FPS", "Avg tick", "Startup time", "Session ID"},
            String.class, String.class, String.class, Integer.class, Double.class, Double.class, Double.class, String.class);
    private final JTable sessionTable = Ui.table(sessions);
    private final JLabel sessionCount = Ui.muted(" ");

    RunHistoryPage(AppContext ctx) {
        super(new BorderLayout());
        this.ctx = ctx;
        setOpaque(false);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, buildCurrent(), buildPast());
        split.setResizeWeight(0.45);
        split.setBorder(null);
        split.setOpaque(false);
        add(split, BorderLayout.CENTER);
        showEnvironment(null, null);
        reloadSessions();
    }

    private JComponent buildCurrent() {
        JTable detailTable = Ui.table(details);
        detailTable.setAutoCreateRowSorter(false);
        detailTable.setTableHeader(null);
        detailTable.getAccessibleContext().setAccessibleName("Current session details");
        Ui.column(detailTable, 0, 140, null);
        Ui.column(detailTable, 1, 260, null);
        JPanel detailPanel = Ui.transparent(new BorderLayout(0, Ui.px(6)));
        detailPanel.add(Ui.heading("Current session"), BorderLayout.NORTH);
        detailPanel.add(Ui.scroll(detailTable), BorderLayout.CENTER);

        JTable modTable = Ui.table(mods);
        modTable.setRowSorter(modSorter);
        modTable.getAccessibleContext().setAccessibleName("Loaded mods");
        JTextField search = Ui.searchField("Search loaded mods", text -> modSorter.setRowFilter(Ui.contains(text)));
        JPanel modHeader = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        modHeader.add(Ui.heading("Loaded mods"), BorderLayout.WEST);
        modHeader.add(search, BorderLayout.EAST);
        JPanel modPanel = Ui.transparent(new BorderLayout(0, Ui.px(6)));
        modPanel.add(modHeader, BorderLayout.NORTH);
        modPanel.add(Ui.scroll(modTable), BorderLayout.CENTER);
        modPanel.add(modCount, BorderLayout.SOUTH);

        JPanel both = Ui.transparent(new GridLayout(1, 2, Ui.px(Ui.GAP_LARGE), 0));
        both.add(detailPanel);
        both.add(modPanel);
        both.setBorder(Ui.padding(0, 0, 10, 0));
        return both;
    }

    private JComponent buildPast() {
        sessionTable.getAccessibleContext().setAccessibleName("Saved sessions");
        Ui.column(sessionTable, 0, 130, null);
        Ui.column(sessionTable, 3, 60, Ui.numbers(n -> Ui.grouped(n.longValue()), "—"));
        Ui.column(sessionTable, 4, 70, Ui.numbers("%.0f"));
        Ui.column(sessionTable, 5, 80, Ui.numbers("%.1f ms"));
        Ui.column(sessionTable, 6, 90, Ui.numbers("%.1f s"));
        // The ID is only useful when matching files on disk; keep it in the model but out of sight.
        sessionTable.removeColumn(sessionTable.getColumnModel().getColumn(7));
        sessionTable.setToolTipText(null);

        JPanel header = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        header.add(Ui.heading("Saved sessions"), BorderLayout.WEST);
        header.add(Ui.row(Ui.muted("Saved automatically in ~/.modlens/modlens.db"),
                Ui.button("Refresh", this::reloadSessions)), BorderLayout.EAST);

        JPanel panel = Ui.transparent(new BorderLayout(0, Ui.px(6)));
        panel.add(header, BorderLayout.NORTH);
        panel.add(Ui.scroll(sessionTable), BorderLayout.CENTER);
        panel.add(sessionCount, BorderLayout.SOUTH);
        panel.setBorder(Ui.padding(10, 0, 0, 0));
        return panel;
    }

    void showEnvironment(EnvironmentInfo env, InstanceDiscovery.DiscoveredSession session) {
        details.setRowCount(0);
        mods.setRowCount(0);
        if (env == null) {
            details.addRow(new Object[]{"Status", "Not connected"});
            details.addRow(new Object[]{"Next step", "Start Minecraft with Modlens installed"});
            modCount.setText("Connect to Minecraft to list the mods it loaded.");
            return;
        }
        details.addRow(new Object[]{"Minecraft", env.minecraftVersion()});
        details.addRow(new Object[]{"Mod loader", env.loaderName() + " " + env.loaderVersion()});
        details.addRow(new Object[]{"Modlens", env.modVersion()});
        details.addRow(new Object[]{"Java", env.javaVersion()});
        details.addRow(new Object[]{"Operating system", env.osName()});
        if (session != null) {
            details.addRow(new Object[]{"Process ID", String.valueOf(session.pid())});
            details.addRow(new Object[]{"Local port", String.valueOf(session.port())});
            details.addRow(new Object[]{"Session ID", session.sessionId()});
        }
        for (ModInfo mod : env.installedMods()) {
            mods.addRow(new Object[]{mod.displayName(), mod.modId(), mod.version()});
        }
        modCount.setText(env.installedMods().size() + " mods loaded");
    }

    void reloadSessions() {
        sessions.setRowCount(0);
        var stored = ctx.db().getRecentSessions(30);
        for (StoredSession s : stored) {
            sessions.addRow(new Object[]{
                    s.startedAtMs() > 0 ? WHEN.format(Instant.ofEpochMilli(s.startedAtMs())) : "Unknown",
                    s.minecraftVersion(),
                    s.loader(),
                    s.modCount() >= 0 ? s.modCount() : null,
                    s.avgFps() > 0 ? s.avgFps() : null,
                    s.avgMspt() > 0 ? s.avgMspt() : null,
                    s.totalBootDurationMs() > 0 ? s.totalBootDurationMs() / 1000.0 : null,
                    s.sessionId()});
        }
        sessionCount.setText(stored.isEmpty()
                ? "No sessions yet. Sessions are saved while Modlens is connected to the game."
                : stored.size() + (stored.size() == 1 ? " session" : " sessions") + " (most recent 30)");
    }
}
