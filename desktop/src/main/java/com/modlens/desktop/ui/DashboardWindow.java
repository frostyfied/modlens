package com.modlens.desktop.ui;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.diagnostic.engine.DiagnosticEngine;
import com.modlens.core.diagnostic.engine.TelemetryWindowSummary;
import com.modlens.core.model.Confidence;
import com.modlens.core.model.DiagnosticCategory;
import com.modlens.core.model.DiagnosticEvidence;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.DiagnosticRecommendation;
import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import com.modlens.core.model.ModInfo;
import com.modlens.core.model.Severity;
import com.modlens.core.model.TelemetryBatch;
import com.modlens.core.profiler.model.ExecutionHotspot;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.protocol.RecordingStatusPayload;
import com.modlens.desktop.client.ModlensClient;
import com.modlens.desktop.client.ModlensClientListener;
import com.modlens.desktop.discovery.DiscoveredInstance;
import com.modlens.desktop.discovery.InstanceDiscovery;
import com.modlens.desktop.mods.BatchToggleResult;
import com.modlens.desktop.mods.ModFileEntry;
import com.modlens.desktop.mods.ModFileManager;
import com.modlens.desktop.mods.ModToggleResult;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Main desktop dashboard window for Modlens, featuring live telemetry with unit filtering/sorting
 * and JFR CPU / GC profiling diagnostics.
 */
public class DashboardWindow extends JFrame implements ModlensClientListener {

    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss.SSS");

    // Header components
    private JLabel statusBadge;
    private JButton connectButton;
    private JButton discoverButton;

    // Live Metrics Cards
    private JLabel msptValueLabel;
    private JLabel tpsValueLabel;
    private JLabel fpsValueLabel;
    private JLabel heapValueLabel;
    private JProgressBar heapBar;
    private JLabel worldValueLabel;

    // Tabs
    private final CardLayout pageLayout = new CardLayout();
    private final JPanel pages = new JPanel(pageLayout);
    private final Map<String, JButton> destinations = new java.util.LinkedHashMap<>();
    private final JLabel pageTitle = new JLabel();
    private final JLabel instanceTitle = new JLabel("Local workspace");
    private final Color railColor = Color.decode("#202923");
    private final Image appMark = new ImageIcon(java.util.Objects.requireNonNull(
            DashboardWindow.class.getResource("/com/modlens/desktop/modlens.png"))).getImage();
    private ExperimentsPanel experiments;

    // Live Telemetry Tab components
    private DefaultTableModel telemetryTableModel;
    private TableRowSorter<DefaultTableModel> telemetrySorter;
    private JCheckBox filterFpsCheck;
    private JCheckBox filterMsCheck;
    private JCheckBox filterBytesCheck;
    private JCheckBox filterCountCheck;
    private JTextField telemetrySearchField;
    private JToggleButton pauseStreamToggle;
    private JLabel telemetryRowCountLabel;

    // Installed Mods Tab
    private DefaultTableModel modsTableModel;
    private TableRowSorter<DefaultTableModel> modsSorter;
    private JLabel modCountLabel;
    private JTextArea sessionDetailsArea;

    // Mods Manager Tab Components
    private JComboBox<DiscoveredInstance> instanceCombo;
    private JLabel safetyLockBadge;
    private JLabel modsSummaryLabel;
    private DefaultTableModel modFilesTableModel;
    private TableRowSorter<DefaultTableModel> modFilesSorter;
    private JTable modFilesTable;
    private JTextField modSearchField;
    private JComboBox<String> modFilterCombo;
    private JButton toggleModBtn;
    private JButton enableAllModsBtn;
    private JButton disableAllModsBtn;
    private JButton openModsFolderBtn;
    private JButton refreshModsBtn;
    private JLabel modActionStatusLabel;
    private Path activeModsDirectory;
    private List<ModFileEntry> loadedModFiles = new ArrayList<>();

    // Profiling Tab components
    private JTextField profilingNameField;
    private JComboBox<String> samplingRateCombo;
    private JButton startProfilingBtn;
    private JButton stopProfilingBtn;
    private JLabel profilingStatusBadge;
    private JLabel profilerTotalSamplesLabel;
    private JLabel profilerModBreakdownLabel;
    private JLabel profilerGcLabel;
    private DefaultTableModel hotspotsTableModel;
    private TableRowSorter<DefaultTableModel> hotspotsSorter;

    private Timer recordingTimer;
    private long recordingStartTime = 0;

    private ModlensClient client;
    private InstanceDiscovery.DiscoveredSession currentSession;

    // Diagnostic Engine & Findings Tab
    private final DiagnosticEngine diagnosticEngine = DiagnosticEngine.createDefault();
    private final List<MetricSample> accumulatedTelemetry = Collections.synchronizedList(new ArrayList<>());
    private volatile ProfilingReport latestProfilingReport = null;
    private List<ModInfo> currentMods = new ArrayList<>();
    private final List<DiagnosticFinding> allFindings = new ArrayList<>();

    private DefaultListModel<DiagnosticFinding> findingsListModel;
    private JList<DiagnosticFinding> findingsList;
    private JLabel findingsStatusLabel;
    private JButton runDiagnosticsBtn;
    private JComboBox<String> findingsFilterCombo;

    // Finding Inspector components
    private CardLayout detailCardLayout;
    private JPanel detailCardsContainer;
    private JLabel detailTitleLabel;
    private JLabel detailCategoryBadge;
    private JLabel detailSeverityBadge;
    private JLabel detailConfidenceBadge;
    private JLabel detailModBadge;
    private JTextArea detailExplanationArea;
    private DefaultTableModel evidenceTableModel;
    private JTextArea recActionArea;
    private JTextArea recVerifyArea;
    private JTextArea recNotesArea;

    // Startup & Loading Tab components
    private volatile com.modlens.core.startup.StartupReport latestStartupReport = null;
    private JLabel startupTotalDurationLabel;
    private JLabel startupSlowestModLabel;
    private JLabel startupPhaseStatusLabel;
    private DefaultTableModel startupPhasesTableModel;
    private DefaultTableModel startupModsTableModel;
    private TableRowSorter<DefaultTableModel> startupModsSorter;
    private Timer autoListenerTimer;
    private boolean userManuallyDisconnected = false;

    // Repeatable Benchmarks & Comparison components
    private final List<com.modlens.core.benchmark.BenchmarkResult> recordedBenchmarks = new ArrayList<>();
    private JComboBox<com.modlens.core.benchmark.BenchmarkScenario> scenarioCombo;
    private JTextField warmupField;
    private JTextField durationField;
    private JButton startBenchmarkButton;
    private JButton cancelBenchmarkButton;
    private JProgressBar benchmarkProgressBar;
    private JLabel benchmarkStatusLabel;
    private DefaultTableModel benchmarkHistoryTableModel;
    private JComboBox<String> compareBaselineCombo;
    private JComboBox<String> compareTargetCombo;
    private JLabel verdictLabel;
    private final DefaultTableModel comparisonRows = new DefaultTableModel(
            new String[]{"Metric", "Baseline", "Candidate", "Change"}, 0) {
        @Override public boolean isCellEditable(int row, int col) { return false; }
    };
    private JTextArea compCaveatsArea;
    private JCheckBox pregenChunksCheck;
    private JCheckBox useCustomAnchorCheck;
    private JTextField anchorXField;
    private JTextField anchorYField;
    private JTextField anchorZField;

    // SQLite Persistence & Exporting
    private final com.modlens.desktop.storage.DatabaseManager databaseManager = new com.modlens.desktop.storage.DatabaseManager();
    private volatile EnvironmentInfo currentEnvironment = null;
    private DefaultTableModel historicalSessionsTableModel;
    private long lastDbSessionUpdate = 0;

    public DashboardWindow() {
        super("Modlens — Performance & Diagnostic Studio");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setIconImages(java.util.stream.Stream.of(16, 24, 32, 48, 64, 128, 256)
                .map(size -> appMark.getScaledInstance(size, size, Image.SCALE_SMOOTH)).toList());
        setSize(1280, 850);
        setMinimumSize(new Dimension(950, 680));
        setLocationRelativeTo(null);

        initUI();
        initModsManager();
        restoreActiveTab();
        loadHistoricalData();
        startAutoListener();

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                databaseManager.close();
            }
        });
    }

    private void loadHistoricalData() {
        // Load past benchmarks from SQLite into UI
        List<com.modlens.core.benchmark.BenchmarkResult> pastBenchmarks = databaseManager.getHistoricalBenchmarks();
        for (com.modlens.core.benchmark.BenchmarkResult b : pastBenchmarks) {
            addBenchmarkResult(b, false);
        }
        loadHistoricalSessions();
    }

    private void loadHistoricalSessions() {
        if (historicalSessionsTableModel == null) return;
        historicalSessionsTableModel.setRowCount(0);
        List<com.modlens.desktop.storage.StoredSession> sessions = databaseManager.getRecentSessions(30);
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(java.time.ZoneId.systemDefault());

        for (com.modlens.desktop.storage.StoredSession s : sessions) {
            String dateStr = s.startedAtMs() > 0 ? fmt.format(java.time.Instant.ofEpochMilli(s.startedAtMs())) : "Unknown";
            String bootStr = s.totalBootDurationMs() > 0 ? String.format("%.1f s", s.totalBootDurationMs() / 1000.0) : "--";
            historicalSessionsTableModel.addRow(new Object[]{
                    s.sessionId(),
                    dateStr,
                    s.minecraftVersion(),
                    s.loader(),
                    s.modCount() + " mods",
                    s.avgFps() > 0 ? String.format("%.0f", s.avgFps()) : "--",
                    s.avgMspt() > 0 ? String.format("%.1f ms", s.avgMspt()) : "--",
                    bootStr
            });
        }
    }

    private void initUI() {
        JPanel root = new JPanel(new BorderLayout());
        JPanel rail = new JPanel();
        rail.setLayout(new BoxLayout(rail, BoxLayout.Y_AXIS));
        rail.setBackground(railColor);
        rail.setPreferredSize(new Dimension(176, 0));
        rail.setBorder(new EmptyBorder(20, 10, 16, 10));
        JLabel brand = new JLabel("Modlens", new ImageIcon(appMark.getScaledInstance(30, 30, Image.SCALE_SMOOTH)), JLabel.LEFT);
        brand.setIconTextGap(9);
        brand.setForeground(Color.WHITE);
        brand.setFont(brand.getFont().deriveFont(Font.BOLD, 23f));
        rail.add(brand);

        addGroup(rail, "Pack");
        addPage(rail, "Mod library", "View, enable, or disable mods in a Minecraft instance.", createModsManagerTab());
        addPage(rail, "Server pack", "Review and export the mods needed on a dedicated server.",
                new ServerPackPanel(databaseManager, () -> activeModsDirectory));
        addGroup(rail, "Measure");
        JPanel live = new JPanel(new BorderLayout(0, 12));
        live.add(createMetricCardsPanel(), BorderLayout.NORTH);
        live.add(createTelemetryTab(), BorderLayout.CENTER);
        addPage(rail, "Live session", "Watch FPS, server tick time, and memory as you play.", live);
        addPage(rail, "Benchmarks", "Run and compare repeatable tests with individual frame and tick timings.",
                createBenchmarkTab());
        experiments = new ExperimentsPanel(result -> {
            databaseManager.saveBenchmarkRun(result.benchmarkId(), result);
            addBenchmarkResult(result, false);
        });
        addPage(rail, "Experiments", "Compare mod changes in isolated copies of a Prism instance.", experiments);
        addGroup(rail, "Inspect");
        addPage(rail, "Findings", "Review performance findings, supporting measurements, and verification steps.",
                createFindingsTab());
        addPage(rail, "CPU profiler", "Record Java CPU activity and garbage collection pauses.", createProfilerTab());
        addPage(rail, "Startup", "See how long each phase of Minecraft startup took.", createStartupTab());
        addPage(rail, "Host processes", "Inspect CPU and memory usage by processes on this computer.",
                new HostProcessesPanel());
        addGroup(rail, "Records");
        addPage(rail, "Run history", "Browse saved Minecraft sessions and their performance summaries.",
                createSessionTab());
        rail.add(Box.createVerticalGlue());
        statusBadge = new JLabel("Disconnected");
        statusBadge.setForeground(Color.WHITE);
        statusBadge.setOpaque(true);
        statusBadge.setBackground(railColor);
        statusBadge.setBorder(new EmptyBorder(5, 9, 5, 9));
        rail.add(statusBadge);
        root.add(rail, BorderLayout.WEST);

        JPanel workspace = new JPanel(new BorderLayout());
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setBackground(Color.WHITE);
        bar.setBorder(new EmptyBorder(8, 22, 8, 14));
        bar.add(instanceTitle, BorderLayout.WEST);
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        tools.setOpaque(false);
        discoverButton = new JButton("Discover instance");
        discoverButton.addActionListener(e -> autoDiscoverAndConnect(true));
        connectButton = new JButton("Connect");
        connectButton.setEnabled(false);
        connectButton.addActionListener(e -> toggleConnection());
        JButton export = new JButton("Export report");
        export.addActionListener(e -> triggerExportReport());
        tools.add(discoverButton);
        tools.add(connectButton);
        tools.add(export);
        bar.add(tools, BorderLayout.EAST);
        workspace.add(bar, BorderLayout.NORTH);
        JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setBorder(new EmptyBorder(16, 20, 14, 20));
        pageTitle.setFont(pageTitle.getFont().deriveFont(Font.BOLD, 32f));
        content.add(pageTitle, BorderLayout.NORTH);
        content.add(pages, BorderLayout.CENTER);
        workspace.add(content, BorderLayout.CENTER);
        root.add(workspace, BorderLayout.CENTER);
        setContentPane(root);
    }

    private void addGroup(JPanel rail, String name) {
        JLabel label = new JLabel(name.toUpperCase(java.util.Locale.ROOT));
        label.setBorder(new EmptyBorder(15, 9, 4, 0));
        label.setFont(label.getFont().deriveFont(Font.BOLD, 11f));
        label.setForeground(Color.decode("#B0BCB1"));
        rail.add(label);
    }

    private void addPage(JPanel rail, String name, String tooltip, JComponent page) {
        JButton button = new JButton(name);
        button.setToolTipText(tooltip);
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        button.setAlignmentX(Component.LEFT_ALIGNMENT);
        button.addActionListener(e -> showPage(name));
        destinations.put(name, button);
        rail.add(button);
        pages.add(page, name);
    }

    private void showPage(String name) {
        pageLayout.show(pages, name);
        pageTitle.setText(name);
        instanceTitle.setVisible(!name.equals("Server pack"));
        destinations.forEach((key, button) -> {
            boolean active = key.equals(name);
            button.setForeground(Color.WHITE);
            button.setBackground(active ? Color.decode("#344238") : railColor);
            button.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(
                    0, 3, 0, 0, active ? Color.decode("#D5ECAE") : railColor), new EmptyBorder(3, 9, 3, 4)));
        });
        databaseManager.saveAppSetting("last_active_tab", name);
        if (name.equals("Mod library")) { updateSafetyLockState(); refreshModFiles(); }
    }

    private JPanel createMetricCardsPanel() {
        JPanel grid = new JPanel(new GridLayout(1, 5, 10, 0));

        msptValueLabel = new JLabel("-- ms", SwingConstants.CENTER);
        grid.add(createCard("SERVER MSPT", msptValueLabel, "Target: < 50 ms"));

        tpsValueLabel = new JLabel("-- / 20.0", SwingConstants.CENTER);
        grid.add(createCard("SERVER TPS", tpsValueLabel, "Ideal: 20.0 TPS"));

        fpsValueLabel = new JLabel("-- FPS", SwingConstants.CENTER);
        grid.add(createCard("CLIENT FPS", fpsValueLabel, "Client Rendering"));

        JPanel heapPanel = new JPanel(new BorderLayout(0, 4));
        heapValueLabel = new JLabel("-- / -- MB", SwingConstants.CENTER);
        heapValueLabel.setFont(new Font("Segoe UI", Font.BOLD, 16));
        heapBar = new JProgressBar(0, 100);
        heapBar.setStringPainted(true);
        heapBar.setPreferredSize(new Dimension(100, 14));
        heapPanel.add(heapValueLabel, BorderLayout.CENTER);
        heapPanel.add(heapBar, BorderLayout.SOUTH);
        grid.add(createCustomCard("JVM HEAP", heapPanel, "Occupancy"));

        worldValueLabel = new JLabel("Chunks: -- | Ent: --", SwingConstants.CENTER);
        grid.add(createCard("WORLD METRICS", worldValueLabel, "Loaded World State"));

        return grid;
    }

    private JPanel createCard(String title, JLabel valueLabel, String subtitle) {
        valueLabel.setFont(new Font("Segoe UI", Font.BOLD, 20));
        return createCustomCard(title, valueLabel, subtitle);
    }

    private JPanel createCustomCard(String title, JComponent centerComponent, String subtitle) {
        JPanel card = new JPanel(new BorderLayout(0, 6));
        card.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(new Color(209, 216, 208), 1, true),
                new EmptyBorder(10, 10, 10, 10)
        ));

        JLabel topLabel = new JLabel(title);
        topLabel.setFont(new Font("Segoe UI", Font.BOLD, 10));
        topLabel.setForeground(Color.GRAY);

        JLabel bottomLabel = new JLabel(subtitle);
        bottomLabel.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        bottomLabel.setForeground(Color.DARK_GRAY);

        card.add(topLabel, BorderLayout.NORTH);
        card.add(centerComponent, BorderLayout.CENTER);
        card.add(bottomLabel, BorderLayout.SOUTH);
        return card;
    }

    private JComponent createModsManagerTab() {
        JTabbedPane subTabs = new JTabbedPane();
        subTabs.addTab("Mod Files (.jar / .jar.disabled)", createModFilesPanel());
        subTabs.addTab("Active Runtime Mods", createRuntimeRegistryPanel());
        return subTabs;
    }

    private JPanel createModFilesPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(new EmptyBorder(8, 8, 8, 8));

        // Top Controls Container
        JPanel topContainer = new JPanel();
        topContainer.setLayout(new BoxLayout(topContainer, BoxLayout.Y_AXIS));

        // Row 1: Instance Directory Selector
        JPanel dirRow = new JPanel(new BorderLayout(8, 0));
        JLabel dirLabel = new JLabel("Instance / Mods Directory: ");
        dirLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));

        instanceCombo = new JComboBox<>();
        instanceCombo.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        instanceCombo.addActionListener(e -> {
            DiscoveredInstance selected = (DiscoveredInstance) instanceCombo.getSelectedItem();
            if (selected != null) {
                activeModsDirectory = selected.modsDirectory();
                instanceTitle.setText(selected.name() + "  /  Local instance");
                databaseManager.saveAppSetting("selected_instance_mods_path", activeModsDirectory.toAbsolutePath().toString());
                databaseManager.saveAppSetting("selected_instance_name", selected.name());
                refreshModFiles();
            }
        });

        JPanel dirButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton browseBtn = new JButton("Browse Folder...");
        browseBtn.addActionListener(e -> chooseCustomModsFolder());
        openModsFolderBtn = new JButton("Open folder");
        openModsFolderBtn.addActionListener(e -> openActiveFolderInExplorer());
        refreshModsBtn = new JButton("Refresh");
        refreshModsBtn.addActionListener(e -> {
            updateSafetyLockState();
            refreshModFiles();
        });

        dirButtons.add(browseBtn);
        dirButtons.add(openModsFolderBtn);
        dirButtons.add(refreshModsBtn);

        dirRow.add(dirLabel, BorderLayout.WEST);
        dirRow.add(instanceCombo, BorderLayout.CENTER);
        dirRow.add(dirButtons, BorderLayout.EAST);
        dirRow.setBorder(new EmptyBorder(0, 0, 6, 0));
        topContainer.add(dirRow);

        // Row 2: Safety Lock Status Banner
        safetyLockBadge = new JLabel("  Checking Minecraft process status...", SwingConstants.LEFT);
        safetyLockBadge.setOpaque(true);
        safetyLockBadge.setFont(new Font("Segoe UI", Font.BOLD, 12));
        safetyLockBadge.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(new Color(60, 60, 60)),
                new EmptyBorder(7, 10, 7, 10)
        ));
        JPanel bannerPanel = new JPanel(new BorderLayout());
        bannerPanel.add(safetyLockBadge, BorderLayout.CENTER);
        bannerPanel.setBorder(new EmptyBorder(0, 0, 6, 0));
        topContainer.add(bannerPanel);

        // Row 3: Filter & Search Bar
        JPanel filterRow = new JPanel(new BorderLayout(8, 0));
        JPanel leftFilter = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        leftFilter.add(new JLabel("Filter:"));
        modFilterCombo = new JComboBox<>(new String[]{"All Mods", "Enabled Only", "Disabled Only"});
        modFilterCombo.addActionListener(e -> applyModsFilter());
        leftFilter.add(modFilterCombo);

        modSearchField = new JTextField();
        modSearchField.putClientProperty("JTextField.placeholderText", "Search mod name or JAR filename...");
        modSearchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { applyModsFilter(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { applyModsFilter(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { applyModsFilter(); }
        });

        modsSummaryLabel = new JLabel("0 mods");
        modsSummaryLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        modsSummaryLabel.setForeground(Color.DARK_GRAY);

        filterRow.add(leftFilter, BorderLayout.WEST);
        filterRow.add(modSearchField, BorderLayout.CENTER);
        filterRow.add(modsSummaryLabel, BorderLayout.EAST);
        topContainer.add(filterRow);

        panel.add(topContainer, BorderLayout.NORTH);

        // Center: Mod Files Table
        String[] columns = new String[]{"Status", "Mod File", "File Size", "Last Disabled", "Last Modified"};
        modFilesTableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        modFilesTable = new JTable(modFilesTableModel) {
            @Override
            public String getToolTipText(java.awt.event.MouseEvent e) {
                int row = rowAtPoint(e.getPoint());
                int col = columnAtPoint(e.getPoint());
                if (row >= 0 && col >= 0 && convertColumnIndexToModel(col) == 0) {
                    boolean isRunning = ModFileManager.isMinecraftRunning(currentSession, client);
                    if (isRunning) {
                        return "🔒 LOCKED: Minecraft is running — Cannot toggle mods";
                    }
                    Object val = getValueAt(row, col);
                    String status = val != null ? val.toString() : "";
                    return status.contains("Enabled")
                            ? "Click to disable this mod (.jar -> .jar.disabled)"
                            : "Click to enable this mod (.jar.disabled -> .jar)";
                }
                return super.getToolTipText(e);
            }
        };
        modFilesSorter = new TableRowSorter<>(modFilesTableModel);
        modFilesTable.setRowSorter(modFilesSorter);
        modFilesTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        modFilesTable.setRowHeight(24);

        // Column sizing
        modFilesTable.getColumnModel().getColumn(0).setPreferredWidth(100);
        modFilesTable.getColumnModel().getColumn(0).setMaxWidth(130);
        modFilesTable.getColumnModel().getColumn(1).setPreferredWidth(380);
        modFilesTable.getColumnModel().getColumn(2).setPreferredWidth(90);
        modFilesTable.getColumnModel().getColumn(2).setMaxWidth(120);
        modFilesTable.getColumnModel().getColumn(3).setPreferredWidth(160);
        modFilesTable.getColumnModel().getColumn(3).setMaxWidth(190);
        modFilesTable.getColumnModel().getColumn(4).setPreferredWidth(160);
        modFilesTable.getColumnModel().getColumn(4).setMaxWidth(190);

        // Custom Cell Styling
        modFilesTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int col) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, col);
                String valStr = String.valueOf(value);
                if (col == 0) {
                    setHorizontalAlignment(SwingConstants.CENTER);
                    if (valStr.contains("Enabled")) {
                        setForeground(new Color(49, 94, 67));
                        setFont(getFont().deriveFont(Font.BOLD));
                    } else {
                        setForeground(Color.DARK_GRAY);
                        setFont(getFont().deriveFont(Font.PLAIN));
                    }
                } else if (col == 2) {
                    setHorizontalAlignment(SwingConstants.RIGHT);
                    setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
                } else if (col == 3) {
                    setHorizontalAlignment(SwingConstants.CENTER);
                    if (!valStr.equals("Never") && !valStr.equals("—")) {
                        setForeground(new Color(135, 88, 12));
                    } else {
                        setForeground(isSelected ? table.getSelectionForeground() : new Color(120, 120, 120));
                    }
                } else if (col == 4) {
                    setHorizontalAlignment(SwingConstants.CENTER);
                    setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
                } else {
                    setHorizontalAlignment(SwingConstants.LEFT);
                    setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
                }
                return c;
            }
        });

        // Hover hand cursor specifically over the Status column
        modFilesTable.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override
            public void mouseMoved(java.awt.event.MouseEvent e) {
                int col = modFilesTable.columnAtPoint(e.getPoint());
                if (col >= 0 && modFilesTable.convertColumnIndexToModel(col) == 0) {
                    modFilesTable.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                } else {
                    modFilesTable.setCursor(Cursor.getDefaultCursor());
                }
            }
        });

        // Click directly on Status column (col 0) to auto-toggle
        modFilesTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getButton() != java.awt.event.MouseEvent.BUTTON1) {
                    return;
                }
                int viewRow = modFilesTable.rowAtPoint(e.getPoint());
                int viewCol = modFilesTable.columnAtPoint(e.getPoint());
                if (viewRow >= 0 && viewCol >= 0) {
                    int modelCol = modFilesTable.convertColumnIndexToModel(viewCol);
                    if (modelCol == 0) {
                        // Clicked directly in Status column: select row and auto-toggle
                        modFilesTable.setRowSelectionInterval(viewRow, viewRow);
                        toggleModAtViewRow(viewRow);
                    }
                }
            }
        });

        panel.add(new JScrollPane(modFilesTable), BorderLayout.CENTER);

        // Bottom Action Bar
        JPanel bottomPanel = new JPanel(new BorderLayout(8, 0));
        bottomPanel.setBorder(new EmptyBorder(6, 0, 0, 0));

        JPanel actionButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        toggleModBtn = new JButton("Toggle Selected (Enable/Disable)");
        toggleModBtn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        toggleModBtn.addActionListener(e -> toggleSelectedMod());

        enableAllModsBtn = new JButton("Enable All");
        enableAllModsBtn.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        enableAllModsBtn.addActionListener(e -> setAllModsEnabled(true));

        disableAllModsBtn = new JButton("Disable All (Keep Modlens)");
        disableAllModsBtn.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        disableAllModsBtn.addActionListener(e -> setAllModsEnabled(false));

        actionButtons.add(toggleModBtn);
        actionButtons.add(enableAllModsBtn);
        actionButtons.add(disableAllModsBtn);

        modActionStatusLabel = new JLabel("Ready");
        modActionStatusLabel.setFont(new Font("Segoe UI", Font.ITALIC, 11));
        modActionStatusLabel.setForeground(Color.GRAY);

        bottomPanel.add(actionButtons, BorderLayout.WEST);
        bottomPanel.add(modActionStatusLabel, BorderLayout.CENTER);

        panel.add(bottomPanel, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createRuntimeRegistryPanel() {
        JPanel modsPanel = new JPanel(new BorderLayout(5, 5));
        modsPanel.setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel searchPanel = new JPanel(new BorderLayout(5, 0));
        modCountLabel = new JLabel("No mods loaded yet (Connect to Minecraft to inspect runtime registry)");
        JTextField searchField = new JTextField();
        searchField.putClientProperty("JTextField.placeholderText", "Search detected mods...");
        searchPanel.add(modCountLabel, BorderLayout.WEST);
        searchPanel.add(searchField, BorderLayout.CENTER);
        modsPanel.add(searchPanel, BorderLayout.NORTH);

        modsTableModel = new DefaultTableModel(new String[]{"Mod ID", "Display Name", "Version"}, 0);
        JTable modsTable = new JTable(modsTableModel);
        modsSorter = new TableRowSorter<>(modsTableModel);
        modsTable.setRowSorter(modsSorter);
        searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            private void filter() {
                String text = searchField.getText().trim();
                modsSorter.setRowFilter(text.isEmpty() ? null : RowFilter.regexFilter("(?i)" + text));
            }
        });
        modsPanel.add(new JScrollPane(modsTable), BorderLayout.CENTER);
        return modsPanel;
    }

    private JPanel createSessionTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Top: Active session
        JPanel activePanel = new JPanel(new BorderLayout(0, 6));
        activePanel.setBorder(BorderFactory.createTitledBorder("Active Minecraft Session"));
        sessionDetailsArea = new JTextArea();
        sessionDetailsArea.setEditable(false);
        sessionDetailsArea.setFont(new Font("Consolas", Font.PLAIN, 13));
        sessionDetailsArea.setText("No active session connected.\nClick 'Discover Instance' to find running Minecraft instances.");
        activePanel.add(new JScrollPane(sessionDetailsArea), BorderLayout.CENTER);

        // Bottom: Historical sessions
        JPanel historyPanel = new JPanel(new BorderLayout(0, 6));
        historyPanel.setBorder(BorderFactory.createTitledBorder("Historical Sessions (SQLite Storage: ~/.modlens/modlens.db)"));

        JPanel historyBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        JButton refreshHistoryBtn = new JButton("Refresh");
        refreshHistoryBtn.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        refreshHistoryBtn.addActionListener(e -> loadHistoricalSessions());

        JLabel historyNote = new JLabel("Past sessions recorded automatically across Minecraft restarts.");
        historyNote.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        historyNote.setForeground(Color.GRAY);

        historyBar.add(refreshHistoryBtn);
        historyBar.add(historyNote);
        historyPanel.add(historyBar, BorderLayout.NORTH);

        historicalSessionsTableModel = new DefaultTableModel(
                new String[]{"Session ID", "Started", "MC Version", "Loader", "Mods", "Avg FPS", "Avg MSPT", "Boot Time"}, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
        JTable historyTable = new JTable(historicalSessionsTableModel);
        historyTable.setFillsViewportHeight(true);
        historyTable.setRowHeight(22);
        historyPanel.add(new JScrollPane(historyTable), BorderLayout.CENTER);

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, activePanel, historyPanel);
        splitPane.setDividerLocation(180);
        splitPane.setResizeWeight(0.35);
        panel.add(splitPane, BorderLayout.CENTER);
        return panel;
    }

    /**
     * Builds the Diagnostic Findings tab with findings card list and inspector.
     */
    private JPanel createFindingsTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(new EmptyBorder(8, 8, 8, 8));

        // Top Control Bar
        JPanel topBar = new JPanel(new BorderLayout(10, 5));
        topBar.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(new Color(209, 216, 208), 1, true),
                new EmptyBorder(6, 10, 6, 10)
        ));

        JPanel leftActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        runDiagnosticsBtn = new JButton("Run Diagnostic Analysis");
        runDiagnosticsBtn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        runDiagnosticsBtn.setForeground(new Color(49, 94, 67));
        runDiagnosticsBtn.setEnabled(false);
        runDiagnosticsBtn.addActionListener(e -> runDiagnostics());
        leftActions.add(runDiagnosticsBtn);

        leftActions.add(new JLabel("Filter:"));
        findingsFilterCombo = new JComboBox<>(new String[]{"All Findings", "Critical & High Only", "Mod-Attributed Only"});
        findingsFilterCombo.addActionListener(e -> applyFindingsFilter(findingsFilterCombo.getSelectedIndex()));
        leftActions.add(findingsFilterCombo);

        findingsStatusLabel = new JLabel("Click 'Run Diagnostic Analysis' to evaluate session metrics.");
        findingsStatusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        findingsStatusLabel.setForeground(Color.GRAY);

        topBar.add(leftActions, BorderLayout.WEST);
        topBar.add(findingsStatusLabel, BorderLayout.EAST);
        panel.add(topBar, BorderLayout.NORTH);

        // Center Split Pane
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        splitPane.setDividerLocation(380);
        splitPane.setContinuousLayout(true);

        // Left: Findings List
        findingsListModel = new DefaultListModel<>();
        findingsList = new JList<>(findingsListModel);
        findingsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        findingsList.setCellRenderer(new FindingCardRenderer());
        findingsList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showFindingDetail(findingsList.getSelectedValue());
            }
        });

        JPanel leftListPanel = new JPanel(new BorderLayout());
        leftListPanel.setBorder(new LineBorder(new Color(50, 53, 55), 1, true));
        leftListPanel.add(new JScrollPane(findingsList), BorderLayout.CENTER);
        splitPane.setLeftComponent(leftListPanel);

        // Right: Finding Detail / Inspector Container
        detailCardLayout = new CardLayout();
        detailCardsContainer = new JPanel(detailCardLayout);

        // Card 0: Empty
        JPanel emptyPanel = new JPanel(new GridBagLayout());
        JLabel emptyLabel = new JLabel("Select a finding to see its evidence.", SwingConstants.CENTER);
        emptyPanel.add(emptyLabel);
        detailCardsContainer.add(emptyPanel, "EMPTY");

        // Card 1: Detail
        detailCardsContainer.add(createFindingDetailPanel(), "DETAIL");

        detailCardLayout.show(detailCardsContainer, "EMPTY");
        splitPane.setRightComponent(detailCardsContainer);

        panel.add(splitPane, BorderLayout.CENTER);
        return panel;
    }

    private JScrollPane createFindingDetailPanel() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(new EmptyBorder(12, 14, 12, 14));

        // Header: Title & Badges
        detailTitleLabel = new JLabel("Finding Title");
        detailTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 15));
        detailTitleLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(detailTitleLabel);
        panel.add(Box.createVerticalStrut(6));

        JPanel badgesPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        badgesPanel.setAlignmentX(Component.LEFT_ALIGNMENT);

        detailSeverityBadge = createBadge("CRITICAL", new Color(180, 40, 40));
        detailConfidenceBadge = createBadge("HIGH CONFIDENCE", new Color(40, 110, 180));
        detailCategoryBadge = createBadge("Server Tick", new Color(70, 73, 75));
        detailModBadge = createBadge("Mod: unknown", new Color(130, 80, 220));

        badgesPanel.add(detailSeverityBadge);
        badgesPanel.add(detailConfidenceBadge);
        badgesPanel.add(detailCategoryBadge);
        badgesPanel.add(detailModBadge);
        panel.add(badgesPanel);
        panel.add(Box.createVerticalStrut(14));

        // Explanation Section
        panel.add(createSectionHeader("WHAT IS HAPPENING"));
        panel.add(Box.createVerticalStrut(4));
        detailExplanationArea = new JTextArea();
        detailExplanationArea.setEditable(false);
        detailExplanationArea.setLineWrap(true);
        detailExplanationArea.setWrapStyleWord(true);
        detailExplanationArea.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        detailExplanationArea.setOpaque(false);
        detailExplanationArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(detailExplanationArea);
        panel.add(Box.createVerticalStrut(14));

        // Supporting Evidence Table Section
        panel.add(createSectionHeader("SUPPORTING EVIDENCE & MEASURED VALUES"));
        panel.add(Box.createVerticalStrut(4));

        evidenceTableModel = new DefaultTableModel(new String[]{"Evidence", "Measured Value", "Threshold / Context"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable evidenceTable = new JTable(evidenceTableModel);
        evidenceTable.setFillsViewportHeight(true);
        evidenceTable.setRowHeight(24);
        JScrollPane evidenceScroll = new JScrollPane(evidenceTable);
        evidenceScroll.setPreferredSize(new Dimension(500, 120));
        evidenceScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 140));
        evidenceScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(evidenceScroll);
        panel.add(Box.createVerticalStrut(14));

        // Recommended Solution Section
        panel.add(createSectionHeader("RECOMMENDED ACTION"));
        panel.add(Box.createVerticalStrut(4));
        recActionArea = new JTextArea();
        recActionArea.setEditable(false);
        recActionArea.setLineWrap(true);
        recActionArea.setWrapStyleWord(true);
        recActionArea.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        recActionArea.setForeground(Color.BLACK);
        recActionArea.setOpaque(false);
        recActionArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(recActionArea);
        panel.add(Box.createVerticalStrut(12));

        // How to Verify Section
        panel.add(createSectionHeader("HOW TO VERIFY"));
        panel.add(Box.createVerticalStrut(4));
        recVerifyArea = new JTextArea();
        recVerifyArea.setEditable(false);
        recVerifyArea.setLineWrap(true);
        recVerifyArea.setWrapStyleWord(true);
        recVerifyArea.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        recVerifyArea.setForeground(new Color(49, 94, 67));
        recVerifyArea.setOpaque(false);
        recVerifyArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(recVerifyArea);
        panel.add(Box.createVerticalStrut(12));

        // Limitations & Caveats Section
        panel.add(createSectionHeader("LIMITATIONS & CAVEATS"));
        panel.add(Box.createVerticalStrut(4));
        recNotesArea = new JTextArea();
        recNotesArea.setEditable(false);
        recNotesArea.setLineWrap(true);
        recNotesArea.setWrapStyleWord(true);
        recNotesArea.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        recNotesArea.setForeground(Color.GRAY);
        recNotesArea.setOpaque(false);
        recNotesArea.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(recNotesArea);

        JScrollPane outerScroll = new JScrollPane(panel);
        outerScroll.setBorder(null);
        return outerScroll;
    }

    private JLabel createSectionHeader(String title) {
        JLabel label = new JLabel(title);
        label.setFont(new Font("Segoe UI", Font.BOLD, 11));
        label.setForeground(new Color(49, 94, 67));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private JLabel createBadge(String text, Color bg) {
        JLabel label = new JLabel("  " + text + "  ");
        label.setFont(new Font("Segoe UI", Font.BOLD, 10));
        label.setOpaque(true);
        label.setBackground(bg);
        label.setForeground(Color.WHITE);
        label.setBorder(new EmptyBorder(3, 6, 3, 6));
        return label;
    }

    private void showFindingDetail(DiagnosticFinding finding) {
        if (finding == null) {
            detailCardLayout.show(detailCardsContainer, "EMPTY");
            return;
        }

        detailTitleLabel.setText(finding.title());
        detailCategoryBadge.setText("  " + finding.category().getDisplayName() + "  ");

        Color sevColor;
        switch (finding.severity()) {
            case CRITICAL -> sevColor = new Color(200, 40, 40);
            case HIGH -> sevColor = new Color(220, 100, 30);
            case MEDIUM -> sevColor = new Color(200, 160, 30);
            default -> sevColor = new Color(50, 120, 180);
        }
        detailSeverityBadge.setText("  " + finding.severity().name() + "  ");
        detailSeverityBadge.setBackground(sevColor);

        detailConfidenceBadge.setText("  " + finding.confidence().name() + " CONFIDENCE  ");

        if (finding.suspectedModId() != null) {
            String modText = "Suspected Mod: " + finding.suspectedModId();
            for (ModInfo m : currentMods) {
                if (m.modId().equalsIgnoreCase(finding.suspectedModId())) {
                    modText = "Suspected Mod: " + m.displayName() + " (" + m.modId() + ")";
                    break;
                }
            }
            detailModBadge.setText("  " + modText + "  ");
            detailModBadge.setVisible(true);
        } else {
            detailModBadge.setVisible(false);
        }

        detailExplanationArea.setText(finding.explanation());

        evidenceTableModel.setRowCount(0);
        for (DiagnosticEvidence ev : finding.evidence()) {
            evidenceTableModel.addRow(new Object[]{ev.label(), ev.value(), ev.context()});
        }

        recActionArea.setText(finding.recommendation().action() + "\n\n" + finding.recommendation().explanation());
        recVerifyArea.setText(finding.recommendation().verificationStep());
        recNotesArea.setText(finding.recommendation().limitations());

        detailCardLayout.show(detailCardsContainer, "DETAIL");
    }

    private void applyFindingsFilter(int filterIndex) {
        findingsListModel.clear();
        for (DiagnosticFinding f : allFindings) {
            if (filterIndex == 1) {
                if (f.severity() != Severity.CRITICAL && f.severity() != Severity.HIGH) {
                    continue;
                }
            } else if (filterIndex == 2) {
                if (f.suspectedModId() == null) {
                    continue;
                }
            }
            findingsListModel.addElement(f);
        }

        if (!findingsListModel.isEmpty()) {
            findingsList.setSelectedIndex(0);
        } else {
            detailCardLayout.show(detailCardsContainer, "EMPTY");
        }
    }

    public void runDiagnostics() {
        List<MetricSample> samplesSnapshot;
        synchronized (accumulatedTelemetry) {
            samplesSnapshot = new ArrayList<>(accumulatedTelemetry);
        }

        TelemetryWindowSummary summary = TelemetryWindowSummary.fromSamples(samplesSnapshot);
        AnalysisContext context = new AnalysisContext(
                summary,
                latestProfilingReport,
                latestStartupReport,
                currentMods,
                System.currentTimeMillis()
        );

        List<DiagnosticFinding> findings = diagnosticEngine.analyze(context);

        if (currentSession != null) {
            for (DiagnosticFinding finding : findings) {
                databaseManager.saveFinding(currentSession.sessionId(), finding);
            }
        }

        SwingUtilities.invokeLater(() -> {
            allFindings.clear();
            allFindings.addAll(findings);
            applyFindingsFilter(findingsFilterCombo != null ? findingsFilterCombo.getSelectedIndex() : 0);

            destinations.get("Findings").setText("Findings" + (findings.isEmpty() ? "" : " (" + findings.size() + ")"));

            if (findings.isEmpty()) {
                findingsStatusLabel.setText("All systems nominal \u2014 No performance bottlenecks detected.");
                findingsStatusLabel.setForeground(new Color(42, 101, 61));
            } else {
                long criticalCount = findings.stream().filter(f -> f.severity() == Severity.CRITICAL).count();
                long highCount = findings.stream().filter(f -> f.severity() == Severity.HIGH).count();
                findingsStatusLabel.setText(String.format("Found %d issue(s) (%d Critical, %d High)",
                        findings.size(), criticalCount, highCount));
                findingsStatusLabel.setForeground(criticalCount > 0 ? new Color(164, 55, 51) : new Color(230, 160, 50));
            }
        });
    }

    private static class FindingCardRenderer extends JPanel implements ListCellRenderer<DiagnosticFinding> {
        private final JLabel titleLabel = new JLabel();
        private final JLabel categoryLabel = new JLabel();
        private final JLabel severityBadge = new JLabel();
        private final JLabel modBadge = new JLabel();

        public FindingCardRenderer() {
            setLayout(new BorderLayout(5, 4));
            setBorder(BorderFactory.createCompoundBorder(
                    new EmptyBorder(4, 6, 4, 6),
                    BorderFactory.createCompoundBorder(
                            new LineBorder(new Color(209, 216, 208), 1, true),
                            new EmptyBorder(8, 10, 8, 10)
                    )
            ));

            JPanel topRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            topRow.setOpaque(false);
            severityBadge.setFont(new Font("Segoe UI", Font.BOLD, 10));
            severityBadge.setOpaque(true);
            severityBadge.setForeground(Color.WHITE);
            severityBadge.setBorder(new EmptyBorder(2, 5, 2, 5));

            modBadge.setFont(new Font("Segoe UI", Font.BOLD, 10));
            modBadge.setOpaque(true);
            modBadge.setForeground(Color.WHITE);
            modBadge.setBackground(new Color(130, 80, 220));
            modBadge.setBorder(new EmptyBorder(2, 5, 2, 5));

            topRow.add(severityBadge);
            topRow.add(modBadge);

            titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
            categoryLabel.setFont(new Font("Segoe UI", Font.ITALIC, 11));
            categoryLabel.setForeground(Color.GRAY);

            JPanel centerPanel = new JPanel(new GridLayout(2, 1, 0, 2));
            centerPanel.setOpaque(false);
            centerPanel.add(titleLabel);
            centerPanel.add(categoryLabel);

            add(topRow, BorderLayout.NORTH);
            add(centerPanel, BorderLayout.CENTER);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends DiagnosticFinding> list, DiagnosticFinding value, int index, boolean isSelected, boolean cellHasFocus) {
            if (value == null) return this;

            titleLabel.setText(value.title());
            categoryLabel.setText(value.category().getDisplayName() + " \u2022 " + value.confidence().name() + " CONFIDENCE");

            Color sevColor;
            switch (value.severity()) {
                case CRITICAL -> sevColor = new Color(190, 40, 40);
                case HIGH -> sevColor = new Color(210, 95, 25);
                case MEDIUM -> sevColor = new Color(190, 150, 20);
                default -> sevColor = new Color(50, 120, 180);
            }
            severityBadge.setText(" " + value.severity().name() + " ");
            severityBadge.setBackground(sevColor);

            if (value.suspectedModId() != null) {
                modBadge.setText(" Mod: " + value.suspectedModId() + " ");
                modBadge.setVisible(true);
            } else {
                modBadge.setVisible(false);
            }

            if (isSelected) {
                setBackground(Color.decode("#E3ECDF"));
            } else {
                setBackground(Color.WHITE);
            }

            return this;
        }
    }

    /**
     * Builds the Live Telemetry Stream tab with unit checkboxes, quick presets, search, and sorting.
     */
    private JPanel createTelemetryTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(new EmptyBorder(8, 8, 8, 8));

        // Top Filter & Control Toolbar
        JPanel topBar = new JPanel(new BorderLayout(10, 5));
        topBar.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(new Color(209, 216, 208), 1, true),
                new EmptyBorder(6, 10, 6, 10)
        ));

        // Left: Unit Filters & Quick Presets
        JPanel leftControls = new JPanel(new GridLayout(2, 1, 0, 4));

        JPanel filterBox = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        JLabel filterLabel = new JLabel("Filter Units:");
        filterLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        filterLabel.setForeground(new Color(49, 94, 67));
        filterBox.add(filterLabel);

        filterFpsCheck = new JCheckBox("FPS (fps)", true);
        filterMsCheck = new JCheckBox("MSPT / Time (ms)", true);
        filterBytesCheck = new JCheckBox("Memory (bytes)", true);
        filterCountCheck = new JCheckBox("Counts (chunks/ent)", true);

        filterFpsCheck.addActionListener(e -> updateTelemetryFilter());
        filterMsCheck.addActionListener(e -> updateTelemetryFilter());
        filterBytesCheck.addActionListener(e -> updateTelemetryFilter());
        filterCountCheck.addActionListener(e -> updateTelemetryFilter());

        filterBox.add(filterFpsCheck);
        filterBox.add(filterMsCheck);
        filterBox.add(filterBytesCheck);
        filterBox.add(filterCountCheck);

        // Quick Preset buttons
        JPanel presetsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JLabel presetLabel = new JLabel("Quick Presets:");
        presetLabel.setFont(new Font("Segoe UI", Font.BOLD, 10));
        presetLabel.setForeground(Color.GRAY);
        presetsPanel.add(presetLabel);

        JButton allPresetBtn = new JButton("Show All");
        JButton onlyFpsBtn = new JButton("Only FPS");
        JButton onlyMsBtn = new JButton("Only ms (MSPT)");
        JButton fpsAndMsBtn = new JButton("FPS + MSPT");
        JButton onlyMemBtn = new JButton("Only Memory");

        allPresetBtn.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        onlyFpsBtn.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        onlyMsBtn.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        fpsAndMsBtn.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        onlyMemBtn.setFont(new Font("Segoe UI", Font.PLAIN, 10));

        allPresetBtn.addActionListener(e -> setFilterSelection(true, true, true, true));
        onlyFpsBtn.addActionListener(e -> setFilterSelection(true, false, false, false));
        onlyMsBtn.addActionListener(e -> setFilterSelection(false, true, false, false));
        fpsAndMsBtn.addActionListener(e -> setFilterSelection(true, true, false, false));
        onlyMemBtn.addActionListener(e -> setFilterSelection(false, false, true, false));

        presetsPanel.add(allPresetBtn);
        presetsPanel.add(onlyFpsBtn);
        presetsPanel.add(onlyMsBtn);
        presetsPanel.add(fpsAndMsBtn);
        presetsPanel.add(onlyMemBtn);

        leftControls.add(filterBox);
        leftControls.add(presetsPanel);

        // Right: Search & Actions
        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        telemetryRowCountLabel = new JLabel("0 samples");
        telemetryRowCountLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        telemetryRowCountLabel.setForeground(Color.GRAY);

        telemetrySearchField = new JTextField(12);
        telemetrySearchField.putClientProperty("JTextField.placeholderText", "Search telemetry...");
        telemetrySearchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { updateTelemetryFilter(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { updateTelemetryFilter(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { updateTelemetryFilter(); }
        });

        pauseStreamToggle = new JToggleButton("Pause Stream");
        pauseStreamToggle.addActionListener(e -> {
            pauseStreamToggle.setText(pauseStreamToggle.isSelected() ? "Resume Stream" : "Pause Stream");
        });

        JButton clearBtn = new JButton("Clear");
        clearBtn.addActionListener(e -> {
            telemetryTableModel.setRowCount(0);
            telemetryRowCountLabel.setText("0 samples");
        });

        rightControls.add(telemetryRowCountLabel);
        rightControls.add(telemetrySearchField);
        rightControls.add(pauseStreamToggle);
        rightControls.add(clearBtn);

        topBar.add(leftControls, BorderLayout.WEST);
        topBar.add(rightControls, BorderLayout.EAST);
        panel.add(topBar, BorderLayout.NORTH);

        // Table with Numeric Class for Value Column
        telemetryTableModel = new DefaultTableModel(new String[]{"Time", "Metric", "Value", "Unit"}, 0) {
            @Override
            public Class<?> getColumnClass(int columnIndex) {
                if (columnIndex == 2) return Double.class;
                return String.class;
            }

            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JTable telemetryTable = new JTable(telemetryTableModel);
        telemetryTable.setFillsViewportHeight(true);
        telemetrySorter = new TableRowSorter<>(telemetryTableModel);
        telemetryTable.setRowSorter(telemetrySorter);

        // Render Value column with 2 decimals and right alignment
        telemetryTable.getColumnModel().getColumn(2).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                if (value instanceof Number num) {
                    value = String.format("%,.2f", num.doubleValue());
                }
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                setHorizontalAlignment(SwingConstants.RIGHT);
                return c;
            }
        });

        panel.add(new JScrollPane(telemetryTable), BorderLayout.CENTER);
        return panel;
    }

    private void setFilterSelection(boolean fps, boolean ms, boolean bytes, boolean count) {
        filterFpsCheck.setSelected(fps);
        filterMsCheck.setSelected(ms);
        filterBytesCheck.setSelected(bytes);
        filterCountCheck.setSelected(count);
        updateTelemetryFilter();
    }

    private void updateTelemetryFilter() {
        if (telemetrySorter == null) return;

        boolean showFps = filterFpsCheck != null && filterFpsCheck.isSelected();
        boolean showMs = filterMsCheck != null && filterMsCheck.isSelected();
        boolean showBytes = filterBytesCheck != null && filterBytesCheck.isSelected();
        boolean showCount = filterCountCheck != null && filterCountCheck.isSelected();
        String query = telemetrySearchField != null ? telemetrySearchField.getText().trim().toLowerCase() : "";

        telemetrySorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
            @Override
            public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                String unit = entry.getStringValue(3).toLowerCase();
                String metric = entry.getStringValue(1).toLowerCase();

                boolean unitMatch = false;
                if (showFps && unit.contains("fps")) unitMatch = true;
                if (showMs && (unit.contains("ms") || unit.contains("ns"))) unitMatch = true;
                if (showBytes && unit.contains("byte")) unitMatch = true;
                if (showCount && unit.contains("count")) unitMatch = true;

                if (!unitMatch) return false;

                if (!query.isEmpty()) {
                    String rowText = (entry.getStringValue(0) + " " + metric + " " + entry.getStringValue(2) + " " + unit).toLowerCase();
                    return rowText.contains(query);
                }

                return true;
            }
        });
    }

    private void restoreActiveTab() {
        String saved = databaseManager.getAppSetting("last_active_tab", "Server pack");
        String page = switch (saved) {
            case "Mods Manager" -> "Mod library";
            case "CPU Profiler & Hotspots" -> "CPU profiler";
            case "Live Telemetry Stream" -> "Live session";
            case "Repeatable Benchmarks" -> "Benchmarks";
            case "Startup & Loading" -> "Startup";
            case "Session & History" -> "Run history";
            case "Host Processes" -> "Host processes";
            default -> saved.startsWith("Diagnostic Findings") ? "Findings" : saved;
        };
        showPage(destinations.containsKey(page) ? page : "Server pack");
    }

    private void initModsManager() {
        if (instanceCombo == null) return;
        String saved = databaseManager.getAppSetting("selected_instance_mods_path", null);
        String savedName = databaseManager.getAppSetting("selected_instance_name", null);
        instanceCombo.removeAllItems();

        List<DiscoveredInstance> instances = InstanceDiscovery.findKnownInstances();
        for (DiscoveredInstance inst : instances) {
            instanceCombo.addItem(inst);
        }

        boolean matched = false;
        if (saved != null) {
            Path p = Paths.get(saved);
            if (Files.isDirectory(p)) {
                for (int i = 0; i < instanceCombo.getItemCount(); i++) {
                    if (instanceCombo.getItemAt(i).modsDirectory().toAbsolutePath().normalize().equals(p.toAbsolutePath().normalize())) {
                        instanceCombo.setSelectedIndex(i);
                        activeModsDirectory = p;
                        matched = true;
                        break;
                    }
                }
                if (!matched) {
                    DiscoveredInstance custom = new DiscoveredInstance(
                            savedName != null ? savedName : ("Saved (" + p.getFileName() + ")"),
                            p,
                            "Cached Instance"
                    );
                    instanceCombo.addItem(custom);
                    instanceCombo.setSelectedItem(custom);
                    activeModsDirectory = p;
                    matched = true;
                }
            }
        }

        if (!matched && instanceCombo.getItemCount() > 0) {
            // Find the discovered instance that actually contains mod JAR files
            int bestIndex = 0;
            int maxModsFound = -1;
            for (int i = 0; i < instanceCombo.getItemCount(); i++) {
                Path d = instanceCombo.getItemAt(i).modsDirectory();
                int modCount = countModJars(d);
                if (modCount > maxModsFound) {
                    maxModsFound = modCount;
                    bestIndex = i;
                }
            }

            instanceCombo.setSelectedIndex(bestIndex);
            DiscoveredInstance chosen = instanceCombo.getItemAt(bestIndex);
            activeModsDirectory = chosen.modsDirectory();
            databaseManager.saveAppSetting("selected_instance_mods_path", activeModsDirectory.toAbsolutePath().normalize().toString());
            databaseManager.saveAppSetting("selected_instance_name", chosen.name());
        }

        updateSafetyLockState();
        refreshModFiles();
    }

    private int countModJars(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) return 0;
        try (var s = Files.list(dir)) {
            return (int) s.filter(p -> {
                String n = p.getFileName().toString();
                return n.endsWith(".jar") || n.endsWith(".jar.disabled");
            }).count();
        } catch (Exception ignored) {
            return 0;
        }
    }

    private void updateSafetyLockState() {
        boolean isRunning = ModFileManager.isMinecraftRunning(currentSession, client);
        if (safetyLockBadge != null) {
            if (isRunning) {
                String pidText = (currentSession != null && currentSession.pid() > 0) ? " (PID " + currentSession.pid() + ")" : "";
                safetyLockBadge.setText("  🔒 LOCKED: Minecraft is running" + pidText + " — Mod modifications disabled for safety.");
                safetyLockBadge.setBackground(new Color(110, 30, 30));
                safetyLockBadge.setForeground(new Color(255, 200, 200));
            } else {
                safetyLockBadge.setText("  🔓 UNLOCKED: Minecraft is not running — Safe to enable or disable mods.");
                safetyLockBadge.setBackground(new Color(25, 75, 35));
                safetyLockBadge.setForeground(new Color(200, 255, 200));
            }
        }

        boolean canModify = !isRunning;
        if (toggleModBtn != null) {
            toggleModBtn.setEnabled(canModify);
            toggleModBtn.setToolTipText(canModify ? "Toggle the selected mod between enabled and disabled" : "Mod modifications locked while Minecraft is running");
        }
        if (enableAllModsBtn != null) {
            enableAllModsBtn.setEnabled(canModify);
            enableAllModsBtn.setToolTipText(canModify ? "Enable all disabled mods in this folder" : "Mod modifications locked while Minecraft is running");
        }
        if (disableAllModsBtn != null) {
            disableAllModsBtn.setEnabled(canModify);
            disableAllModsBtn.setToolTipText(canModify ? "Disable all mods (except Modlens) in this folder" : "Mod modifications locked while Minecraft is running");
        }
    }

    private void refreshModFiles() {
        updateSafetyLockState();
        if (modFilesTableModel == null) return;

        if (activeModsDirectory == null || !Files.isDirectory(activeModsDirectory)) {
            loadedModFiles = Collections.emptyList();
            modFilesTableModel.setRowCount(0);
            updateModsSummaryLabel();
            return;
        }

        loadedModFiles = ModFileManager.scanMods(activeModsDirectory, databaseManager);
        modFilesTableModel.setRowCount(0);

        for (ModFileEntry mod : loadedModFiles) {
            String statusText = mod.isEnabled() ? "🟢 Enabled" : "⚪ Disabled";
            modFilesTableModel.addRow(new Object[]{
                    statusText,
                    mod.fileName(),
                    mod.formattedSize(),
                    mod.formattedLastDisabled(),
                    mod.formattedLastModified()
            });
        }

        applyModsFilter();
    }

    private void applyModsFilter() {
        if (modFilesSorter == null) return;
        String search = (modSearchField != null) ? modSearchField.getText().trim().toLowerCase() : "";
        String filter = (modFilterCombo != null && modFilterCombo.getSelectedItem() != null)
                ? (String) modFilterCombo.getSelectedItem()
                : "All Mods";

        modFilesSorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
            @Override
            public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                String status = entry.getStringValue(0);
                String name = entry.getStringValue(1).toLowerCase();

                if ("Enabled Only".equals(filter) && !status.contains("Enabled")) return false;
                if ("Disabled Only".equals(filter) && !status.contains("Disabled")) return false;

                if (!search.isEmpty() && !name.contains(search)) return false;

                return true;
            }
        });

        updateModsSummaryLabel();
    }

    private void updateModsSummaryLabel() {
        if (modsSummaryLabel == null) return;
        long enabledCount = loadedModFiles.stream().filter(ModFileEntry::isEnabled).count();
        long disabledCount = loadedModFiles.size() - enabledCount;
        int visibleCount = (modFilesTable != null) ? modFilesTable.getRowCount() : loadedModFiles.size();

        String text;
        if (visibleCount == loadedModFiles.size()) {
            text = String.format("Showing %d mods (%d enabled, %d disabled)", loadedModFiles.size(), enabledCount, disabledCount);
        } else {
            text = String.format("Showing %d of %d mods (%d enabled, %d disabled)", visibleCount, loadedModFiles.size(), enabledCount, disabledCount);
        }
        modsSummaryLabel.setText(text);
    }

    private void chooseCustomModsFolder() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Select Minecraft Instance or Mods Directory");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (activeModsDirectory != null && Files.exists(activeModsDirectory)) {
            chooser.setCurrentDirectory(activeModsDirectory.toFile());
        }
        int result = chooser.showOpenDialog(this);
        if (result == JFileChooser.APPROVE_OPTION) {
            Path selected = chooser.getSelectedFile().toPath();
            Path candidateMods = selected;
            if (Files.isDirectory(selected.resolve("minecraft/mods"))) {
                candidateMods = selected.resolve("minecraft/mods");
            } else if (Files.isDirectory(selected.resolve("mods"))) {
                candidateMods = selected.resolve("mods");
            }
            activeModsDirectory = candidateMods;
            databaseManager.saveAppSetting("selected_instance_mods_path", activeModsDirectory.toAbsolutePath().toString());

            DiscoveredInstance custom = new DiscoveredInstance(candidateMods.getFileName().toString(), candidateMods, "Custom");
            instanceCombo.addItem(custom);
            instanceCombo.setSelectedItem(custom);
            refreshModFiles();
        }
    }

    private void openActiveFolderInExplorer() {
        if (activeModsDirectory == null || !Files.exists(activeModsDirectory)) {
            JOptionPane.showMessageDialog(this, "Active mods directory does not exist.", "Folder Not Found", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            Desktop.getDesktop().open(activeModsDirectory.toFile());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Failed to open folder: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void toggleSelectedMod() {
        int viewRow = modFilesTable.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(this, "Please select a mod in the table to toggle.", "No Mod Selected", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        toggleModAtViewRow(viewRow);
    }

    private void toggleModAtViewRow(int viewRow) {
        updateSafetyLockState();
        if (ModFileManager.isMinecraftRunning(currentSession, client)) {
            JOptionPane.showMessageDialog(this,
                    "Cannot toggle mods while Minecraft is running!\nPlease close Minecraft before modifying mods to prevent file corruption.",
                    "Safety Lock Active",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (viewRow < 0 || viewRow >= modFilesTable.getRowCount()) {
            return;
        }

        int modelRow = modFilesTable.convertRowIndexToModel(viewRow);
        String fileName = (String) modFilesTableModel.getValueAt(modelRow, 1);

        ModFileEntry targetMod = loadedModFiles.stream()
                .filter(m -> m.fileName().equals(fileName))
                .findFirst()
                .orElse(null);

        if (targetMod == null) {
            return;
        }

        ModToggleResult result = ModFileManager.toggleMod(targetMod, databaseManager, false);
        if (!result.success()) {
            JOptionPane.showMessageDialog(this, result.message(), "Toggle Failed", JOptionPane.ERROR_MESSAGE);
        } else {
            modActionStatusLabel.setText(result.message());
            refreshModFiles();
            for (int i = 0; i < modFilesTable.getRowCount(); i++) {
                if (result.updatedEntry().fileName().equals(modFilesTable.getValueAt(i, 1))) {
                    modFilesTable.setRowSelectionInterval(i, i);
                    break;
                }
            }
        }
    }

    private void setAllModsEnabled(boolean enable) {
        updateSafetyLockState();
        if (ModFileManager.isMinecraftRunning(currentSession, client)) {
            JOptionPane.showMessageDialog(this,
                    "Cannot modify mods while Minecraft is running!\nPlease close Minecraft before modifying mods to prevent file corruption.",
                    "Safety Lock Active",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        String action = enable ? "Enable All" : "Disable All (except Modlens)";
        int confirm = JOptionPane.showConfirmDialog(this,
                "Are you sure you want to " + action + " in:\n" + activeModsDirectory + "?",
                "Confirm Batch Action",
                JOptionPane.YES_NO_OPTION);

        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }

        BatchToggleResult result = ModFileManager.setAllEnabled(loadedModFiles, enable, databaseManager, false);
        modActionStatusLabel.setText(result.summaryMessage());
        refreshModFiles();
        JOptionPane.showMessageDialog(this, result.summaryMessage(), "Batch Mod Action", JOptionPane.INFORMATION_MESSAGE);
    }

    private void selectOrAddInstanceFolder(Path modsDir, String label) {
        if (instanceCombo == null || modsDir == null) return;
        Path normalized = modsDir.toAbsolutePath().normalize();
        databaseManager.saveAppSetting("selected_instance_mods_path", normalized.toString());
        databaseManager.saveAppSetting("selected_instance_name", label);

        for (int i = 0; i < instanceCombo.getItemCount(); i++) {
            DiscoveredInstance item = instanceCombo.getItemAt(i);
            if (item.modsDirectory().toAbsolutePath().normalize().equals(normalized)) {
                instanceCombo.setSelectedIndex(i);
                activeModsDirectory = normalized;
                return;
            }
        }
        DiscoveredInstance newInst = new DiscoveredInstance(label, normalized, "Running Session");
        instanceCombo.addItem(newInst);
        instanceCombo.setSelectedItem(newInst);
        activeModsDirectory = normalized;
    }

    private void startAutoListener() {
        autoListenerTimer = new Timer(750, e -> {
            updateSafetyLockState();
            if (client != null && client.isOpen()) {
                return;
            }
            if (userManuallyDisconnected) {
                return;
            }

            Optional<InstanceDiscovery.DiscoveredSession> sessionOpt = InstanceDiscovery.findActiveSession();
            if (sessionOpt.isPresent()) {
                InstanceDiscovery.DiscoveredSession session = sessionOpt.get();
                if (currentSession == null || !currentSession.sessionId().equals(session.sessionId())) {
                    this.currentSession = session;
                    connectButton.setEnabled(true);
                    connectButton.setText("Connect (PID " + currentSession.pid() + ")");
                    if (session.getModsDirectory() != null && Files.isDirectory(session.getModsDirectory())) {
                        selectOrAddInstanceFolder(session.getModsDirectory(), "Active Instance (" + session.loader() + ")");
                    }
                    connectToSession(session);
                }
            } else {
                if (statusBadge != null && (client == null || !client.isOpen())) {
                    statusBadge.setText("Waiting for game");
                    statusBadge.setBackground(new Color(45, 65, 95));
                }
            }
        });
        autoListenerTimer.start();
    }

    private JPanel createStartupTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Top Summary Metric Cards for Startup
        JPanel topCards = new JPanel(new GridLayout(1, 3, 10, 0));

        startupTotalDurationLabel = new JLabel("Waiting for boot...");
        startupTotalDurationLabel.setFont(new Font("Segoe UI", Font.BOLD, 18));
        startupTotalDurationLabel.setForeground(new Color(49, 94, 67));
        topCards.add(createCard("TOTAL STARTUP DURATION", startupTotalDurationLabel, "Time from process spawn to TitleScreen"));

        startupSlowestModLabel = new JLabel("Analyzing...");
        startupSlowestModLabel.setFont(new Font("Segoe UI", Font.BOLD, 14));
        startupSlowestModLabel.setForeground(new Color(135, 88, 12));
        topCards.add(createCard("SLOWEST STARTUP MOD", startupSlowestModLabel, "Highest boot CPU consumption"));

        startupPhaseStatusLabel = new JLabel("Listening...");
        startupPhaseStatusLabel.setFont(new Font("Segoe UI", Font.BOLD, 14));
        startupPhaseStatusLabel.setForeground(Color.DARK_GRAY);
        topCards.add(createCard("LATEST STARTUP STATE", startupPhaseStatusLabel, "Current loading phase"));

        panel.add(topCards, BorderLayout.NORTH);

        // Center Split: Top = Phase Waterfall Table, Bottom = Mod Startup Ranking Table
        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        splitPane.setDividerLocation(180);
        splitPane.setContinuousLayout(true);

        // Top: Phases Table
        JPanel phasesPanel = new JPanel(new BorderLayout(0, 5));
        JLabel phasesHeader = new JLabel("Startup Lifecycle Phase Breakdown");
        phasesHeader.setFont(new Font("Segoe UI", Font.BOLD, 12));
        phasesHeader.setForeground(new Color(49, 94, 67));
        phasesPanel.add(phasesHeader, BorderLayout.NORTH);

        startupPhasesTableModel = new DefaultTableModel(new String[]{"Phase", "Duration", "Share of Boot", "Description"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable phasesTable = new JTable(startupPhasesTableModel);
        phasesTable.setFillsViewportHeight(true);
        phasesTable.setRowHeight(24);
        phasesPanel.add(new JScrollPane(phasesTable), BorderLayout.CENTER);
        splitPane.setTopComponent(phasesPanel);

        // Bottom: Mod Ranking Table
        JPanel modsPanel = new JPanel(new BorderLayout(0, 5));
        JPanel modsHeaderBar = new JPanel(new BorderLayout(10, 0));
        JLabel modsHeader = new JLabel("Mod Startup CPU Consumption (Slowest Mods Ranked)");
        modsHeader.setFont(new Font("Segoe UI", Font.BOLD, 12));
        modsHeader.setForeground(new Color(49, 94, 67));

        JTextField modSearchField = new JTextField(15);
        modSearchField.putClientProperty("JTextField.placeholderText", "Search mods...");

        modsHeaderBar.add(modsHeader, BorderLayout.WEST);
        modsHeaderBar.add(modSearchField, BorderLayout.EAST);
        modsPanel.add(modsHeaderBar, BorderLayout.NORTH);

        startupModsTableModel = new DefaultTableModel(new String[]{"Rank", "Mod Display Name", "Mod ID", "Startup CPU Share", "CPU Samples", "Top Loading Routine"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable modsTable = new JTable(startupModsTableModel);
        modsTable.setFillsViewportHeight(true);
        modsTable.setRowHeight(24);
        startupModsSorter = new TableRowSorter<>(startupModsTableModel);
        modsTable.setRowSorter(startupModsSorter);

        modSearchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            private void filter() {
                String q = modSearchField.getText().trim();
                startupModsSorter.setRowFilter(q.isEmpty() ? null : RowFilter.regexFilter("(?i)" + q));
            }
        });

        modsPanel.add(new JScrollPane(modsTable), BorderLayout.CENTER);
        splitPane.setBottomComponent(modsPanel);

        panel.add(splitPane, BorderLayout.CENTER);
        return panel;
    }

    private void updateStartupUI(com.modlens.core.startup.StartupReport report) {
        if (report == null) return;

        double totalSec = report.totalBootDurationMs() / 1000.0;
        startupTotalDurationLabel.setText(String.format("%.1f seconds", totalSec));
        if (totalSec < 25.0) {
            startupTotalDurationLabel.setForeground(new Color(42, 101, 61));
        } else if (totalSec < 45.0) {
            startupTotalDurationLabel.setForeground(new Color(135, 88, 12));
        } else {
            startupTotalDurationLabel.setForeground(new Color(164, 55, 51));
        }

        Optional<com.modlens.core.startup.ModStartupContribution> slowest = report.getSlowestMod();
        if (slowest.isPresent()) {
            startupSlowestModLabel.setText(slowest.get().displayName() + " (" + String.format("%.1f%% CPU", slowest.get().cpuPercentOfBoot()) + ")");
        } else {
            startupSlowestModLabel.setText("No dominating mod detected");
        }
        startupPhaseStatusLabel.setText("Main Menu Ready");
        startupPhaseStatusLabel.setForeground(new Color(42, 101, 61));

        // Populate Phases Table
        startupPhasesTableModel.setRowCount(0);
        for (com.modlens.core.startup.StartupPhaseTiming p : report.phases()) {
            double pSec = p.durationMs() / 1000.0;
            double pct = report.totalBootDurationMs() > 0 ? (p.durationMs() / (double) report.totalBootDurationMs()) * 100.0 : 0.0;
            startupPhasesTableModel.addRow(new Object[]{
                    p.phase().getDisplayName(),
                    String.format("%.2f s", pSec),
                    String.format("%.1f%%", pct),
                    p.phase().getDescription()
            });
        }

        // Populate Mods Table
        startupModsTableModel.setRowCount(0);
        int rank = 1;
        for (com.modlens.core.startup.ModStartupContribution mod : report.modContributions()) {
            startupModsTableModel.addRow(new Object[]{
                    rank++,
                    mod.displayName(),
                    mod.modId(),
                    String.format("%.2f%%", mod.cpuPercentOfBoot()),
                    mod.cpuSampleCount(),
                    mod.topStartupMethod()
            });
        }
    }

    private JScrollPane timingTable(List<Double> samples) {
        var table = new JTable(new javax.swing.table.AbstractTableModel() {
            public int getRowCount() { return samples.size(); }
            public int getColumnCount() { return 2; }
            public String getColumnName(int col) { return col == 0 ? "Sample" : "Milliseconds"; }
            public Class<?> getColumnClass(int col) { return col == 0 ? Integer.class : Double.class; }
            public Object getValueAt(int row, int col) {
                if (col == 0) return row + 1;
                return samples.get(row);
            }
        });
        table.setAutoCreateRowSorter(true);
        return new JScrollPane(table);
    }

    private JPanel createBenchmarkTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Top Controls Panel
        JPanel controlsCard = new JPanel(new BorderLayout(10, 8));
        controlsCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(60, 65, 75)),
                new EmptyBorder(10, 12, 10, 12)
        ));
        controlsCard.setBackground(Color.WHITE);

        // Controls Grid: Scenario + Durations + Start/Cancel Buttons
        JPanel inputGrid = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 5));
        inputGrid.setOpaque(false);

        inputGrid.add(new JLabel("Scenario:"));
        scenarioCombo = new JComboBox<>(com.modlens.core.benchmark.BenchmarkScenario.values());
        scenarioCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof com.modlens.core.benchmark.BenchmarkScenario sc) {
                    setText(sc.getDisplayName());
                }
                return this;
            }
        });
        inputGrid.add(scenarioCombo);

        inputGrid.add(new JLabel("Warm-up:"));
        warmupField = new JTextField("5", 3);
        inputGrid.add(warmupField);
        inputGrid.add(new JLabel("sec"));

        inputGrid.add(new JLabel("Duration:"));
        durationField = new JTextField("30", 3);
        inputGrid.add(durationField);
        inputGrid.add(new JLabel("sec"));

        startBenchmarkButton = new JButton("Start Benchmark");
        startBenchmarkButton.setBackground(new Color(40, 140, 60));
        startBenchmarkButton.setForeground(Color.WHITE);
        startBenchmarkButton.addActionListener(e -> triggerStartBenchmark());
        inputGrid.add(startBenchmarkButton);

        cancelBenchmarkButton = new JButton("Cancel");
        cancelBenchmarkButton.setBackground(new Color(150, 45, 45));
        cancelBenchmarkButton.setForeground(Color.WHITE);
        cancelBenchmarkButton.setEnabled(false);
        cancelBenchmarkButton.addActionListener(e -> triggerCancelBenchmark());
        inputGrid.add(cancelBenchmarkButton);

        // Options Row: Pre-generation toggle & Custom Anchor inputs
        JPanel optionsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        optionsRow.setOpaque(false);

        pregenChunksCheck = new JCheckBox("Pre-generate corridor chunks during warm-up (Recommended for reusing worlds)", true);
        optionsRow.add(pregenChunksCheck);

        useCustomAnchorCheck = new JCheckBox("Fixed Anchor Coordinates (X, Y, Z):", false);
        optionsRow.add(useCustomAnchorCheck);

        anchorXField = new JTextField("0", 4);
        anchorYField = new JTextField("100", 3);
        anchorZField = new JTextField("0", 4);
        anchorXField.setEnabled(false);
        anchorYField.setEnabled(false);
        anchorZField.setEnabled(false);

        useCustomAnchorCheck.addActionListener(e -> {
            boolean enabled = useCustomAnchorCheck.isSelected();
            anchorXField.setEnabled(enabled);
            anchorYField.setEnabled(enabled);
            anchorZField.setEnabled(enabled);
        });

        optionsRow.add(anchorXField);
        optionsRow.add(anchorYField);
        optionsRow.add(anchorZField);

        JPanel controlsHeader = new JPanel(new GridLayout(2, 1, 0, 4));
        controlsHeader.setOpaque(false);
        controlsHeader.add(inputGrid);
        controlsHeader.add(optionsRow);

        controlsCard.add(controlsHeader, BorderLayout.NORTH);

        // Progress Section
        JPanel progressPanel = new JPanel(new BorderLayout(5, 5));
        progressPanel.setOpaque(false);
        benchmarkStatusLabel = new JLabel("Status: Idle — Select a scenario and click Start Benchmark");
        benchmarkStatusLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        benchmarkStatusLabel.setForeground(Color.DARK_GRAY);

        benchmarkProgressBar = new JProgressBar(0, 100);
        benchmarkProgressBar.setStringPainted(true);
        benchmarkProgressBar.setString("Ready");

        progressPanel.add(benchmarkStatusLabel, BorderLayout.NORTH);
        progressPanel.add(benchmarkProgressBar, BorderLayout.CENTER);
        controlsCard.add(progressPanel, BorderLayout.SOUTH);

        panel.add(controlsCard, BorderLayout.NORTH);

        // Center Split: Left = Benchmark History Table, Right = A/B Comparison Studio
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        splitPane.setDividerLocation(520);
        splitPane.setContinuousLayout(true);

        // Left Panel: Benchmark History
        JPanel historyPanel = new JPanel(new BorderLayout(0, 5));
        JLabel historyTitle = new JLabel("Benchmark History (Recorded Runs)");
        historyTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
        historyTitle.setForeground(new Color(49, 94, 67));
        historyPanel.add(historyTitle, BorderLayout.NORTH);

        benchmarkHistoryTableModel = new DefaultTableModel(new String[]{
                "ID", "Name", "Scenario", "Avg FPS", "1% Low", "Avg MSPT", "p95 MSPT", "p99 frame ms", ">50 ms", "TPS", "New chunks", "Existing chunks", "Chunk p95 ms"
        }, 0) {
            @Override
            public boolean isCellEditable(int row, int col) { return false; }
        };
        JTable historyTable = new JTable(benchmarkHistoryTableModel);
        historyTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        historyTable.setToolTipText("Double-click to inspect individual frame and tick timings");
        historyTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                int row = historyTable.rowAtPoint(event.getPoint());
                if (event.getClickCount() != 2 || row < 0) return;
                var result = recordedBenchmarks.get(historyTable.convertRowIndexToModel(row));
                var evidence = result.evidence();
                if (evidence == null) {
                    JOptionPane.showMessageDialog(historyTable, "Individual measurements unavailable in this legacy run.");
                    return;
                }
                var tabs = new JTabbedPane();
                tabs.addTab("Frames", timingTable(evidence.frameTimesMs()));
                tabs.addTab("Ticks", timingTable(evidence.tickTimesMs()));
                tabs.addTab("Chunk ready", timingTable(evidence.chunkReadyMs()));
                tabs.addTab("Server round trip", timingTable(evidence.serverRoundTripMs()));
                JOptionPane.showMessageDialog(historyTable, tabs, result.testName(), JOptionPane.PLAIN_MESSAGE);
            }
        });
        historyTable.setRowHeight(24);
        historyTable.setFillsViewportHeight(true);
        historyPanel.add(new JScrollPane(historyTable), BorderLayout.CENTER);

        splitPane.setLeftComponent(historyPanel);

        // Right Panel: A/B Comparison Studio
        JPanel compPanel = new JPanel(new BorderLayout(0, 8));
        compPanel.setBorder(new EmptyBorder(0, 8, 0, 0));

        JLabel compTitle = new JLabel("Compare runs");
        compTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
        compTitle.setForeground(new Color(49, 94, 67));

        JPanel compSelectors = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        compSelectors.add(new JLabel("Baseline"));
        compareBaselineCombo = new JComboBox<>();
        compSelectors.add(compareBaselineCombo);

        compSelectors.add(new JLabel("Candidate"));
        compareTargetCombo = new JComboBox<>();
        compSelectors.add(compareTargetCombo);

        JButton runCompareBtn = new JButton("Compare Runs");
        runCompareBtn.setBackground(new Color(45, 95, 160));
        runCompareBtn.setForeground(Color.WHITE);
        runCompareBtn.addActionListener(e -> executeComparison());
        compSelectors.add(runCompareBtn);

        JPanel compTop = new JPanel(new BorderLayout(0, 4));
        compTop.add(compTitle, BorderLayout.NORTH);
        compTop.add(compSelectors, BorderLayout.CENTER);
        compPanel.add(compTop, BorderLayout.NORTH);

        // Comparison Content: Verdict Banner + Comparison Metric Cards + Caveats
        JPanel compContent = new JPanel(new BorderLayout(0, 8));

        verdictLabel = new JLabel("Select two benchmark runs above and click 'Compare Runs'", SwingConstants.CENTER);
        verdictLabel.setFont(new Font("Segoe UI", Font.BOLD, 14));
        verdictLabel.setOpaque(true);
        verdictLabel.setBackground(Color.decode("#E3ECDF"));
        verdictLabel.setBorder(new EmptyBorder(8, 8, 8, 8));
        compContent.add(verdictLabel, BorderLayout.NORTH);

        JTable comparisonTable = new JTable(comparisonRows);
        comparisonTable.setRowHeight(32);
        compContent.add(new JScrollPane(comparisonTable), BorderLayout.CENTER);

        JPanel caveatsPanel = new JPanel(new BorderLayout(0, 4));
        JLabel caveatsHeader = new JLabel("Comparison notes");
        caveatsHeader.setFont(new Font("Segoe UI", Font.BOLD, 11));
        caveatsPanel.add(caveatsHeader, BorderLayout.NORTH);

        compCaveatsArea = new JTextArea("No comparison executed yet.");
        compCaveatsArea.setEditable(false);
        compCaveatsArea.setLineWrap(true);
        compCaveatsArea.setWrapStyleWord(true);
        compCaveatsArea.setBackground(Color.WHITE);
        compCaveatsArea.setForeground(Color.DARK_GRAY);
        compCaveatsArea.setBorder(new EmptyBorder(6, 6, 6, 6));
        caveatsPanel.add(new JScrollPane(compCaveatsArea), BorderLayout.CENTER);

        compContent.add(caveatsPanel, BorderLayout.SOUTH);
        compPanel.add(compContent, BorderLayout.CENTER);

        splitPane.setRightComponent(compPanel);

        panel.add(splitPane, BorderLayout.CENTER);
        return panel;
    }

    private void triggerExportReport() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Export Modlens Performance Report");
        String defaultName = "modlens-report-" + System.currentTimeMillis() + ".html";
        chooser.setSelectedFile(new java.io.File(defaultName));

        javax.swing.filechooser.FileNameExtensionFilter htmlFilter =
                new javax.swing.filechooser.FileNameExtensionFilter("HTML Report (*.html)", "html");
        javax.swing.filechooser.FileNameExtensionFilter mdFilter =
                new javax.swing.filechooser.FileNameExtensionFilter("Markdown Report (*.md)", "md");
        chooser.addChoosableFileFilter(htmlFilter);
        chooser.addChoosableFileFilter(mdFilter);
        chooser.setFileFilter(htmlFilter);

        int result = chooser.showSaveDialog(this);
        if (result != JFileChooser.APPROVE_OPTION) {
            return;
        }

        java.io.File selectedFile = chooser.getSelectedFile();
        boolean isMarkdown = selectedFile.getName().toLowerCase().endsWith(".md") ||
                chooser.getFileFilter() == mdFilter;

        if (isMarkdown && !selectedFile.getName().toLowerCase().endsWith(".md")) {
            selectedFile = new java.io.File(selectedFile.getAbsolutePath() + ".md");
        } else if (!isMarkdown && !selectedFile.getName().toLowerCase().endsWith(".html")) {
            selectedFile = new java.io.File(selectedFile.getAbsolutePath() + ".html");
        }

        List<MetricSample> samplesSnapshot;
        synchronized (accumulatedTelemetry) {
            samplesSnapshot = new ArrayList<>(accumulatedTelemetry);
        }
        TelemetryWindowSummary summary = TelemetryWindowSummary.fromSamples(samplesSnapshot);

        com.modlens.desktop.export.SessionReportData reportData = new com.modlens.desktop.export.SessionReportData(
                currentEnvironment,
                summary,
                latestStartupReport,
                latestProfilingReport,
                new ArrayList<>(allFindings),
                new ArrayList<>(recordedBenchmarks),
                System.currentTimeMillis()
        );

        try {
            if (isMarkdown) {
                com.modlens.desktop.export.ReportExporter.exportToMarkdown(reportData, selectedFile.toPath());
            } else {
                com.modlens.desktop.export.ReportExporter.exportToHtml(reportData, selectedFile.toPath());
            }
            JOptionPane.showMessageDialog(this,
                    "Report successfully exported to:\n" + selectedFile.getAbsolutePath(),
                    "Export Successful",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                    "Failed to export report:\n" + ex.getMessage(),
                    "Export Error",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void triggerStartBenchmark() {
        if (client == null || !client.isOpen()) {
            JOptionPane.showMessageDialog(this, "Minecraft is not connected. Launch Minecraft first.", "Not Connected", JOptionPane.WARNING_MESSAGE);
            return;
        }
        com.modlens.core.benchmark.BenchmarkScenario scenario = (com.modlens.core.benchmark.BenchmarkScenario) scenarioCombo.getSelectedItem();
        int warmup = 5;
        int duration = 30;
        try {
            warmup = Integer.parseInt(warmupField.getText().trim());
            duration = Integer.parseInt(durationField.getText().trim());
        } catch (NumberFormatException ignored) {}

        Double customX = null;
        Double customY = null;
        Double customZ = null;
        if (useCustomAnchorCheck != null && useCustomAnchorCheck.isSelected()) {
            try {
                customX = Double.parseDouble(anchorXField.getText().trim());
                customY = Double.parseDouble(anchorYField.getText().trim());
                customZ = Double.parseDouble(anchorZField.getText().trim());
            } catch (NumberFormatException ignored) {}
        }

        boolean pregen = pregenChunksCheck != null && pregenChunksCheck.isSelected();

        com.modlens.core.benchmark.BenchmarkConfig config = new com.modlens.core.benchmark.BenchmarkConfig(
                null,
                scenario.getDisplayName(),
                scenario,
                warmup,
                duration,
                350.0,
                pregen,
                customX,
                customY,
                customZ,
                0.0f,
                0.0f
        );

        client.startBenchmark(config);
        startBenchmarkButton.setEnabled(false);
        cancelBenchmarkButton.setEnabled(true);
        benchmarkStatusLabel.setText("Starting benchmark...");
        benchmarkProgressBar.setValue(0);
        benchmarkProgressBar.setString("Initializing...");
    }

    private void triggerCancelBenchmark() {
        if (client != null && client.isOpen()) {
            client.cancelBenchmark();
        }
        startBenchmarkButton.setEnabled(true);
        cancelBenchmarkButton.setEnabled(false);
        benchmarkStatusLabel.setText("Status: Cancelled");
        benchmarkProgressBar.setString("Cancelled");
    }

    private void updateBenchmarkProgress(com.modlens.core.benchmark.BenchmarkProgressPayload progress) {
        if (progress == null) return;
        benchmarkProgressBar.setValue((int) progress.progressPercentage());

        if (progress.state() == com.modlens.core.benchmark.BenchmarkProgressPayload.BenchmarkState.WARMING_UP) {
            benchmarkStatusLabel.setText(String.format("Status: Warming Up JIT & Caches (%d / %ds) | Current FPS: %.0f | MSPT: %.1f ms",
                    progress.elapsedSec(), progress.totalSec(), progress.currentFps(), progress.currentMspt()));
            benchmarkProgressBar.setString(String.format("Warming Up (%d%%)", (int) progress.progressPercentage()));
            startBenchmarkButton.setEnabled(false);
            cancelBenchmarkButton.setEnabled(true);
        } else if (progress.state() == com.modlens.core.benchmark.BenchmarkProgressPayload.BenchmarkState.MEASURING) {
            benchmarkStatusLabel.setText(String.format("Status: Measuring Benchmark (%d / %ds) | Current FPS: %.0f | MSPT: %.1f ms",
                    progress.elapsedSec(), progress.totalSec(), progress.currentFps(), progress.currentMspt()));
            benchmarkProgressBar.setString(String.format("Measuring (%d%%)", (int) progress.progressPercentage()));
            startBenchmarkButton.setEnabled(false);
            cancelBenchmarkButton.setEnabled(true);
        } else if (progress.state() == com.modlens.core.benchmark.BenchmarkProgressPayload.BenchmarkState.COMPLETED) {
            benchmarkStatusLabel.setText("Status: Benchmark Completed! Results added to history.");
            benchmarkProgressBar.setValue(100);
            benchmarkProgressBar.setString("Completed (100%)");
            startBenchmarkButton.setEnabled(true);
            cancelBenchmarkButton.setEnabled(false);
        } else if (progress.state() == com.modlens.core.benchmark.BenchmarkProgressPayload.BenchmarkState.CANCELLED) {
            benchmarkStatusLabel.setText("Status: Benchmark Cancelled");
            benchmarkProgressBar.setString("Cancelled");
            startBenchmarkButton.setEnabled(true);
            cancelBenchmarkButton.setEnabled(false);
        }
    }

    private void addBenchmarkResult(com.modlens.core.benchmark.BenchmarkResult result) {
        addBenchmarkResult(result, true);
    }

    private void addBenchmarkResult(com.modlens.core.benchmark.BenchmarkResult result, boolean saveToDb) {
        if (result == null || recordedBenchmarks.stream().anyMatch(run -> run.benchmarkId().equals(result.benchmarkId()))) return;
        recordedBenchmarks.add(result);

        if (saveToDb) {
            String sid = currentSession != null ? currentSession.sessionId() : "offline";
            databaseManager.saveBenchmarkRun(sid, result);
        }

        benchmarkHistoryTableModel.addRow(new Object[]{
                result.benchmarkId(),
                result.testName() + (result.evidence() == null ? " (legacy)" : ""),
                result.scenario().name(),
                result.avgFps() > 0 ? String.format("%.1f", result.avgFps()) : "N/A",
                result.p1LowFps() > 0 ? String.format("%.1f", result.p1LowFps()) : "N/A",
                result.avgMspt() > 0 ? String.format("%.1f ms", result.avgMspt()) : "N/A",
                result.serverTickCount() == 0 && result.evidence() != null ? "N/A" : String.format("%.1f ms", result.p95Mspt()),
                result.evidence() == null || result.renderFrameCount() < 100 ? "N/A" : String.format("%.2f", result.evidence().p99FrameMs()),
                result.evidence() == null || result.renderFrameCount() == 0 ? "N/A" : result.evidence().framesOver50Ms(),
                result.evidence() == null || result.serverTickCount() == 0 ? "N/A" : String.format("%.2f", result.evidence().achievedTps()),
                result.evidence() == null || result.serverTickCount() == 0 ? "N/A" : result.generatedChunks(),
                result.evidence() == null || result.serverTickCount() == 0 ? "N/A" : result.loadedChunks(),
                result.evidence() == null || result.evidence().chunkReadyMs().isEmpty() ? "N/A" : String.format("%.1f", result.evidence().chunkP95Ms())
        });

        String itemLabel = String.format("#%s: %s (%.0f FPS)", result.benchmarkId(), result.testName(), result.avgFps());
        compareBaselineCombo.addItem(itemLabel);
        compareTargetCombo.addItem(itemLabel);

        // Switch to the Benchmarks tab for live completed benchmarks
        if (saveToDb) {
            showPage("Benchmarks");
        }

        // Auto-select baseline and target if at least 2 runs exist
        if (recordedBenchmarks.size() >= 2) {
            compareBaselineCombo.setSelectedIndex(recordedBenchmarks.size() - 2);
            compareTargetCombo.setSelectedIndex(recordedBenchmarks.size() - 1);
            executeComparison();
        }
    }

    private void executeComparison() {
        int idxA = compareBaselineCombo.getSelectedIndex();
        int idxB = compareTargetCombo.getSelectedIndex();
        if (idxA < 0 || idxB < 0 || idxA >= recordedBenchmarks.size() || idxB >= recordedBenchmarks.size()) {
            return;
        }

        com.modlens.core.benchmark.BenchmarkResult runA = recordedBenchmarks.get(idxA);
        com.modlens.core.benchmark.BenchmarkResult runB = recordedBenchmarks.get(idxB);

        com.modlens.core.benchmark.BenchmarkComparison comp = com.modlens.core.benchmark.BenchmarkComparison.compare(runA, runB);

        // Update Verdict
        verdictLabel.setText(comp.verdict().getLabel());
        if (comp.verdict().isPositive()) {
            verdictLabel.setBackground(new Color(25, 90, 40));
            verdictLabel.setForeground(Color.WHITE);
        } else if (comp.verdict() == com.modlens.core.benchmark.BenchmarkComparison.ComparisonVerdict.NEGLIGIBLE_CHANGE) {
            verdictLabel.setBackground(new Color(60, 65, 75));
            verdictLabel.setForeground(Color.LIGHT_GRAY);
        } else {
            verdictLabel.setBackground(new Color(130, 35, 35));
            verdictLabel.setForeground(Color.WHITE);
        }

        comparisonRows.setRowCount(0);
        compareMetric("Average FPS", runA.avgFps(), runB.avgFps(), "fps");
        compareMetric("1% low", runA.p1LowFps(), runB.p1LowFps(), "fps");
        compareMetric("Average tick", runA.avgMspt(), runB.avgMspt(), "ms");
        compareMetric("p95 tick", runA.p95Mspt(), runB.p95Mspt(), "ms");
        // Caveats
        if (comp.caveats().isEmpty()) {
            compCaveatsArea.setText("Recorded settings match. Repeat paired trials to estimate normal variation.");
            compCaveatsArea.setForeground(new Color(42, 101, 61));
        } else {
            StringBuilder sb = new StringBuilder();
            for (String c : comp.caveats()) {
                sb.append("• ").append(c).append("\n");
            }
            compCaveatsArea.setText(sb.toString().trim());
            compCaveatsArea.setForeground(new Color(135, 88, 12));
        }
    }

    private void compareMetric(String name, double baseline, double candidate, String unit) {
        comparisonRows.addRow(new Object[]{name,
                baseline > 0 ? String.format("%.1f %s", baseline, unit) : "—",
                candidate > 0 ? String.format("%.1f %s", candidate, unit) : "—",
                baseline > 0 && candidate > 0 ? String.format("%+.1f%%", 100 * (candidate - baseline) / baseline) : "—"});
    }

    private JPanel createProfilerTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Top Control Bar
        JPanel controlBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        controlBar.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(new Color(209, 216, 208), 1, true),
                new EmptyBorder(6, 10, 6, 10)
        ));

        controlBar.add(new JLabel("Session Name:"));
        profilingNameField = new JTextField("Performance Benchmark", 14);
        controlBar.add(profilingNameField);

        controlBar.add(new JLabel("Sample Rate:"));
        samplingRateCombo = new JComboBox<>(new String[]{"20 ms (Balanced)", "10 ms (High Precision)", "50 ms (Low Overhead)"});
        controlBar.add(samplingRateCombo);

        startProfilingBtn = new JButton("Start Profiling");
        startProfilingBtn.setEnabled(false);
        startProfilingBtn.setForeground(new Color(42, 101, 61));
        startProfilingBtn.addActionListener(e -> startProfiling());
        controlBar.add(startProfilingBtn);

        stopProfilingBtn = new JButton("Stop & Generate Report");
        stopProfilingBtn.setEnabled(false);
        stopProfilingBtn.setForeground(new Color(240, 90, 90));
        stopProfilingBtn.addActionListener(e -> stopProfiling());
        controlBar.add(stopProfilingBtn);
        JButton inspect = new JButton("Inspect sampled stacks");
        inspect.addActionListener(event -> {
            var report = latestProfilingReport;
            if (report == null) return;
            var model = new DefaultTableModel(new String[]{"Epoch second", "Thread", "Executing owner", "Nearest mod on stack", "Samples"}, 0);
            for (var bucket : report.stacks()) {
                model.addRow(new Object[]{bucket.epochSecond(), bucket.thread(), bucket.leafOwner(), bucket.nearestMod(), bucket.samples()});
            }
            var table = new JTable(model);
            table.setAutoCreateRowSorter(true);
            var search = new JTextField();
            search.putClientProperty("JTextField.placeholderText", "Thread, epoch second or mod ID (press Enter)");
            search.addActionListener(e -> ((TableRowSorter<?>) table.getRowSorter()).setRowFilter(
                    RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(search.getText().trim()))));
            var view = new JPanel(new BorderLayout());
            view.add(search, BorderLayout.NORTH);
            view.add(new JScrollPane(table), BorderLayout.CENTER);
            JOptionPane.showMessageDialog(this, view, "CPU execution samples", JOptionPane.PLAIN_MESSAGE);
        });
        controlBar.add(inspect);

        profilingStatusBadge = new JLabel("  IDLE  ");
        profilingStatusBadge.setOpaque(true);
        profilingStatusBadge.setBackground(new Color(70, 73, 75));
        profilingStatusBadge.setForeground(Color.LIGHT_GRAY);
        profilingStatusBadge.setBorder(new EmptyBorder(3, 8, 3, 8));
        controlBar.add(profilingStatusBadge);

        panel.add(controlBar, BorderLayout.NORTH);

        // Center content: Summary Cards + Hotspots Table
        JPanel center = new JPanel(new BorderLayout(0, 10));

        JPanel summaryGrid = new JPanel(new GridLayout(1, 3, 10, 0));
        profilerTotalSamplesLabel = new JLabel("0 samples (0 ms)", SwingConstants.CENTER);
        summaryGrid.add(createCard("CPU SAMPLES GATHERED", profilerTotalSamplesLabel, "Execution Frames"));

        profilerModBreakdownLabel = new JLabel("No profiling data", SwingConstants.CENTER);
        summaryGrid.add(createCard("MOD CPU ATTRIBUTION", profilerModBreakdownLabel, "Relative Share"));

        profilerGcLabel = new JLabel("0 pauses (0.0 ms)", SwingConstants.CENTER);
        summaryGrid.add(createCard("GC PAUSE IMPACT", profilerGcLabel, "Stop-the-World Time"));

        center.add(summaryGrid, BorderLayout.NORTH);

        // Hotspots Table
        JPanel tableContainer = new JPanel(new BorderLayout(5, 5));
        JPanel filterPanel = new JPanel(new BorderLayout(5, 0));
        JTextField hotspotFilter = new JTextField();
        hotspotFilter.putClientProperty("JTextField.placeholderText", "Filter hotspots by method or mod ID...");
        filterPanel.add(new JLabel("Top Execution Hotspots:"), BorderLayout.WEST);
        filterPanel.add(hotspotFilter, BorderLayout.CENTER);
        tableContainer.add(filterPanel, BorderLayout.NORTH);

        hotspotsTableModel = new DefaultTableModel(new String[]{
                "#", "Method", "Class Name", "Samples", "% CPU samples", "Attributed Mod", "Category"
        }, 0);
        JTable hotspotsTable = new JTable(hotspotsTableModel);
        hotspotsSorter = new TableRowSorter<>(hotspotsTableModel);
        hotspotsTable.setRowSorter(hotspotsSorter);

        hotspotFilter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { filter(); }
            private void filter() {
                String text = hotspotFilter.getText().trim();
                hotspotsSorter.setRowFilter(text.isEmpty() ? null : RowFilter.regexFilter("(?i)" + text));
            }
        });

        JButton testOwner = new JButton("Test selected mod");
        testOwner.addActionListener(event -> {
            int viewRow = hotspotsTable.getSelectedRow();
            if (viewRow < 0) return;
            int row = hotspotsTable.convertRowIndexToModel(viewRow);
            if (!"Mod".equals(hotspotsTableModel.getValueAt(row, 6))) return;
            experiments.selectMod(hotspotsTableModel.getValueAt(row, 5).toString());
            showPage("Experiments");
        });
        filterPanel.add(testOwner, BorderLayout.EAST);
        tableContainer.add(new JScrollPane(hotspotsTable), BorderLayout.CENTER);
        center.add(tableContainer, BorderLayout.CENTER);

        panel.add(center, BorderLayout.CENTER);
        return panel;
    }

    private void startProfiling() {
        if (client == null || !client.isAuthenticated()) return;

        String name = profilingNameField.getText().trim();
        int rateMs = 20;
        int selectedIndex = samplingRateCombo.getSelectedIndex();
        if (selectedIndex == 0) rateMs = 20;
        else if (selectedIndex == 1) rateMs = 10;
        else if (selectedIndex == 2) rateMs = 50;

        client.startRecording(name.isEmpty() ? "Profiling Session" : name, rateMs);
    }

    private void stopProfiling() {
        if (client == null || !client.isAuthenticated()) return;
        client.stopRecording();
        stopProfilingBtn.setEnabled(false);
        profilingStatusBadge.setText("  ANALYZING REPORT...  ");
        profilingStatusBadge.setBackground(new Color(180, 120, 20));
    }

    public void autoDiscoverAndConnect() {
        autoDiscoverAndConnect(true);
    }

    public void autoDiscoverAndConnect(boolean promptIfNotFound) {
        userManuallyDisconnected = false;
        Optional<InstanceDiscovery.DiscoveredSession> sessionOpt = InstanceDiscovery.findActiveSession();
        if (sessionOpt.isPresent()) {
            this.currentSession = sessionOpt.get();
            connectButton.setEnabled(true);
            connectButton.setText("Connect (PID " + currentSession.pid() + ")");
            statusBadge.setText("Ready to connect");
            statusBadge.setBackground(new Color(30, 100, 160));

            if (currentSession.getModsDirectory() != null && Files.isDirectory(currentSession.getModsDirectory())) {
                selectOrAddInstanceFolder(currentSession.getModsDirectory(), "Active Instance (" + currentSession.loader() + ")");
            }

            // Connect immediately
            connectToSession(currentSession);
        } else if (promptIfNotFound) {
            int choice = JOptionPane.showOptionDialog(this,
                    "No active Modlens Minecraft session was found automatically.\n" +
                            "Ensure Minecraft 1.21.1 is running with the Modlens mod loaded.\n\n" +
                            "Would you like to manually browse for your instance folder or modlens-session.json?",
                    "Instance Discovery",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    new String[]{"Browse...", "Cancel"},
                    "Browse...");

            if (choice == 0) {
                JFileChooser chooser = new JFileChooser();
                chooser.setDialogTitle("Select Minecraft Instance Folder or modlens-session.json");
                chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
                if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                    java.io.File selected = chooser.getSelectedFile();
                    Optional<InstanceDiscovery.DiscoveredSession> manualOpt = InstanceDiscovery.readActiveSession(selected.toPath());
                    if (manualOpt.isPresent()) {
                        this.currentSession = manualOpt.get();
                        connectButton.setEnabled(true);
                        connectButton.setText("Connect (PID " + currentSession.pid() + ")");
                        if (currentSession.getModsDirectory() != null && Files.isDirectory(currentSession.getModsDirectory())) {
                            selectOrAddInstanceFolder(currentSession.getModsDirectory(), "Manual Instance (" + currentSession.loader() + ")");
                        }
                        connectToSession(currentSession);
                    } else {
                        JOptionPane.showMessageDialog(this,
                                "No running Modlens session found in:\n" + selected.getAbsolutePath()
                                        + "\nStart Minecraft with Modlens loaded and try again.",
                                "Discovery Failed", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }
        }
    }

    private void toggleConnection() {
        if (client != null && client.isOpen()) {
            userManuallyDisconnected = true;
            client.close();
        } else if (currentSession != null) {
            userManuallyDisconnected = false;
            connectToSession(currentSession);
        }
    }

    private void connectToSession(InstanceDiscovery.DiscoveredSession session) {
        try {
            if (client != null && !client.isClosed()) {
                client.close();
            }
            URI uri = new URI("ws://127.0.0.1:" + session.port());
            statusBadge.setText("Connecting…");
            statusBadge.setBackground(new Color(180, 120, 20));

            this.client = new ModlensClient(uri, session.authToken(), this);
            this.client.connect();
        } catch (Exception e) {
            onError(e);
        }
    }

    // --- ModlensClientListener Callbacks (Thread-Safe to EDT) ---

    @Override
    public void onConnected() {
        SwingUtilities.invokeLater(() -> {
            statusBadge.setText("Authenticating…");
            statusBadge.setBackground(new Color(180, 120, 20));
            updateSafetyLockState();
        });
    }

    @Override
    public void onHandshakeAuthenticated(EnvironmentInfo env) {
        this.currentEnvironment = env;
        if (currentSession != null) {
            databaseManager.saveOrUpdateSession(
                    currentSession.sessionId(),
                    currentSession.startedAtEpochMs(),
                    env.minecraftVersion(),
                    env.loaderName() + " " + env.loaderVersion(),
                    env.installedMods().size(),
                    -1.0,
                    -1.0,
                    latestStartupReport != null ? latestStartupReport.totalBootDurationMs() : -1L
            );
        }
        SwingUtilities.invokeLater(() -> {
            loadHistoricalSessions();
            statusBadge.setText("Connected · " + env.minecraftVersion());
            statusBadge.setBackground(new Color(40, 140, 60));
            connectButton.setText("Disconnect");
            connectButton.setEnabled(true);
            startProfilingBtn.setEnabled(true);
            runDiagnosticsBtn.setEnabled(true);
            currentMods = env.installedMods();

            // Populate Mods Tab
            modsTableModel.setRowCount(0);
            for (ModInfo mod : env.installedMods()) {
                modsTableModel.addRow(new Object[]{mod.modId(), mod.displayName(), mod.version()});
            }
            modCountLabel.setText(env.installedMods().size() + " mods detected in session");

            if (currentSession != null && currentSession.getModsDirectory() != null) {
                Path sessionMods = currentSession.getModsDirectory();
                if (Files.isDirectory(sessionMods)) {
                    selectOrAddInstanceFolder(sessionMods, "Active Instance (" + env.loaderName() + ")");
                }
            }
            updateSafetyLockState();
            refreshModFiles();

            // Populate Session Details Tab
            StringBuilder sb = new StringBuilder();
            sb.append("Minecraft Version : ").append(env.minecraftVersion()).append("\n");
            sb.append("Mod Loader        : ").append(env.loaderName()).append(" ").append(env.loaderVersion()).append("\n");
            sb.append("Modlens Version   : ").append(env.modVersion()).append("\n");
            sb.append("Java Runtime      : ").append(env.javaVersion()).append("\n");
            sb.append("Host OS           : ").append(env.osName()).append("\n");
            if (currentSession != null) {
                sb.append("Process PID       : ").append(currentSession.pid()).append("\n");
                sb.append("Local Port        : ").append(currentSession.port()).append("\n");
                sb.append("Session ID        : ").append(currentSession.sessionId()).append("\n");
            }
            sessionDetailsArea.setText(sb.toString());
        });
    }

    @Override
    public void onRecordingStatusChanged(RecordingStatusPayload status) {
        SwingUtilities.invokeLater(() -> {
            if (status.isRecording()) {
                startProfilingBtn.setEnabled(false);
                stopProfilingBtn.setEnabled(true);
                profilingStatusBadge.setBackground(new Color(220, 50, 50));
                profilingStatusBadge.setText("  RECORDING ACTIVE  ");

                if (recordingTimer == null) {
                    recordingStartTime = System.currentTimeMillis();
                    recordingTimer = new Timer(500, e -> {
                        long elapsedSec = (System.currentTimeMillis() - recordingStartTime) / 1000;
                        profilingStatusBadge.setText(String.format("  RECORDING (%02d:%02d)  ", elapsedSec / 60, elapsedSec % 60));
                    });
                    recordingTimer.start();
                }
            } else {
                if (recordingTimer != null) {
                    recordingTimer.stop();
                    recordingTimer = null;
                }
                startProfilingBtn.setEnabled(client != null && client.isAuthenticated());
                stopProfilingBtn.setEnabled(false);
                profilingStatusBadge.setBackground(new Color(70, 73, 75));
                profilingStatusBadge.setText("  IDLE  ");
            }
        });
    }

    @Override
    public void onProfilingReportReceived(ProfilingReport report) {
        SwingUtilities.invokeLater(() -> {
            profilerTotalSamplesLabel.setText(String.format("%,d samples (%.1f s)",
                    report.totalExecutionSamples(), report.durationMs() / 1000.0));

            // Mod breakdown summary
            StringBuilder mb = new StringBuilder();
            long total = report.totalExecutionSamples();
            report.samplesByMod().entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                    .limit(3)
                    .forEach(e -> {
                        double pct = total > 0 ? (e.getValue() * 100.0) / total : 0;
                        if (!mb.isEmpty()) mb.append(" | ");
                        mb.append(e.getKey()).append(": ").append(String.format("%.1f%%", pct));
                    });
            profilerModBreakdownLabel.setText(mb.isEmpty() ? "None recorded" : mb.toString());

            // GC Pause summary
            profilerGcLabel.setText(String.format("%d pauses (%.1f ms total)",
                    report.gcPauses().size(), report.totalGcPauseMs()));

            // Populate Hotspots Table
            hotspotsTableModel.setRowCount(0);
            int rank = 1;
            for (ExecutionHotspot hotspot : report.topHotspots()) {
                hotspotsTableModel.addRow(new Object[]{
                        rank++,
                        hotspot.method().methodName() + "()",
                        hotspot.method().className(),
                        hotspot.sampleCount(),
                        String.format("%.2f%%", hotspot.percentOfTotal()),
                        hotspot.attributedModId(),
                        hotspot.isModCode() ? "Mod" : "Engine"
                });
            }

            // Switch to the profiler tab so the user sees results immediately
            showPage("CPU profiler");

            // Update diagnostics with the new profiling report
            latestProfilingReport = report;
            runDiagnostics();
        });
    }

    @Override
    public void onStartupReportReceived(com.modlens.core.startup.StartupReport report) {
        this.latestStartupReport = report;
        if (currentSession != null && currentEnvironment != null) {
            databaseManager.saveOrUpdateSession(
                    currentSession.sessionId(),
                    currentSession.startedAtEpochMs(),
                    currentEnvironment.minecraftVersion(),
                    currentEnvironment.loaderName() + " " + currentEnvironment.loaderVersion(),
                    currentEnvironment.installedMods().size(),
                    -1.0,
                    -1.0,
                    report.totalBootDurationMs()
            );
        }
        SwingUtilities.invokeLater(() -> {
            loadHistoricalSessions();
            updateStartupUI(report);
            runDiagnostics();
        });
    }

    @Override
    public void onBenchmarkProgress(com.modlens.core.benchmark.BenchmarkProgressPayload progress) {
        SwingUtilities.invokeLater(() -> updateBenchmarkProgress(progress));
    }

    @Override
    public void onBenchmarkResult(com.modlens.core.benchmark.BenchmarkResult result) {
        SwingUtilities.invokeLater(() -> addBenchmarkResult(result));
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
        if (now - lastDbSessionUpdate > 10_000 && currentSession != null && currentEnvironment != null) {
            lastDbSessionUpdate = now;
            List<MetricSample> snapshot;
            synchronized (accumulatedTelemetry) {
                snapshot = new ArrayList<>(accumulatedTelemetry);
            }
            TelemetryWindowSummary summary = TelemetryWindowSummary.fromSamples(snapshot);
            databaseManager.saveOrUpdateSession(
                    currentSession.sessionId(),
                    currentSession.startedAtEpochMs(),
                    currentEnvironment.minecraftVersion(),
                    currentEnvironment.loaderName() + " " + currentEnvironment.loaderVersion(),
                    currentEnvironment.installedMods().size(),
                    summary.avgFps(),
                    summary.avgMspt(),
                    latestStartupReport != null ? latestStartupReport.totalBootDurationMs() : -1L
            );
        }

        SwingUtilities.invokeLater(() -> {
            String timeStr = timeFormat.format(new Date(batch.batchTimestampEpochMs()));

            // Update top cards with latest metrics from this batch
            for (MetricSample sample : batch.samples()) {
                if (sample.type() == MetricType.TICK_TIME_MS) {
                    double mspt = sample.value();
                    msptValueLabel.setText(String.format("%.1f ms", mspt));
                    if (mspt < 35.0) msptValueLabel.setForeground(new Color(42, 101, 61));
                    else if (mspt < 50.0) msptValueLabel.setForeground(new Color(135, 88, 12));
                    else msptValueLabel.setForeground(new Color(164, 55, 51));

                    double tps = Math.min(20.0, 1000.0 / Math.max(50.0, mspt));
                    tpsValueLabel.setText(String.format("%.1f / 20.0", tps));
                } else if (sample.type() == MetricType.FPS) {
                    fpsValueLabel.setText((int) sample.value() + " FPS");
                } else if (sample.type() == MetricType.HEAP_USED_BYTES) {
                    long usedMb = (long) (sample.value() / (1024 * 1024));
                    heapValueLabel.setText(usedMb + " MB used");
                } else if (sample.type() == MetricType.HEAP_MAX_BYTES) {
                    long maxMb = (long) (sample.value() / (1024 * 1024));
                    heapBar.setMaximum((int) maxMb);
                } else if (sample.type() == MetricType.LOADED_CHUNKS) {
                    worldValueLabel.setText("Chunks: " + (int) sample.value());
                } else if (sample.type() == MetricType.CHUNK_PENDING_TASKS) {
                    int tasks = (int) sample.value();
                    if (tasks > 0) {
                        worldValueLabel.setText("Tasks: " + tasks + " | " + worldValueLabel.getText());
                    }
                }
            }

            // Insert into stream table with NEWEST samples at the very top (row 0)
            if (pauseStreamToggle == null || !pauseStreamToggle.isSelected()) {
                java.util.List<MetricSample> samples = batch.samples();
                for (int i = samples.size() - 1; i >= 0; i--) {
                    MetricSample sample = samples.get(i);
                    if (telemetryTableModel.getRowCount() >= 1000) {
                        telemetryTableModel.removeRow(telemetryTableModel.getRowCount() - 1); // remove oldest from bottom
                    }
                    telemetryTableModel.insertRow(0, new Object[]{
                            timeStr,
                            sample.type().getDisplayName(),
                            sample.value(),
                            sample.type().getUnit()
                    });
                }
                if (telemetryRowCountLabel != null) {
                    telemetryRowCountLabel.setText(telemetryTableModel.getRowCount() + " samples");
                }
            }
        });
    }

    @Override
    public void onDisconnected(int code, String reason, boolean remote) {
        SwingUtilities.invokeLater(() -> {
            statusBadge.setText("Disconnected");
            statusBadge.setBackground(new Color(70, 73, 75));
            connectButton.setText(currentSession != null ? "Connect" : "Disconnected");
            startProfilingBtn.setEnabled(false);
            stopProfilingBtn.setEnabled(false);
            if (runDiagnosticsBtn != null) {
                runDiagnosticsBtn.setEnabled(false);
            }
            updateSafetyLockState();
        });
    }

    @Override
    public void onError(Throwable throwable) {
        SwingUtilities.invokeLater(() -> {
            statusBadge.setText("Connection error");
            statusBadge.setBackground(new Color(180, 40, 40));
        });
    }
}
