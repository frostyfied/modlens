package com.modlens.desktop.ui;

import com.modlens.core.model.EnvironmentInfo;
import com.modlens.core.model.MetricSample;
import com.modlens.core.model.MetricType;
import com.modlens.core.model.ModInfo;
import com.modlens.core.model.TelemetryBatch;
import com.modlens.desktop.client.ModlensClient;
import com.modlens.desktop.client.ModlensClientListener;
import com.modlens.desktop.discovery.InstanceDiscovery;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.net.URI;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Optional;

/**
 * Main desktop dashboard window for Modlens.
 */
public class DashboardWindow extends JFrame implements ModlensClientListener {

    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss.SSS");

    // Header components
    private JLabel statusBadge;
    private JButton connectButton;
    private JButton discoverButton;

    // Metrics Cards
    private JLabel msptValueLabel;
    private JLabel tpsValueLabel;
    private JLabel fpsValueLabel;
    private JLabel heapValueLabel;
    private JProgressBar heapBar;
    private JLabel worldValueLabel;

    // Tables
    private DefaultTableModel telemetryTableModel;
    private DefaultTableModel modsTableModel;
    private TableRowSorter<DefaultTableModel> modsSorter;
    private JLabel modCountLabel;
    private JTextArea sessionDetailsArea;

    private ModlensClient client;
    private InstanceDiscovery.DiscoveredSession currentSession;

    public DashboardWindow() {
        super("Modlens — Performance & Diagnostic Studio");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1100, 750);
        setMinimumSize(new Dimension(850, 600));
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

        JLabel subtitleLabel = new JLabel("Minecraft 1.21.1 Live Diagnostic Console");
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
        JTabbedPane tabs = new JTabbedPane();

        // Tab 1: Live Telemetry
        telemetryTableModel = new DefaultTableModel(new String[]{"Time", "Metric", "Value", "Unit"}, 0);
        JTable telemetryTable = new JTable(telemetryTableModel);
        telemetryTable.setFillsViewportHeight(true);
        tabs.addTab("Live Telemetry Stream", new JScrollPane(telemetryTable));

        // Tab 2: Installed Mods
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
        tabs.addTab("Detected Mods", modsPanel);

        // Tab 3: Session Details
        sessionDetailsArea = new JTextArea();
        sessionDetailsArea.setEditable(false);
        sessionDetailsArea.setFont(new Font("Consolas", Font.PLAIN, 13));
        sessionDetailsArea.setText("No active session connected.\nClick 'Discover Instance' to find running Minecraft instances.");
        tabs.addTab("Session Metadata", new JScrollPane(sessionDetailsArea));

        return tabs;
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
    public void onTelemetryBatchReceived(TelemetryBatch batch) {
        SwingUtilities.invokeLater(() -> {
            String timeStr = timeFormat.format(new Date(batch.batchTimestampEpochMs()));

            for (MetricSample sample : batch.samples()) {
                // Update table (keep capped at 300 rows)
                if (telemetryTableModel.getRowCount() > 300) {
                    telemetryTableModel.removeRow(0);
                }
                telemetryTableModel.addRow(new Object[]{
                        timeStr,
                        sample.type().getDisplayName(),
                        String.format("%.2f", sample.value()),
                        sample.type().getUnit()
                });

                // Update Cards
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
        });
    }

    @Override
    public void onDisconnected(int code, String reason, boolean remote) {
        SwingUtilities.invokeLater(() -> {
            statusBadge.setText("  DISCONNECTED  ");
            statusBadge.setBackground(new Color(70, 73, 75));
            connectButton.setText(currentSession != null ? "Connect" : "Disconnected");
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
