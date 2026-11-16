package com.modlens.desktop.ui;

import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import com.modlens.core.model.ModInfo;
import com.modlens.core.model.TelemetryBatch;
import com.modlens.core.profiler.model.ExecutionHotspot;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.protocol.RecordingStatusPayload;
import com.modlens.desktop.client.ModlensClient;
import com.modlens.desktop.client.ModlensClientListener;
import com.modlens.desktop.discovery.InstanceDiscovery;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.net.URI;
import java.text.SimpleDateFormat;
import java.util.Date;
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
    private JTabbedPane mainTabs;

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

    public DashboardWindow() {
        super("Modlens — Performance & Diagnostic Studio");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1180, 800);
        setMinimumSize(new Dimension(950, 680));
        setLocationRelativeTo(null);

        initUI();
    }

    private void initUI() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(12, 12, 12, 12));

        root.add(createHeaderPanel(), BorderLayout.NORTH);

        JPanel centerPanel = new JPanel(new BorderLayout(10, 10));
        centerPanel.add(createMetricCardsPanel(), BorderLayout.NORTH);
        centerPanel.add(createTabsPanel(), BorderLayout.CENTER);
        root.add(centerPanel, BorderLayout.CENTER);

        setContentPane(root);
    }

    private JPanel createHeaderPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(new Color(60, 63, 65), 1, true),
                new EmptyBorder(10, 15, 10, 15)
        ));

        // Left title & subtitle
        JPanel titlePanel = new JPanel(new GridLayout(2, 1, 0, 2));
        JLabel titleLabel = new JLabel("MODLENS");
        titleLabel.setFont(new Font("Segoe UI", Font.BOLD, 18));
        titleLabel.setForeground(new Color(88, 166, 255));

        JLabel subtitleLabel = new JLabel("Minecraft 1.21.1 Live Diagnostic & Profiling Console");
        subtitleLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        subtitleLabel.setForeground(Color.GRAY);
        titlePanel.add(titleLabel);
        titlePanel.add(subtitleLabel);

        // Right controls
        JPanel controlsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        statusBadge = new JLabel("  DISCONNECTED  ");
        statusBadge.setFont(new Font("Segoe UI", Font.BOLD, 11));
        statusBadge.setOpaque(true);
        statusBadge.setBackground(new Color(70, 73, 75));
        statusBadge.setForeground(Color.LIGHT_GRAY);
        statusBadge.setBorder(new EmptyBorder(4, 8, 4, 8));

        discoverButton = new JButton("Discover Instance");
        discoverButton.addActionListener(e -> autoDiscoverAndConnect());

        connectButton = new JButton("Connect");
        connectButton.setEnabled(false);
        connectButton.addActionListener(e -> toggleConnection());

        controlsPanel.add(statusBadge);
        controlsPanel.add(discoverButton);
        controlsPanel.add(connectButton);

        panel.add(titlePanel, BorderLayout.WEST);
        panel.add(controlsPanel, BorderLayout.EAST);
        return panel;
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
                new LineBorder(new Color(60, 63, 65), 1, true),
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

    private JTabbedPane createTabsPanel() {
        mainTabs = new JTabbedPane();

        // Tab 1: Live Telemetry with Sorting and Unit Filters
        mainTabs.addTab("Live Telemetry Stream", createTelemetryTab());

        // Tab 2: CPU Profiler & Hotspots
        mainTabs.addTab("CPU Profiler & Hotspots", createProfilerTab());

        // Tab 3: Installed Mods
        JPanel modsPanel = new JPanel(new BorderLayout(5, 5));
        modsPanel.setBorder(new EmptyBorder(8, 8, 8, 8));

        JPanel searchPanel = new JPanel(new BorderLayout(5, 0));
        modCountLabel = new JLabel("No mods loaded yet");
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
        mainTabs.addTab("Detected Mods", modsPanel);

        // Tab 4: Session Details
        sessionDetailsArea = new JTextArea();
        sessionDetailsArea.setEditable(false);
        sessionDetailsArea.setFont(new Font("Consolas", Font.PLAIN, 13));
        sessionDetailsArea.setText("No active session connected.\nClick 'Discover Instance' to find running Minecraft instances.");
        mainTabs.addTab("Session Metadata", new JScrollPane(sessionDetailsArea));

        return mainTabs;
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
                new LineBorder(new Color(60, 63, 65), 1, true),
                new EmptyBorder(6, 10, 6, 10)
        ));

        // Left: Unit Filters & Quick Presets
        JPanel leftControls = new JPanel(new GridLayout(2, 1, 0, 4));

        JPanel filterBox = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        JLabel filterLabel = new JLabel("Filter Units:");
        filterLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        filterLabel.setForeground(new Color(88, 166, 255));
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

    private JPanel createProfilerTab() {
        JPanel panel = new JPanel(new BorderLayout(0, 10));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Top Control Bar
        JPanel controlBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        controlBar.setBorder(BorderFactory.createCompoundBorder(
                new LineBorder(new Color(60, 63, 65), 1, true),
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
        startProfilingBtn.setForeground(new Color(60, 200, 90));
        startProfilingBtn.addActionListener(e -> startProfiling());
        controlBar.add(startProfilingBtn);

        stopProfilingBtn = new JButton("Stop & Generate Report");
        stopProfilingBtn.setEnabled(false);
        stopProfilingBtn.setForeground(new Color(240, 90, 90));
        stopProfilingBtn.addActionListener(e -> stopProfiling());
        controlBar.add(stopProfilingBtn);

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
                "#", "Method", "Class Name", "Samples", "% Total CPU", "Attributed Mod", "Category"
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
        Optional<InstanceDiscovery.DiscoveredSession> sessionOpt = InstanceDiscovery.findActiveSession();
        if (sessionOpt.isPresent()) {
            this.currentSession = sessionOpt.get();
            connectButton.setEnabled(true);
            connectButton.setText("Connect (PID " + currentSession.pid() + ")");
            statusBadge.setText("  READY TO CONNECT  ");
            statusBadge.setBackground(new Color(30, 100, 160));

            // Connect immediately
            connectToSession(currentSession);
        } else {
            JOptionPane.showMessageDialog(this,
                    "No active Modlens Minecraft session found.\nEnsure Minecraft 1.21.1 is running with the Modlens mod loaded.",
                    "Discovery", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void toggleConnection() {
        if (client != null && client.isOpen()) {
            client.close();
        } else if (currentSession != null) {
            connectToSession(currentSession);
        }
    }

    private void connectToSession(InstanceDiscovery.DiscoveredSession session) {
        try {
            if (client != null && !client.isClosed()) {
                client.close();
            }
            URI uri = new URI("ws://127.0.0.1:" + session.port());
            statusBadge.setText("  CONNECTING...  ");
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
            statusBadge.setText("  AUTHENTICATING...  ");
            statusBadge.setBackground(new Color(180, 120, 20));
        });
    }

    @Override
    public void onHandshakeAuthenticated(EnvironmentInfo env) {
        SwingUtilities.invokeLater(() -> {
            statusBadge.setText("  CONNECTED (MC " + env.minecraftVersion() + ")  ");
            statusBadge.setBackground(new Color(40, 140, 60));
            connectButton.setText("Disconnect");
            connectButton.setEnabled(true);
            startProfilingBtn.setEnabled(true);

            // Populate Mods Tab
            modsTableModel.setRowCount(0);
            for (ModInfo mod : env.installedMods()) {
                modsTableModel.addRow(new Object[]{mod.modId(), mod.displayName(), mod.version()});
            }
            modCountLabel.setText(env.installedMods().size() + " mods detected in session");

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
            mainTabs.setSelectedIndex(1);
        });
    }

    @Override
    public void onTelemetryBatchReceived(TelemetryBatch batch) {
        SwingUtilities.invokeLater(() -> {
            String timeStr = timeFormat.format(new Date(batch.batchTimestampEpochMs()));

            // Update top cards with latest metrics from this batch
            for (MetricSample sample : batch.samples()) {
                if (sample.type() == MetricType.TICK_TIME_MS) {
                    double mspt = sample.value();
                    msptValueLabel.setText(String.format("%.1f ms", mspt));
                    if (mspt < 35.0) msptValueLabel.setForeground(new Color(60, 200, 90));
                    else if (mspt < 50.0) msptValueLabel.setForeground(new Color(230, 180, 50));
                    else msptValueLabel.setForeground(new Color(240, 80, 80));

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
            statusBadge.setText("  DISCONNECTED  ");
            statusBadge.setBackground(new Color(70, 73, 75));
            connectButton.setText(currentSession != null ? "Connect" : "Disconnected");
            startProfilingBtn.setEnabled(false);
            stopProfilingBtn.setEnabled(false);
        });
    }

    @Override
    public void onError(Throwable throwable) {
        SwingUtilities.invokeLater(() -> {
            statusBadge.setText("  ERROR  ");
            statusBadge.setBackground(new Color(180, 40, 40));
        });
    }
}
