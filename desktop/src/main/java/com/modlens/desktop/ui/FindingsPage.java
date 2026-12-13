package com.modlens.desktop.ui;

import com.modlens.core.diagnostic.engine.AnalysisContext;
import com.modlens.core.diagnostic.engine.DiagnosticEngine;
import com.modlens.core.model.DiagnosticEvidence;
import com.modlens.core.model.DiagnosticFinding;
import com.modlens.core.model.ModInfo;
import com.modlens.core.model.Severity;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/** Runs the diagnostic rules on what has been measured and explains each finding. */
final class FindingsPage extends JPanel {

    private static final String[] FILTERS = {"All findings", "Critical and high", "Linked to a mod"};

    private final AppContext ctx;
    private final Supplier<AnalysisContext> input;
    private final Supplier<List<ModInfo>> mods;
    private final IntConsumer onCount;
    private final DiagnosticEngine engine = DiagnosticEngine.createDefault();
    private final List<DiagnosticFinding> all = new ArrayList<>();
    private boolean analyzed;
    private final DefaultListModel<DiagnosticFinding> listModel = new DefaultListModel<>();
    private final JList<DiagnosticFinding> list = new JList<>(listModel);
    private final JButton analyze = Ui.primary(new JButton("Analyze session"));
    private final JComboBox<String> filter = new JComboBox<>(FILTERS);
    private final JLabel summary = Ui.muted(" ");
    private final CardLayout bodyCards = new CardLayout();
    private final JPanel body = Ui.transparent(bodyCards);
    private final CardLayout detailCards = new CardLayout();
    private final JPanel detail = Ui.transparent(detailCards);

    // Detail view
    private final JTextArea title = Ui.paragraph("");
    private final JPanel badges = Ui.row();
    private final JTextArea explanation = Ui.paragraph("");
    private final Ui.ReadOnlyModel evidence = new Ui.ReadOnlyModel(new String[]{"Measurement", "Value", "Context"});
    private final JTable evidenceTable = Ui.table(evidence);
    private final JScrollPane evidenceScroll = Ui.scroll(evidenceTable);
    private final JTextArea action = Ui.paragraph("");
    private final JTextArea verify = Ui.paragraph("");
    private final JTextArea limits = Ui.paragraph("");

    FindingsPage(AppContext ctx, Supplier<AnalysisContext> input, Supplier<List<ModInfo>> mods, IntConsumer onCount) {
        super(new BorderLayout(0, Ui.px(10)));
        this.ctx = ctx;
        this.input = input;
        this.mods = mods;
        this.onCount = onCount;
        setOpaque(false);

        analyze.addActionListener(e -> runDiagnostics());
        analyze.setMnemonic('A');
        filter.getAccessibleContext().setAccessibleName("Show");
        filter.addActionListener(e -> applyFilter());
        JPanel toolbar = Ui.row(analyze, Ui.fieldLabel("Show", filter), filter, summary);
        add(toolbar, BorderLayout.NORTH);
        setCanAnalyze(false);

        list.setCellRenderer(new FindingRenderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getAccessibleContext().setAccessibleName("Findings");
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) show(list.getSelectedValue());
        });
        JScrollPane listScroll = Ui.scroll(list);
        listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        detail.add(Ui.emptyState("Select a finding", "Its measurements and suggested next steps appear here."), "select");
        detail.add(buildDetail(), "detail");

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listScroll, detail);
        split.setResizeWeight(0.35);
        split.setDividerLocation(Ui.px(380));
        split.setBorder(null);
        split.setOpaque(false);

        body.add(Ui.emptyState("No analysis yet",
                "Play for a minute with Modlens connected (recording a CPU profile helps), then choose Analyze session. "
                        + "Each finding explains what is slow, the measurements behind it, and what to try."), "empty");
        body.add(Ui.emptyState("No problems found",
                "The measurements so far are within healthy limits. Analyze again after playing longer or after recording a CPU profile."),
                "none");
        body.add(split, "results");
        add(body, BorderLayout.CENTER);
        bodyCards.show(body, "empty");
    }

    private JComponent buildDetail() {
        Ui.ScrollablePanel panel = new Ui.ScrollablePanel(null);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(Ui.padding(4, 18, 12, 6));
        panel.setOpaque(false);
        title.setFont(UIManager.getFont("h3.font"));
        panel.add(left(title));
        panel.add(Box.createVerticalStrut(Ui.px(8)));
        badges.setAlignmentX(LEFT_ALIGNMENT);
        ((FlowLayout) badges.getLayout()).setHgap(Ui.px(6));
        panel.add(badges);
        section(panel, "What is happening", explanation);
        panel.add(Box.createVerticalStrut(Ui.px(14)));
        panel.add(left(Ui.heading("Measurements")));
        panel.add(Box.createVerticalStrut(Ui.px(4)));
        evidenceScroll.setAlignmentX(LEFT_ALIGNMENT);
        panel.add(evidenceScroll);
        section(panel, "What to try", action);
        section(panel, "How to check it worked", verify);
        section(panel, "Limits of this finding", limits);
        limits.setForeground(Ui.MUTED);
        JScrollPane scroll = new JScrollPane(panel);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(Ui.px(16));
        return scroll;
    }


    private static JComponent left(JComponent component) {
        component.setAlignmentX(LEFT_ALIGNMENT);
        return component;
    }

    private static void section(JPanel panel, String heading, JTextArea text) {
        panel.add(Box.createVerticalStrut(Ui.px(14)));
        panel.add(left(Ui.heading(heading)));
        panel.add(Box.createVerticalStrut(Ui.px(4)));
        panel.add(left(text));
    }

    /** The findings from the latest analysis, for the exported report. */
    List<DiagnosticFinding> findings() { return List.copyOf(all); }

    void setCanAnalyze(boolean canAnalyze) {
        analyze.setEnabled(canAnalyze);
        analyze.setToolTipText(canAnalyze ? "Check the measurements collected so far"
                : "Connect to Minecraft first, so there is something to analyze");
    }

    /** Analyzes everything measured so far. Safe to call from the event thread only. */
    void runDiagnostics() {
        List<DiagnosticFinding> findings = engine.analyze(input.get());
        var session = ctx.session();
        if (session != null) {
            for (DiagnosticFinding finding : findings) ctx.db().saveFinding(session.sessionId(), finding);
        }
        analyzed = true;
        all.clear();
        all.addAll(findings);
        applyFilter();
        onCount.accept(findings.size());
        if (findings.isEmpty()) {
            summary.setText("No problems found");
            summary.setIcon(Icons.status(Ui.Status.GOOD));
            summary.setForeground(Ui.SUCCESS);
        } else {
            long critical = findings.stream().filter(f -> f.severity() == Severity.CRITICAL).count();
            long high = findings.stream().filter(f -> f.severity() == Severity.HIGH).count();
            summary.setText(findings.size() + (findings.size() == 1 ? " finding" : " findings")
                    + " · " + critical + " critical · " + high + " high");
            summary.setIcon(Icons.status(critical > 0 ? Ui.Status.BAD : high > 0 ? Ui.Status.WARNING : Ui.Status.NEUTRAL));
            summary.setForeground(Ui.TEXT);
        }
    }

    private void applyFilter() {
        int mode = filter.getSelectedIndex();
        listModel.clear();
        for (DiagnosticFinding finding : all) {
            if (mode == 1 && finding.severity() != Severity.CRITICAL && finding.severity() != Severity.HIGH) continue;
            if (mode == 2 && finding.suspectedModId() == null) continue;
            listModel.addElement(finding);
        }
        if (all.isEmpty()) {
            bodyCards.show(body, analyzed ? "none" : "empty");
            return;
        }
        bodyCards.show(body, "results");
        if (!listModel.isEmpty()) list.setSelectedIndex(0);
        else detailCards.show(detail, "select");
    }

    private String modName(String modId) {
        for (ModInfo mod : mods.get()) {
            if (mod.modId().equalsIgnoreCase(modId)) return mod.displayName() + " (" + mod.modId() + ")";
        }
        return modId;
    }

    private void show(DiagnosticFinding finding) {
        if (finding == null) {
            detailCards.show(detail, "select");
            return;
        }
        title.setText(finding.title());
        badges.removeAll();
        badges.add(Ui.severityPill(finding.severity()));
        badges.add(Ui.Pill.outline(Ui.confidenceLabel(finding.confidence())));
        badges.add(Ui.Pill.outline(finding.category().getDisplayName()));
        if (finding.suspectedModId() != null) badges.add(Ui.modPill("Suspected mod: " + modName(finding.suspectedModId())));
        badges.revalidate();
        explanation.setText(finding.explanation());
        evidence.setRowCount(0);
        for (DiagnosticEvidence item : finding.evidence()) evidence.addRow(new Object[]{item.label(), item.value(), item.context()});
        int rows = Math.max(1, evidence.getRowCount());
        int height = evidenceTable.getRowHeight() * rows + evidenceTable.getTableHeader().getPreferredSize().height + Ui.px(4);
        evidenceScroll.setPreferredSize(new Dimension(Ui.px(300), height));
        evidenceScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        action.setText(finding.recommendation().action() + "\n\n" + finding.recommendation().explanation());
        verify.setText(finding.recommendation().verificationStep());
        limits.setText(finding.recommendation().limitations());
        detailCards.show(detail, "detail");
        detail.revalidate();
    }

    /** One finding as a compact card: severity and mod tags, then title and category. */
    private static final class FindingRenderer extends JPanel implements ListCellRenderer<DiagnosticFinding> {
        private final JPanel tags = Ui.transparent(new FlowLayout(FlowLayout.LEFT, Ui.px(6), 0));
        private final JLabel heading = new JLabel();
        private final JLabel meta = new JLabel();
        private int width;

        FindingRenderer() {
            super(new BorderLayout(0, Ui.px(4)));
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, Ui.BORDER), Ui.padding(10, 12, 10, 12)));
            heading.setFont(UIManager.getFont("Label.font").deriveFont(Font.BOLD));
            Ui.style(meta, "small");
            add(tags, BorderLayout.NORTH);
            add(heading, BorderLayout.CENTER);
            add(meta, BorderLayout.SOUTH);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends DiagnosticFinding> list, DiagnosticFinding value,
                                                      int index, boolean selected, boolean focus) {
            width = list.getWidth();
            tags.removeAll();
            tags.add(Ui.severityPill(value.severity()));
            if (value.suspectedModId() != null) tags.add(Ui.modPill("Mod: " + value.suspectedModId()));
            heading.setText(value.title());
            heading.setForeground(selected ? list.getSelectionForeground() : Ui.TEXT);
            meta.setText(value.category().getDisplayName() + " · " + Ui.confidenceLabel(value.confidence()));
            meta.setForeground(Ui.MUTED);
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            getAccessibleContext().setAccessibleName(Ui.severityLabel(value.severity()) + ": " + value.title());
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            if (width > 0) size.width = width;
            return size;
        }
    }
}
