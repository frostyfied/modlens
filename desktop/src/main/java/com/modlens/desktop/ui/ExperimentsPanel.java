package com.modlens.desktop.ui;

import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.benchmark.BenchmarkScenario;
import com.modlens.core.protocol.JsonCodec;

import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Launches the same experiment runner used for unattended release checks. */
final class ExperimentsPanel extends JPanel {
    private final JTextField instance = new JTextField();
    private final JTextField world = new JTextField();
    private final JTextField disabled = new JTextField();
    private final JTextField prism = new JTextField("prismlauncher");
    private final JTextField python = new JTextField("python");
    private final JComboBox<BenchmarkScenario> scenario = new JComboBox<>(new BenchmarkScenario[]{
            BenchmarkScenario.IDLE_STATIONARY, BenchmarkScenario.FLIGHT_WAYPOINT, BenchmarkScenario.WORLD_GEN_STRESS});
    private final JSpinner pairs = new JSpinner(new SpinnerNumberModel(2, 1, 50, 1));
    private final JCheckBox profile = new JCheckBox("Capture mod and thread samples");
    private final JTextArea log = new JTextArea();
    private final JButton run = new JButton("Run paired trials");
    private final JButton preview = new JButton("Preview dependent mods");
    private final Consumer<BenchmarkResult> finished;

    ExperimentsPanel(Consumer<BenchmarkResult> finished) {
        super(new BorderLayout(8, 8));
        this.finished = finished;
        JPanel setup = new JPanel(new GridLayout(0, 2, 8, 4));
        JButton browse = new JButton("Select closed Prism instance");
        browse.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
                instance.setText(chooser.getSelectedFile().toString());
        });
        setup.add(browse); setup.add(instance);
        addField(setup, "World folder in saves", world);
        addField(setup, "Mod IDs to disable (space separated)", disabled);
        addField(setup, "Scenario", scenario);
        addField(setup, "Baseline / variant pairs", pairs);
        JButton advanced = new JButton("Launcher settings…");
        advanced.addActionListener(e -> {
            JPanel form = new JPanel(new GridLayout(0, 2, 8, 6));
            addField(form, "Prism executable", prism);
            addField(form, "Python executable", python);
            JOptionPane.showMessageDialog(this, form, "Launcher settings", JOptionPane.PLAIN_MESSAGE);
        });
        setup.add(new JLabel("Launcher"));
        setup.add(advanced);
        addField(setup, "JFR profiling", profile);
        setup.add(preview); setup.add(run);
        add(setup, BorderLayout.NORTH);
        log.setEditable(false);
        add(new JScrollPane(log), BorderLayout.CENTER);
        preview.addActionListener(e -> start(true));
        run.addActionListener(e -> start(false));
    }

    void selectMod(String ids) { disabled.setText(ids.replace('+', ' ')); }

    private void addField(JPanel panel, String name, JComponent field) {
        panel.add(new JLabel(name));
        panel.add(field);
    }

    private void start(boolean previewOnly) {
        if (instance.getText().isBlank() || world.getText().isBlank()) {
            log.setText("Select a Prism instance and enter a saved world folder.");
            return;
        }
        Path output = Path.of(System.getProperty("user.home"), ".modlens", "experiments", UUID.randomUUID().toString());
        var args = new ArrayList<>(List.of("run", instance.getText(), world.getText(), "--prism", prism.getText(),
                "--scenario", ((BenchmarkScenario) scenario.getSelectedItem()).name(), "--pairs", pairs.getValue().toString(),
                "--out", output.toString(), "--disable"));
        if (!disabled.getText().isBlank()) args.addAll(List.of(disabled.getText().trim().split("\\s+")));
        if (profile.isSelected()) args.add("--profile");
        if (previewOnly) args.add("--preview");
        String interpreter = python.getText();
        log.setText(previewOnly ? "" : "Reports: " + output + "\n");
        preview.setEnabled(false);
        run.setEnabled(false);
        new SwingWorker<Integer, String>() {
            @Override protected Integer doInBackground() throws Exception {
                Path script = Files.createTempFile("modlens-experiment-", ".py");
                try (var source = ExperimentsPanel.class.getResourceAsStream("/experiments.py")) {
                    if (source == null) throw new IOException("Experiment runner missing from desktop resources");
                    Files.copy(source, script, StandardCopyOption.REPLACE_EXISTING);
                    var command = new ArrayList<>(List.of(interpreter, "-u", script.toString()));
                    command.addAll(args);
                    var process = new ProcessBuilder(command).redirectErrorStream(true).start();
                    try (var reader = process.inputReader(StandardCharsets.UTF_8)) {
                        String line;
                        while ((line = reader.readLine()) != null) publish(line);
                    }
                    if (Files.isDirectory(output)) {
                        try (var files = Files.newDirectoryStream(output, "modlens-trial-*.json")) {
                            for (Path result : files) {
                                if (result.getFileName().toString().endsWith("-stacks.json")) continue;
                                var parsed = JsonCodec.fromJson(Files.readString(result), BenchmarkResult.class);
                                SwingUtilities.invokeLater(() -> finished.accept(parsed));
                            }
                        }
                    }
                    return process.waitFor();
                } finally {
                    Files.deleteIfExists(script);
                }
            }
            @Override protected void process(List<String> lines) { log.append(String.join("\n", lines) + "\n"); }
            @Override protected void done() {
                try { log.append("Exit code " + get() + "\n"); }
                catch (Exception ex) { log.append(ex.toString() + "\n"); }
                preview.setEnabled(true);
                run.setEnabled(true);
            }
        }.execute();
    }
}

