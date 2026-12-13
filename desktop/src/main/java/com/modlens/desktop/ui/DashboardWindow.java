package com.modlens.desktop.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.modlens.core.benchmark.BenchmarkProgressPayload;
import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.ModInfo;
import com.modlens.core.model.TelemetryBatch;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.protocol.RecordingStatusPayload;
import com.modlens.core.startup.StartupReport;
import com.modlens.desktop.client.ModlensClient;
import com.modlens.desktop.client.ModlensClientListener;
import com.modlens.desktop.discovery.InstanceDiscovery;
import com.modlens.desktop.export.ReportExporter;
import com.modlens.desktop.export.SessionReportData;
import com.modlens.desktop.mods.ModFileManager;
import com.modlens.desktop.storage.DatabaseManager;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The main window: a navigation rail, a top bar with the instance and the game connection, and one page at a time.
 * It owns the connection to the game and hands each message to the page that shows it.
 */
public class DashboardWindow extends JFrame implements ModlensClientListener, AppContext {

    private enum Connection {
        WAITING("Waiting for Minecraft", Ui.Status.NEUTRAL, "Find game…"),
        CONNECTING("Connecting…", Ui.Status.WARNING, "Connecting…"),
        CONNECTED("Connected", Ui.Status.GOOD, "Disconnect"),
        DISCONNECTED("Disconnected", Ui.Status.NEUTRAL, "Connect"),
        FAILED("Could not connect", Ui.Status.BAD, "Retry");

        final String text;
        final Ui.Status status;
        final String action;

        Connection(String text, Ui.Status status, String action) {
            this.text = text;
            this.status = status;
            this.action = action;
        }
    }

    private record PageInfo(String name, String description, JComponent view) {}

    private static final String LAST_PAGE_KEY = "last_active_tab";

    private final DatabaseManager db;
    private final Image appMark = new ImageIcon(Objects.requireNonNull(
            DashboardWindow.class.getResource("/com/modlens/desktop/modlens.png"))).getImage();

    // Connection and measurements
    private ModlensClient client;
    private volatile InstanceDiscovery.DiscoveredSession currentSession;
    private volatile EnvironmentInfo currentEnvironment;
    private volatile StartupReport latestStartupReport;
    private volatile ProfilingReport latestProfilingReport;
    private volatile List<ModInfo> currentMods = List.of();
    private final List<MetricSample> accumulatedTelemetry = Collections.synchronizedList(new ArrayList<>());
    private volatile long lastDbSessionUpdate;
    private String lastConnectedSessionId;
    private boolean userDisconnected;
    private Connection connection = Connection.WAITING;
    private Timer autoListener;

    // Pages
    private final LiveSessionPage live;
    private final BenchmarksPage benchmarks;
    private final ExperimentsPanel experiments;
    private final FindingsPage findings;
    private final ProfilerPage profiler;
    private final StartupPage startup;
    private final HostProcessesPanel hostProcesses;
    private final ModLibraryPage modLibrary;
    private final ServerPackPanel serverPack;
    private final RunHistoryPage runHistory;

    // Frame
    private final Map<String, PageInfo> pageInfo = new LinkedHashMap<>();
    private final Map<String, NavButton> nav = new LinkedHashMap<>();
    private final ButtonGroup navGroup = new ButtonGroup();
    private final CardLayout pageCards = new CardLayout();
    private final JPanel pages = Ui.transparent(pageCards);
    private final JLabel pageTitle = Ui.label("", "h1");
    private final JLabel pageDescription = Ui.muted("");
    private final JLabel instanceName = Ui.label("No instance selected", "h4");
    private final JPanel instanceBox = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
    private final JLabel connectionLabel = Ui.label("");
    private final JButton connectionButton = new JButton();
    private String currentPage;

    public DashboardWindow(DatabaseManager db) {
        super("Modlens");
        this.db = db;
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setIconImages(java.util.stream.Stream.of(16, 24, 32, 48, 64, 128, 256)
                .map(size -> appMark.getScaledInstance(size, size, Image.SCALE_SMOOTH)).toList());

        live = new LiveSessionPage(this);
        benchmarks = new BenchmarksPage(this);
        experiments = new ExperimentsPanel(this, result -> {
            db.saveBenchmarkRun(result.benchmarkId(), result);
            benchmarks.addResult(result, false);
        });
        findings = new FindingsPage(this, this::analysisInput, () -> currentMods, this::showFindingsCount);
        profiler = new ProfilerPage(this, modId -> {
            experiments.selectMod(modId);
            showPage(EXPERIMENTS);
        });
        startup = new StartupPage();
        hostProcesses = new HostProcessesPanel(() -> currentSession != null ? currentSession.pid() : -1);
        modLibrary = new ModLibraryPage(this, this::showInstanceName);
        serverPack = new ServerPackPanel(db, modLibrary::activeModsDirectory);
        runHistory = new RunHistoryPage(this);

        setContentPane(buildFrame());
        setSize(Ui.px(1280), Ui.px(850));
        setMinimumSize(new Dimension(Ui.px(950), Ui.px(680)));
        setLocationRelativeTo(null);

        showInstanceName(modLibrary.instanceName());
        setConnection(Connection.WAITING);
        loadStoredBenchmarks();
        restorePage();
        startAutoListener();

        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) {
                // Start keyboard focus on the open page's rail entry, not the first one, so focus and selection agree.
                NavButton selected = nav.get(currentPage);
                if (selected != null) selected.requestFocusInWindow();
            }

            @Override public void windowClosing(WindowEvent e) {
                if (autoListener != null) autoListener.stop();
                if (client != null && client.isOpen()) client.close();
                db.close();
            }
        });
    }

    // ---- Frame -----------------------------------------------------------------------------------

    private JComponent buildFrame() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Ui.BACKGROUND);
        root.add(buildRail(), BorderLayout.WEST);

        JPanel workspace = Ui.transparent(new BorderLayout());
        workspace.add(buildTopBar(), BorderLayout.NORTH);

        JPanel content = Ui.transparent(new BorderLayout(0, Ui.px(14)));
        content.setBorder(Ui.padding(18, 24, 16, 24));
        JPanel header = Ui.transparent(new BorderLayout(0, Ui.px(2)));
        header.add(pageTitle, BorderLayout.NORTH);
        header.add(pageDescription, BorderLayout.SOUTH);
        pageTitle.getAccessibleContext().setAccessibleDescription("Page title");
        content.add(header, BorderLayout.NORTH);
        content.add(pages, BorderLayout.CENTER);
        workspace.add(content, BorderLayout.CENTER);
        root.add(workspace, BorderLayout.CENTER);
        return root;
    }

    private JComponent buildRail() {
        JPanel rail = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Ui.RAIL);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        rail.setLayout(new BoxLayout(rail, BoxLayout.Y_AXIS));
        rail.setBorder(Ui.padding(18, 10, 14, 10));
        rail.setPreferredSize(new Dimension(Ui.px(204), 0));
        rail.getAccessibleContext().setAccessibleName("Pages");

        JLabel brand = Ui.label("Modlens", "h3");
        brand.setForeground(Ui.RAIL_TEXT);
        brand.setIcon(new ImageIcon(appMark.getScaledInstance(Ui.px(28), Ui.px(28), Image.SCALE_SMOOTH)));
        brand.setIconTextGap(Ui.px(10));
        brand.setBorder(Ui.padding(0, 6, 6, 0));
        brand.setAlignmentX(LEFT_ALIGNMENT);
        rail.add(brand);

        group(rail, "Measure");
        page(rail, LIVE, "Frame rate, server tick time and memory while you play.", live);
        page(rail, BENCHMARKS, "Repeatable in-game tests you can compare run against run.", benchmarks);
        page(rail, EXPERIMENTS, "Measure the pack with and without chosen mods, in disposable copies of a Prism instance.", experiments);
        group(rail, "Inspect");
        page(rail, FINDINGS, "What looks slow, the measurements behind it, and what to try.", findings);
        page(rail, PROFILER, "Which mods and methods use the CPU, and how long garbage collection pauses the game.", profiler);
        page(rail, STARTUP, "How long the game took to start, and which mods were busiest while loading.", startup);
        page(rail, HOST_PROCESSES, "Other programs on this computer that compete with the game for the CPU.", hostProcesses);
        group(rail, "Pack");
        page(rail, MOD_LIBRARY, "Turn mods on and off in an instance. Changes are blocked while the game is running.", modLibrary);
        page(rail, SERVER_PACK, "Decide which mods a dedicated server needs and export them.", serverPack);
        group(rail, "Records");
        page(rail, RUN_HISTORY, "The connected game's details and every session saved on this computer.", runHistory);

        rail.add(Box.createVerticalGlue());
        NavButton settings = new NavButton("Settings");
        settings.setToolTipText("Theme and program locations (Ctrl+Comma)");
        settings.addActionListener(e -> {
            settings.setSelected(false);
            SettingsDialog.open(this, db);
        });
        rail.add(settings);
        getRootPane().registerKeyboardAction(e -> settings.doClick(),
                KeyStroke.getKeyStroke(KeyEvent.VK_COMMA, InputEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);

        // Ctrl+1 … Ctrl+9 and Ctrl+0 jump straight to a page; arrow keys move along the rail.
        List<NavButton> buttons = new ArrayList<>(nav.values());
        for (int i = 0; i < buttons.size() && i < 10; i++) {
            NavButton button = buttons.get(i);
            int key = i == 9 ? KeyEvent.VK_0 : KeyEvent.VK_1 + i;
            getRootPane().registerKeyboardAction(e -> button.doClick(),
                    KeyStroke.getKeyStroke(key, InputEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);
            button.setToolTipText(pageInfo.get(button.getText()).description() + "  (Ctrl+" + (i == 9 ? 0 : i + 1) + ")");
        }
        buttons.add(settings);
        for (int i = 0; i < buttons.size(); i++) {
            NavButton previous = buttons.get((i + buttons.size() - 1) % buttons.size());
            NavButton next = buttons.get((i + 1) % buttons.size());
            NavButton button = buttons.get(i);
            button.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "railPrevious");
            button.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "railNext");
            button.getActionMap().put("railPrevious", action(previous::requestFocusInWindow));
            button.getActionMap().put("railNext", action(next::requestFocusInWindow));
        }
        return rail;
    }

    private static Action action(Runnable runnable) {
        return new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { runnable.run(); }
        };
    }

    private void group(JPanel rail, String name) {
        JLabel label = Ui.style(new JLabel(name), "small");
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        label.setForeground(Ui.RAIL_MUTED);
        label.setBorder(Ui.padding(16, 14, 4, 0));
        label.setAlignmentX(LEFT_ALIGNMENT);
        rail.add(label);
    }

    private void page(JPanel rail, String name, String description, JComponent view) {
        pageInfo.put(name, new PageInfo(name, description, view));
        NavButton button = new NavButton(name);
        button.addActionListener(e -> showPage(name));
        navGroup.add(button);
        nav.put(name, button);
        rail.add(button);
        pages.add(view, name);
    }

    private JComponent buildTopBar() {
        JPanel bar = new JPanel(new BorderLayout(Ui.px(Ui.GAP), 0));
        bar.setBackground(Ui.SURFACE);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Ui.BORDER), Ui.padding(6, 20, 6, 14)));

        // The instance name takes whatever room is left and shortens itself with an ellipsis.
        instanceBox.add(Ui.muted("Instance"), BorderLayout.WEST);
        instanceBox.add(instanceName, BorderLayout.CENTER);
        instanceName.setMinimumSize(new Dimension(0, 0));
        bar.add(instanceBox, BorderLayout.CENTER);

        connectionLabel.setIconTextGap(Ui.px(6));
        connectionLabel.getAccessibleContext().setAccessibleName("Connection status");
        connectionButton.addActionListener(e -> onConnectionAction());
        JButton export = Ui.button("Export report…", this::exportReport);
        export.setToolTipText("Save everything measured in this session as an HTML or Markdown report");
        JSeparator separator = new JSeparator(SwingConstants.VERTICAL);
        separator.setPreferredSize(new Dimension(Ui.px(1), Ui.px(22)));
        bar.add(Ui.row(connectionLabel, connectionButton, separator, export), BorderLayout.EAST);
        return bar;
    }

    /** A rail entry: painted by hand so the selected page, hover and keyboard focus all read clearly on the dark rail. */
    private static final class NavButton extends JToggleButton {
        private String badge;

        NavButton(String text) {
            super(text);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setHorizontalAlignment(LEFT);
            setForeground(Ui.RAIL_TEXT);
            setBorder(Ui.padding(7, 14, 7, 10));
            setAlignmentX(LEFT_ALIGNMENT);
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override public void focusGained(java.awt.event.FocusEvent e) { repaint(); }
                @Override public void focusLost(java.awt.event.FocusEvent e) { repaint(); }
            });
        }

        void setBadge(String badge) {
            this.badge = badge;
            getAccessibleContext().setAccessibleDescription(badge == null ? null : badge + " findings");
            repaint();
        }

        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight(), arc = Ui.px(8);
            if (isSelected()) {
                g.setColor(Ui.RAIL_ACTIVE);
                g.fillRoundRect(0, 0, w, h, arc, arc);
                g.setColor(Ui.RAIL_INDICATOR);
                g.fillRoundRect(0, Ui.px(7), Ui.px(3), h - Ui.px(14), Ui.px(3), Ui.px(3));
            } else if (getModel().isRollover() || getModel().isPressed()) {
                g.setColor(Ui.RAIL_HOVER);
                g.fillRoundRect(0, 0, w, h, arc, arc);
            }
            if (isFocusOwner()) {
                g.setColor(Ui.RAIL_INDICATOR);
                g.setStroke(new BasicStroke(Ui.px(2)));
                g.drawRoundRect(Ui.px(1), Ui.px(1), w - Ui.px(2) - 1, h - Ui.px(2) - 1, arc, arc);
            }
            if (badge != null) {
                Font font = getFont().deriveFont(Font.BOLD, getFont().getSize2D() - 1f);
                g.setFont(font);
                FontMetrics metrics = g.getFontMetrics();
                int pillW = Math.max(metrics.stringWidth(badge) + Ui.px(12), metrics.getHeight() + Ui.px(4));
                int pillH = metrics.getHeight() + Ui.px(2);
                int x = w - pillW - Ui.px(8), y = (h - pillH) / 2;
                g.setColor(Ui.RAIL_INDICATOR);
                g.fillRoundRect(x, y, pillW, pillH, pillH, pillH);
                g.setColor(Ui.RAIL);
                g.drawString(badge, x + (pillW - metrics.stringWidth(badge)) / 2, y + (pillH - metrics.getHeight()) / 2 + metrics.getAscent());
            }
            g.dispose();
            super.paintComponent(graphics);
        }
    }

    // ---- Navigation ------------------------------------------------------------------------------

    @Override
    public void showPage(String page) {
        PageInfo info = pageInfo.get(page);
        if (info == null) return;
        currentPage = page;
        pageCards.show(pages, page);
        pageTitle.setText(page);
        pageDescription.setText(info.description());
        NavButton button = nav.get(page);
        if (!button.isSelected()) button.setSelected(true);
        // If the rail has keyboard focus, keep it on the page being shown (shortcuts, automatic switches).
        if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof NavButton) {
            button.requestFocusInWindow();
        }
        instanceBox.setVisible(!page.equals(SERVER_PACK)); // Server pack picks its own source folder.
        db.saveAppSetting(LAST_PAGE_KEY, page);
        if (page.equals(MOD_LIBRARY)) {
            modLibrary.updateLock();
            modLibrary.refresh();
        } else if (page.equals(RUN_HISTORY)) {
            runHistory.reloadSessions();
        }
    }

    /** Opens the page used last time. On the very first launch that is Live session, the page that needs no setup. */
    private void restorePage() {
        String saved = db.getAppSetting(LAST_PAGE_KEY, LIVE);
        String page = switch (saved == null ? LIVE : saved) {
            case "Mods Manager" -> MOD_LIBRARY;
            case "CPU Profiler & Hotspots" -> PROFILER;
            case "Live Telemetry Stream" -> LIVE;
            case "Repeatable Benchmarks" -> BENCHMARKS;
            case "Startup & Loading" -> STARTUP;
            case "Session & History" -> RUN_HISTORY;
            case "Host Processes" -> HOST_PROCESSES;
            default -> saved.startsWith("Diagnostic Findings") ? FINDINGS : saved;
        };
        showPage(pageInfo.containsKey(page) ? page : LIVE);
    }

    private void showFindingsCount(int count) {
        nav.get(FINDINGS).setBadge(count > 0 ? String.valueOf(count) : null);
    }

    private void showInstanceName(String name) {
        instanceName.setText(name == null || name.isBlank() ? "No instance selected" : name);
        Path dir = modLibrary == null ? null : modLibrary.activeModsDirectory();
        instanceName.setToolTipText(dir != null ? dir.toString() : null);
    }

    // ---- AppContext ------------------------------------------------------------------------------

    @Override public DatabaseManager db() { return db; }

    @Override public ModlensClient client() { return client; }

    @Override public InstanceDiscovery.DiscoveredSession session() { return currentSession; }

    @Override public boolean isMinecraftRunning() { return ModFileManager.isMinecraftRunning(currentSession, client); }

    @Override public void findGame() { autoDiscoverAndConnect(true); }

    // ---- Connection ------------------------------------------------------------------------------

    private void setConnection(Connection state) {
        connection = state;
        String text = state.text;
        if (state == Connection.CONNECTED && currentEnvironment != null) {
            text = "Connected · Minecraft " + currentEnvironment.minecraftVersion() + " · " + currentEnvironment.loaderName();
        }
        connectionLabel.setText(text);
        connectionLabel.setIcon(Icons.status(state.status));
        connectionLabel.setForeground(state == Connection.CONNECTED ? Ui.TEXT : state.status.tone);
        connectionButton.setText(state.action);
        connectionButton.setEnabled(state != Connection.CONNECTING);
        connectionButton.setToolTipText(switch (state) {
            case WAITING -> "Look for a running game now, or choose its instance folder";
            case CONNECTED -> "Stop receiving measurements from the game";
            case DISCONNECTED -> currentSession != null ? "Reconnect to the game (process " + currentSession.pid() + ")" : null;
            case FAILED -> "Try connecting to the game again";
            default -> null;
        });
        boolean connected = state == Connection.CONNECTED;
        live.setConnected(connected);
        profiler.setConnected(connected);
        benchmarks.setConnected(connected);
        findings.setCanAnalyze(connected || hasMeasurements());
    }

    private boolean hasMeasurements() {
        return !accumulatedTelemetry.isEmpty() || latestProfilingReport != null || latestStartupReport != null;
    }

    private void onConnectionAction() {
        switch (connection) {
            case CONNECTED -> {
                userDisconnected = true;
                client.close();
            }
            case DISCONNECTED, FAILED -> {
                userDisconnected = false;
                if (currentSession != null) connectToSession(currentSession);
                else autoDiscoverAndConnect(true);
            }
            default -> autoDiscoverAndConnect(true);
        }
    }

    /** Checks for a running game every 750 ms and connects on its own, unless the user chose Disconnect. */
    private void startAutoListener() {
        autoListener = new Timer(750, e -> {
            modLibrary.updateLock();
            if (client != null && client.isOpen()) return;
            if (userDisconnected || connection == Connection.CONNECTING) return;
            Optional<InstanceDiscovery.DiscoveredSession> found = InstanceDiscovery.findActiveSession();
            if (found.isPresent()) {
                var session = found.get();
                if (currentSession == null || !currentSession.sessionId().equals(session.sessionId())) {
                    adoptSession(session, "Running instance");
                    connectToSession(session);
                }
            } else if (connection != Connection.FAILED && connection != Connection.WAITING) {
                setConnection(Connection.WAITING);
            }
        });
        autoListener.start();
    }

    public void autoDiscoverAndConnect(boolean promptIfNotFound) {
        userDisconnected = false;
        Optional<InstanceDiscovery.DiscoveredSession> found = InstanceDiscovery.findActiveSession();
        if (found.isPresent()) {
            adoptSession(found.get(), "Running instance");
            connectToSession(currentSession);
            return;
        }
        if (!promptIfNotFound) return;
        int choice = JOptionPane.showOptionDialog(this,
                "Modlens did not find a running game.\n\n"
                        + "Start Minecraft with the Modlens mod installed and this window connects on its own.\n"
                        + "If the game is already running, choose its instance folder (or its modlens-session.json file).",
                "Find a running game", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                new String[]{"Choose folder…", "Cancel"}, "Choose folder…");
        if (choice != 0) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Choose the Minecraft instance folder or modlens-session.json");
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File selected = chooser.getSelectedFile();
        Optional<InstanceDiscovery.DiscoveredSession> manual = InstanceDiscovery.readActiveSession(selected.toPath());
        if (manual.isPresent()) {
            adoptSession(manual.get(), "Chosen instance");
            connectToSession(currentSession);
        } else {
            JOptionPane.showMessageDialog(this,
                    "No running Modlens session was found in:\n" + selected.getAbsolutePath()
                            + "\n\nStart Minecraft with Modlens installed, then try again.",
                    "No running game found", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void adoptSession(InstanceDiscovery.DiscoveredSession session, String label) {
        currentSession = session;
        Path mods = session.getModsDirectory();
        if (mods != null && Files.isDirectory(mods)) {
            modLibrary.selectOrAddInstanceFolder(mods, label + " (" + session.loader() + ")");
        }
    }

    private void connectToSession(InstanceDiscovery.DiscoveredSession session) {
        try {
            if (client != null && !client.isClosed()) client.close();
            if (!session.sessionId().equals(lastConnectedSessionId)) {
                // A different game launch: start the charts and analysis from scratch.
                lastConnectedSessionId = session.sessionId();
                accumulatedTelemetry.clear();
                latestProfilingReport = null;
                live.reset();
            }
            setConnection(Connection.CONNECTING);
            client = new ModlensClient(new URI("ws://127.0.0.1:" + session.port()), session.authToken(), this);
            client.connect();
        } catch (Exception e) {
            onError(e);
        }
    }

    // ---- Messages from the game (arrive off the event thread) -----------------------------------

    @Override
    public void onConnected() {
        SwingUtilities.invokeLater(modLibrary::updateLock);
    }

    @Override
    public void onHandshakeAuthenticated(EnvironmentInfo env) {
        currentEnvironment = env;
        currentMods = env.installedMods();
        var session = currentSession;
        if (session != null) {
            db.saveOrUpdateSession(session.sessionId(), session.startedAtEpochMs(), env.minecraftVersion(),
                    env.loaderName() + " " + env.loaderVersion(), env.installedMods().size(), -1.0, -1.0,
                    latestStartupReport != null ? latestStartupReport.totalBootDurationMs() : -1L);
        }
        SwingUtilities.invokeLater(() -> {
            setConnection(Connection.CONNECTED);
            runHistory.showEnvironment(env, session);
            runHistory.reloadSessions();
            if (session != null && session.getModsDirectory() != null && Files.isDirectory(session.getModsDirectory())) {
                modLibrary.selectOrAddInstanceFolder(session.getModsDirectory(), "Running instance (" + env.loaderName() + ")");
            }
            modLibrary.updateLock();
            modLibrary.refresh();
        });
    }

    @Override
    public void onTelemetryBatchReceived(TelemetryBatch batch) {
        synchronized (accumulatedTelemetry) {
            accumulatedTelemetry.addAll(batch.samples());
            if (accumulatedTelemetry.size() > 2000) {
                accumulatedTelemetry.subList(0, accumulatedTelemetry.size() - 2000).clear();
            }
        }
        long now = System.currentTimeMillis();
        var session = currentSession;
        var env = currentEnvironment;
        if (now - lastDbSessionUpdate > 10_000 && session != null && env != null) {
            lastDbSessionUpdate = now;
            TelemetryWindowSummary summary = TelemetryWindowSummary.fromSamples(snapshot());
            db.saveOrUpdateSession(session.sessionId(), session.startedAtEpochMs(), env.minecraftVersion(),
                    env.loaderName() + " " + env.loaderVersion(), env.installedMods().size(),
                    summary.avgFps(), summary.avgMspt(),
                    latestStartupReport != null ? latestStartupReport.totalBootDurationMs() : -1L);
        }
        SwingUtilities.invokeLater(() -> live.onBatch(batch));
    }

    @Override
    public void onRecordingStatusChanged(RecordingStatusPayload status) {
        SwingUtilities.invokeLater(() -> profiler.onRecordingStatus(status));
    }

    @Override
    public void onProfilingReportReceived(ProfilingReport report) {
        latestProfilingReport = report;
        SwingUtilities.invokeLater(() -> {
            profiler.onReport(report);
            showPage(PROFILER);
            findings.setCanAnalyze(true);
            findings.runDiagnostics();
        });
    }

    @Override
    public void onStartupReportReceived(StartupReport report) {
        latestStartupReport = report;
        var session = currentSession;
        var env = currentEnvironment;
        if (session != null && env != null) {
            db.saveOrUpdateSession(session.sessionId(), session.startedAtEpochMs(), env.minecraftVersion(),
                    env.loaderName() + " " + env.loaderVersion(), env.installedMods().size(), -1.0, -1.0,
                    report.totalBootDurationMs());
        }
        SwingUtilities.invokeLater(() -> {
            startup.onReport(report);
            runHistory.reloadSessions();
            findings.setCanAnalyze(true);
            findings.runDiagnostics();
        });
    }

    @Override
    public void onBenchmarkProgress(BenchmarkProgressPayload progress) {
        SwingUtilities.invokeLater(() -> benchmarks.onProgress(progress));
    }

    @Override
    public void onBenchmarkResult(BenchmarkResult result) {
        SwingUtilities.invokeLater(() -> benchmarks.addResult(result, true));
    }

    @Override
    public void onDisconnected(int code, String reason, boolean remote) {
        SwingUtilities.invokeLater(() -> {
            if (connection != Connection.FAILED) setConnection(Connection.DISCONNECTED);
            modLibrary.updateLock();
        });
    }

    @Override
    public void onError(Throwable throwable) {
        SwingUtilities.invokeLater(() -> {
            setConnection(Connection.FAILED);
            connectionLabel.setToolTipText(throwable == null ? null : String.valueOf(throwable.getMessage()));
        });
    }

    // ---- Data for pages and the report -----------------------------------------------------------

    private List<MetricSample> snapshot() {
        synchronized (accumulatedTelemetry) {
            return new ArrayList<>(accumulatedTelemetry);
        }
    }

    private AnalysisContext analysisInput() {
        return new AnalysisContext(TelemetryWindowSummary.fromSamples(snapshot()), latestProfilingReport,
                latestStartupReport, currentMods, System.currentTimeMillis());
    }

    private void loadStoredBenchmarks() {
        List<BenchmarkResult> stored = new ArrayList<>(db.getHistoricalBenchmarks());
        Collections.reverse(stored); // Stored newest first; list them oldest first so new runs append at the end.
        for (BenchmarkResult result : stored) benchmarks.addResult(result, false);
    }

    private void exportReport() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Export a Modlens report");
        chooser.setSelectedFile(new File("modlens-report-" + System.currentTimeMillis() + ".html"));
        FileNameExtensionFilter html = new FileNameExtensionFilter("Web page (*.html)", "html");
        FileNameExtensionFilter markdown = new FileNameExtensionFilter("Markdown (*.md)", "md");
        chooser.addChoosableFileFilter(html);
        chooser.addChoosableFileFilter(markdown);
        chooser.setFileFilter(html);
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;

        File file = chooser.getSelectedFile();
        String lower = file.getName().toLowerCase(java.util.Locale.ROOT);
        boolean isMarkdown = lower.endsWith(".md") || (chooser.getFileFilter() == markdown && !lower.endsWith(".html"));
        if (isMarkdown && !lower.endsWith(".md")) file = new File(file.getAbsolutePath() + ".md");
        else if (!isMarkdown && !lower.endsWith(".html")) file = new File(file.getAbsolutePath() + ".html");

        SessionReportData data = new SessionReportData(currentEnvironment, TelemetryWindowSummary.fromSamples(snapshot()),
                latestStartupReport, latestProfilingReport, findings.findings(), benchmarks.results(), System.currentTimeMillis());
        try {
            if (isMarkdown) ReportExporter.exportToMarkdown(data, file.toPath());
            else ReportExporter.exportToHtml(data, file.toPath());
            JOptionPane.showMessageDialog(this, "The report was saved to:\n" + file.getAbsolutePath(),
                    "Report exported", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "The report could not be saved:\n" + ex.getMessage(),
                    "Export failed", JOptionPane.ERROR_MESSAGE);
        }
    }
}
