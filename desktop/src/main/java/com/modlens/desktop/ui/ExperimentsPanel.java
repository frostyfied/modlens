package com.modlens.desktop.ui;

import com.modlens.core.benchmark.BenchmarkResult;
import com.modlens.core.benchmark.BenchmarkScenario;
import com.modlens.core.protocol.JsonCodec;
import com.modlens.desktop.discovery.DiscoveredInstance;
import com.modlens.desktop.discovery.InstanceDiscovery;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Runs paired trials (baseline, then the same pack with some mods turned off) in disposable copies of a closed
 * Prism instance, using the same runner as the unattended release checks.
 */
final class ExperimentsPanel extends JPanel {

    private record PrismInstance(String name, Path root) {
        @Override public String toString() { return name; }
    }

    private final AppContext ctx;
    private final Consumer<BenchmarkResult> finished;

    private final JComboBox<PrismInstance> instance = new JComboBox<>();
    private final JComboBox<String> world = new JComboBox<>();
    private final JTextField disabled = new JTextField(28);
    private final JComboBox<BenchmarkScenario> scenario = new JComboBox<>(new BenchmarkScenario[]{
            BenchmarkScenario.IDLE_STATIONARY, BenchmarkScenario.FLIGHT_WAYPOINT, BenchmarkScenario.WORLD_GEN_STRESS});
    private final JSpinner pairs = new JSpinner(new SpinnerNumberModel(2, 1, 50, 1));
    private final JCheckBox profile = new JCheckBox("Also record which mods and threads use the CPU");
    private final JTextArea log = new JTextArea();
    private final JButton run = Ui.primary(new JButton("Run paired trials"));
    private final JButton preview = new JButton("Preview mods that depend on these");
    private final JLabel status = Ui.muted("Close the instance in Prism before running. Your instance is copied, never changed.");

    ExperimentsPanel(AppContext ctx, Consumer<BenchmarkResult> finished) {
        super(new BorderLayout(0, Ui.px(12)));
        this.ctx = ctx;
        this.finished = finished;
        setOpaque(false);

        add(buildForm(), BorderLayout.NORTH);

        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, log.getFont().getSize()));
        log.setRows(8);
        log.getAccessibleContext().setAccessibleName("Experiment output");
        JPanel output = Ui.transparent(new BorderLayout(0, Ui.px(6)));
        output.add(Ui.heading("Output"), BorderLayout.NORTH);
        output.add(Ui.scroll(log), BorderLayout.CENTER);
        add(output, BorderLayout.CENTER);

        preview.addActionListener(e -> start(true));
        run.addActionListener(e -> start(false));
        instance.addActionListener(e -> loadWorlds());
        loadInstances();
    }

    private JComponent buildForm() {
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
        world.setEditable(true);
        world.setPrototypeDisplayValue("A fairly long world folder name");
        disabled.putClientProperty(com.formdev.flatlaf.FlatClientProperties.PLACEHOLDER_TEXT, "for example: sodium iris");

        JButton browse = new JButton("Browse…");
        browse.getAccessibleContext().setAccessibleName("Browse for a Prism instance folder");
        browse.addActionListener(e -> browseInstance());

        Ui.Card card = Ui.card(new GridBagLayout());
        GridBagConstraints label = new GridBagConstraints();
        label.gridx = 0;
        label.anchor = GridBagConstraints.LINE_START;
        label.insets = new Insets(0, 0, Ui.px(8), Ui.px(12));
        GridBagConstraints field = new GridBagConstraints();
        field.gridx = 1;
        field.weightx = 1;
        field.fill = GridBagConstraints.HORIZONTAL;
        field.insets = new Insets(0, 0, Ui.px(8), Ui.px(8));
        GridBagConstraints extra = new GridBagConstraints();
        extra.gridx = 2;
        extra.anchor = GridBagConstraints.LINE_START;
        extra.insets = new Insets(0, 0, Ui.px(8), 0);

        int row = 0;
        label.gridy = field.gridy = extra.gridy = row++;
        card.add(Ui.fieldLabel("Prism instance", instance), label);
        card.add(instance, field);
        card.add(browse, extra);

        label.gridy = field.gridy = extra.gridy = row++;
        card.add(Ui.fieldLabel("World", world), label);
        card.add(world, field);

        label.gridy = field.gridy = extra.gridy = row++;
        card.add(Ui.fieldLabel("Mod IDs to turn off", disabled), label);
        card.add(disabled, field);
        card.add(Ui.style(Ui.muted("Separate with spaces. Leave empty to measure noise."), "small"), extra);

        label.gridy = field.gridy = extra.gridy = row++;
        card.add(Ui.fieldLabel("Scenario", scenario), label);
        card.add(scenario, field);

        label.gridy = field.gridy = extra.gridy = row++;
        card.add(Ui.fieldLabel("Pairs to run", pairs), label);
        JPanel pairRow = Ui.transparent(new FlowLayout(FlowLayout.LEFT, 0, 0));
        pairRow.add(pairs);
        pairRow.add(Box.createHorizontalStrut(Ui.px(8)));
        pairRow.add(Ui.style(Ui.muted("Each pair runs the pack with and without those mods"), "small"));
        card.add(pairRow, field);

        label.gridy = field.gridy = row++;
        card.add(new JLabel(), label);
        card.add(profile, field);

        GridBagConstraints actions = new GridBagConstraints();
        actions.gridy = row;
        actions.gridx = 0;
        actions.gridwidth = 3;
        actions.weightx = 1;
        actions.fill = GridBagConstraints.HORIZONTAL;
        actions.insets = new Insets(Ui.px(4), 0, 0, 0);
        JPanel bottom = Ui.transparent(new BorderLayout(Ui.px(Ui.GAP), 0));
        bottom.add(status, BorderLayout.CENTER);
        bottom.add(Ui.row(preview, run), BorderLayout.EAST);
        card.add(bottom, actions);
        return card;
    }

    /** Fills the field from the profiler's "Test selected mod" action. */
    void selectMod(String ids) { disabled.setText(ids.replace('+', ' ')); }

    private void loadInstances() {
        String saved = ctx.setting("experiments.instance", "");
        instance.removeAllItems();
        for (DiscoveredInstance found : InstanceDiscovery.findKnownInstances()) {
            if (!"Prism Launcher".equals(found.source())) continue;
            Path root = instanceRoot(found.modsDirectory());
            if (root != null) instance.addItem(new PrismInstance(found.name(), root));
        }
        if (!saved.isBlank()) {
            Path path = Path.of(saved);
            if (Files.isRegularFile(path.resolve("instance.cfg"))) select(path);
        }
        loadWorlds();
    }

    private static Path instanceRoot(Path modsDirectory) {
        for (Path dir = modsDirectory; dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("instance.cfg"))) return dir;
        }
        return null;
    }

    private void select(Path root) {
        Path normal = root.toAbsolutePath().normalize();
        for (int i = 0; i < instance.getItemCount(); i++) {
            if (instance.getItemAt(i).root().toAbsolutePath().normalize().equals(normal)) {
                instance.setSelectedIndex(i);
                return;
            }
        }
        PrismInstance added = new PrismInstance(normal.getFileName().toString(), normal);
        instance.addItem(added);
        instance.setSelectedItem(added);
    }

    private void browseInstance() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Choose a Prism instance folder (it contains instance.cfg)");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path root = instanceRoot(chooser.getSelectedFile().toPath());
        if (root == null) {
            JOptionPane.showMessageDialog(this, "That folder is not a Prism instance. Choose the folder that contains instance.cfg.",
                    "Not a Prism instance", JOptionPane.WARNING_MESSAGE);
            return;
        }
        select(root);
    }

    private void loadWorlds() {
        Object previous = world.getEditor().getItem();
        world.removeAllItems();
        PrismInstance selected = (PrismInstance) instance.getSelectedItem();
        if (selected == null) return;
        for (String game : List.of(".minecraft", "minecraft")) {
            Path saves = selected.root().resolve(game).resolve("saves");
            if (!Files.isDirectory(saves)) continue;
            try (var folders = Files.list(saves)) {
                folders.filter(dir -> Files.isRegularFile(dir.resolve("level.dat")))
                        .map(dir -> dir.getFileName().toString()).sorted().forEach(world::addItem);
            } catch (IOException ignored) {
                // An unreadable saves folder just means no suggestions; the name can still be typed.
            }
            break;
        }
        String savedWorld = ctx.setting("experiments.world", "");
        if (!savedWorld.isBlank()) world.setSelectedItem(savedWorld);
        else if (previous != null && !previous.toString().isBlank()) world.setSelectedItem(previous);
    }

    private void start(boolean previewOnly) {
        PrismInstance selected = (PrismInstance) instance.getSelectedItem();
        Object worldName = world.getEditor().getItem();
        if (selected == null || worldName == null || worldName.toString().isBlank()) {
            status.setText("Choose a Prism instance and a world first.");
            return;
        }
        ctx.saveSetting("experiments.instance", selected.root().toString());
        ctx.saveSetting("experiments.world", worldName.toString().strip());

        Path output = Path.of(System.getProperty("user.home"), ".modlens", "experiments", UUID.randomUUID().toString());
        String prism = SettingsDialog.prism(ctx.db());
        var args = new ArrayList<>(List.of("run", selected.root().toString(), worldName.toString().strip(), "--prism", prism,
                "--scenario", ((BenchmarkScenario) scenario.getSelectedItem()).name(), "--pairs", pairs.getValue().toString(),
                "--out", output.toString(), "--disable"));
        // With no mods listed, both halves of each pair are identical: a useful check of run-to-run noise.
        if (!disabled.getText().isBlank()) args.addAll(List.of(disabled.getText().trim().split("\\s+")));
        if (profile.isSelected()) args.add("--profile");
        if (previewOnly) args.add("--preview");
        String interpreter = SettingsDialog.python(ctx.db());
        log.setText(previewOnly ? "" : "Reports are saved in " + output + "\n");
        status.setText(previewOnly ? "Checking dependencies…" : "Running trials. This can take several minutes.");
        preview.setEnabled(false);
        run.setEnabled(false);
        new SwingWorker<Integer, String>() {
            @Override protected Integer doInBackground() throws Exception {
                Path script = Files.createTempFile("modlens-experiment-", ".py");
                try (var source = ExperimentsPanel.class.getResourceAsStream("/experiments.py")) {
                    if (source == null) throw new IOException("The experiment runner is missing from this build of Modlens.");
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
                try {
                    int code = get();
                    status.setText(code == 0
                            ? (previewOnly ? "Preview finished." : "Trials finished. Results were added to Benchmarks.")
                            : "The runner stopped with exit code " + code + ". See the output below.");
                } catch (Exception ex) {
                    String friendly = SettingsDialog.missingProgram(ex, interpreter, "Python");
                    status.setText(friendly != null ? friendly : "The experiment could not run. See the output below.");
                    log.append((ex.getCause() != null ? ex.getCause() : ex) + "\n");
                }
                preview.setEnabled(true);
                run.setEnabled(true);
            }
        }.execute();
    }
}
