package com.modlens.desktop.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import com.modlens.core.model.Confidence;
import com.modlens.core.model.Severity;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Shared look for every Modlens page: theme-aware colours, type scale, spacing and small building blocks.
 * Pages use these instead of literal colours and fonts so light and dark themes stay consistent.
 */
final class Ui {

    private Ui() {}

    /**
     * A colour that resolves a UI key on every use, so it follows live theme switches
     * (the same idea as IntelliJ's JBColor).
     */
    static final class Tone extends Color {
        private final String key;
        private final int fallback;

        Tone(String key, int fallback) {
            super(fallback, true);
            this.key = key;
            this.fallback = fallback;
        }

        @Override
        public int getRGB() {
            Color color = UIManager.getColor(key);
            return color != null ? color.getRGB() : fallback;
        }

        @Override public int hashCode() { return getRGB(); }

        @Override public boolean equals(Object other) {
            return other instanceof Color color && color.getRGB() == getRGB();
        }

        /** The same colour at a fixed alpha, still following the theme. */
        Color alpha(int alpha) {
            return new Color((getRGB() & 0xFFFFFF) | (alpha << 24), true);
        }
    }

    // Surfaces and text
    static final Tone BACKGROUND = new Tone("Modlens.background", 0xFFF6F7F4);
    static final Tone SURFACE = new Tone("Modlens.surface", 0xFFFFFFFF);
    static final Tone SURFACE_ALT = new Tone("Modlens.surfaceAlt", 0xFFEEF2EC);
    static final Tone BORDER = new Tone("Modlens.border", 0xFFC5CDC4);
    static final Tone TEXT = new Tone("Modlens.text", 0xFF1D2620);
    static final Tone MUTED = new Tone("Modlens.muted", 0xFF56625A);
    static final Tone ACCENT_TEXT = new Tone("Modlens.accentText", 0xFF2F5D41);
    // Status (always paired with an icon or a word)
    static final Tone SUCCESS = new Tone("Modlens.success", 0xFF2A653D);
    static final Tone WARNING = new Tone("Modlens.warning", 0xFF80560B);
    static final Tone DANGER = new Tone("Modlens.danger", 0xFFA43733);
    static final Tone INFO = new Tone("Modlens.info", 0xFF2D5E8F);
    static final Tone SUCCESS_SURFACE = new Tone("Modlens.successSurface", 0xFFE5F0E3);
    static final Tone WARNING_SURFACE = new Tone("Modlens.warningSurface", 0xFFFBF1DC);
    static final Tone DANGER_SURFACE = new Tone("Modlens.dangerSurface", 0xFFF8E3E1);
    // Navigation rail
    static final Tone RAIL = new Tone("Modlens.rail", 0xFF1D2620);
    static final Tone RAIL_HOVER = new Tone("Modlens.railHover", 0xFF2A352D);
    static final Tone RAIL_ACTIVE = new Tone("Modlens.railActive", 0xFF33443A);
    static final Tone RAIL_INDICATOR = new Tone("Modlens.railIndicator", 0xFFCBE6A2);
    static final Tone RAIL_TEXT = new Tone("Modlens.railText", 0xFFF2F5F1);
    static final Tone RAIL_MUTED = new Tone("Modlens.railMuted", 0xFFA9B6AB);
    // Charts and controls
    static final Tone SERIES = new Tone("Modlens.chart.series", 0xFF257DE0);
    static final Tone GRID = new Tone("Modlens.chart.grid", 0xFFE6EAE5);
    static final Tone AXIS = new Tone("Modlens.chart.axis", 0xFFC5CDC4);
    static final Tone SWITCH_ON = new Tone("Modlens.switchOn", 0xFF2F7A4A);
    static final Tone SWITCH_OFF = new Tone("Modlens.switchOff", 0xFF848E85);

    // Badge fills keep their own label colour in both themes (each pair is at least 4.5:1).
    private static final Color CRITICAL_FILL = new Color(0xB3261E);
    private static final Color HIGH_FILL = new Color(0x9A4A12);
    private static final Color MEDIUM_FILL = new Color(0xF2B53A);
    private static final Color LOW_FILL = new Color(0x2E6BA8);
    private static final Color INFO_FILL = new Color(0x56625A);
    static final Color MOD_FILL = new Color(0x5B3FB8);
    private static final Color DARK_INK = new Color(0x1B1B1B);

    /** Status of a measured value. Always shown with its icon and word, never colour alone. */
    enum Status {
        GOOD(SUCCESS), WARNING(Ui.WARNING), BAD(DANGER), NEUTRAL(MUTED);

        final Tone tone;

        Status(Tone tone) { this.tone = tone; }
    }

    // ---- Spacing -------------------------------------------------------------------------------

    static final int GAP = 8;
    static final int GAP_LARGE = 16;

    static int px(int value) { return UIScale.scale(value); }

    static Border padding(int top, int left, int bottom, int right) {
        return new EmptyBorder(px(top), px(left), px(bottom), px(right));
    }

    static Border padding(int all) { return padding(all, all, all, all); }

    // ---- Text ----------------------------------------------------------------------------------

    /** FlatLaf type scale: h1, h2, h3, h4, large, small, semibold, monospaced. */
    static <T extends JComponent> T style(T component, String styleClass) {
        component.putClientProperty(FlatClientProperties.STYLE_CLASS, styleClass);
        return component;
    }

    static JLabel label(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(TEXT);
        return label;
    }

    static JLabel label(String text, String styleClass) { return style(label(text), styleClass); }

    static JLabel muted(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(MUTED);
        return label;
    }

    static JLabel heading(String text) { return label(text, "h4"); }

    /** A label that names a field for screen readers and keyboard mnemonics. */
    static JLabel fieldLabel(String text, JComponent field) {
        JLabel label = label(text);
        label.setLabelFor(field);
        return label;
    }

    /** Wrapping, read-only text that sits on the page like a label. */
    static JTextArea paragraph(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setFocusable(false);
        area.setForeground(TEXT);
        area.setBorder(null);
        area.setFont(UIManager.getFont("Label.font"));
        // Read-only text must not drag an enclosing scroll pane to its caret whenever the text changes.
        if (area.getCaret() instanceof javax.swing.text.DefaultCaret caret) {
            caret.setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        return area;
    }

    // ---- Buttons -------------------------------------------------------------------------------

    /** The one main action on a page. */
    static <T extends AbstractButton> T primary(T button) {
        button.putClientProperty(FlatClientProperties.STYLE,
                "background: $Button.default.background; foreground: $Button.default.foreground;"
                        + " borderColor: $Button.default.borderColor; hoverBackground: $Button.default.hoverBackground;"
                        + " pressedBackground: $Button.default.pressedBackground;"
                        + " hoverBorderColor: $Button.default.hoverBorderColor;"
                        + " focusedBackground: $Button.default.focusedBackground;"
                        + " focusedBorderColor: $Button.default.focusedBorderColor; font: bold");
        return button;
    }

    static JButton button(String text, Runnable action) {
        JButton button = new JButton(text);
        button.addActionListener(event -> action.run());
        return button;
    }

    /** Toggle buttons that behave like a segmented control: exactly one option is selected. */
    static JPanel segmented(String accessibleName, String[] options, String selected, Consumer<String> onChange) {
        JPanel group = new JPanel(new FlowLayout(FlowLayout.LEFT, px(2), 0));
        group.setOpaque(false);
        group.getAccessibleContext().setAccessibleName(accessibleName);
        ButtonGroup buttons = new ButtonGroup();
        for (String option : options) {
            JToggleButton toggle = new JToggleButton(option, option.equals(selected));
            toggle.getAccessibleContext().setAccessibleDescription(accessibleName);
            toggle.addActionListener(event -> onChange.accept(option));
            buttons.add(toggle);
            group.add(toggle);
        }
        return group;
    }

    // ---- Containers ----------------------------------------------------------------------------

    /** A toolbar row that wraps onto more lines instead of clipping its controls. */
    static JPanel row() {
        JPanel row = new JPanel(new WrapLayout(FlowLayout.LEFT, px(GAP), px(4)));
        row.setOpaque(false);
        return row;
    }

    static JPanel row(Component... components) {
        JPanel row = row();
        for (Component component : components) row.add(component);
        return row;
    }

    static JPanel transparent(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }

    /** A rounded surface with a hairline border. */
    static class Card extends JPanel {
        private Color fill = SURFACE;
        private Color line = BORDER;

        Card(LayoutManager layout) {
            super(layout);
            setOpaque(false);
            setBorder(padding(12, 14, 12, 14));
        }

        Card tint(Color fill, Color line) {
            this.fill = fill;
            this.line = line;
            repaint();
            return this;
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            float arc = px(10);
            var shape = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, arc, arc);
            g.setColor(fill);
            g.fill(shape);
            g.setColor(line);
            g.draw(shape);
            g.dispose();
            super.paintComponent(graphics);
        }
    }

    static Card card(LayoutManager layout) { return new Card(layout); }

    /** A labelled stat: small label, large value, one line of context. */
    static final class Stat extends Card {
        final JLabel value = label("—", "h2");
        final JLabel caption = muted(" ");
        final JLabel statusLabel = label("");

        Stat(String name) {
            super(new BorderLayout(0, px(4)));
            JLabel title = style(muted(name), "small");
            JPanel top = transparent(new BorderLayout(px(GAP), 0));
            top.add(title, BorderLayout.WEST);
            statusLabel.setVisible(false);
            top.add(statusLabel, BorderLayout.EAST);
            add(top, BorderLayout.NORTH);
            add(value, BorderLayout.CENTER);
            add(caption, BorderLayout.SOUTH);
            value.getAccessibleContext().setAccessibleName(name);
        }

        void set(String valueText, String captionText) {
            value.setText(valueText);
            caption.setText(captionText == null || captionText.isEmpty() ? " " : captionText);
            // Narrow windows shorten captions with an ellipsis; the full text stays one hover away.
            if (caption.getToolTipText() == null || caption.getClientProperty("fixedTip") == null) {
                caption.setToolTipText(captionText == null || captionText.isBlank() ? null : captionText);
            }
        }

        void status(Status status, String word) {
            if (status == null) {
                statusLabel.setVisible(false);
                return;
            }
            statusLabel.setText(word);
            statusLabel.setIcon(Icons.status(status));
            statusLabel.setForeground(status.tone);
            statusLabel.setVisible(true);
        }
    }

    /** A small rounded label with its own fill, used for severities, confidence and mod tags. */
    static final class Pill extends JLabel {
        private Color fill;
        private boolean outline;

        Pill(String text, Color fill, Color ink) {
            super(text);
            setFill(fill, ink);
            style(this, "small");
            setFont(getFont().deriveFont(Font.BOLD));
            setBorder(padding(2, 8, 2, 8));
        }

        static Pill outline(String text) {
            Pill pill = new Pill(text, BORDER, MUTED);
            pill.outline = true;
            return pill;
        }

        void setFill(Color fill, Color ink) {
            this.fill = fill;
            setForeground(ink);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = getHeight();
            g.setColor(fill);
            if (outline) g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            else g.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
            g.dispose();
            super.paintComponent(graphics);
        }
    }

    static Pill severityPill(Severity severity) {
        Color fill = severityFill(severity);
        return new Pill(severityLabel(severity), fill, inkOn(fill));
    }

    static Pill modPill(String text) { return new Pill(text, MOD_FILL, Color.WHITE); }

    static Color severityFill(Severity severity) {
        return switch (severity) {
            case CRITICAL -> CRITICAL_FILL;
            case HIGH -> HIGH_FILL;
            case MEDIUM -> MEDIUM_FILL;
            case LOW -> LOW_FILL;
            default -> INFO_FILL;
        };
    }

    static Color inkOn(Color fill) { return fill.equals(MEDIUM_FILL) ? DARK_INK : Color.WHITE; }

    static String severityLabel(Severity severity) { return sentence(severity.name()); }

    static String confidenceLabel(Confidence confidence) { return sentence(confidence.name()) + " confidence"; }

    /** CRITICAL -> Critical, WORLD_GEN -> World gen. */
    static String sentence(String constant) {
        String words = constant.replace('_', ' ').toLowerCase(Locale.ROOT);
        return words.isEmpty() ? words : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    /** A centred message for pages that have nothing to show yet. */
    static JPanel emptyState(String title, String body, JComponent... actions) {
        JPanel box = transparent(null);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        JLabel heading = label(title, "h3");
        heading.setAlignmentX(Component.CENTER_ALIGNMENT);
        box.add(heading);
        box.add(Box.createVerticalStrut(px(6)));
        JLabel text = muted("<html><div style='text-align:center'>" + escape(body) + "</div></html>");
        text.setHorizontalAlignment(SwingConstants.CENTER);
        text.setAlignmentX(Component.CENTER_ALIGNMENT);
        text.setMaximumSize(new Dimension(px(460), Integer.MAX_VALUE));
        text.setPreferredSize(null);
        box.add(text);
        if (actions.length > 0) {
            box.add(Box.createVerticalStrut(px(12)));
            JPanel buttons = transparent(new FlowLayout(FlowLayout.CENTER, px(GAP), 0));
            for (JComponent action : actions) buttons.add(action);
            buttons.setAlignmentX(Component.CENTER_ALIGNMENT);
            box.add(buttons);
        }
        JPanel centred = transparent(new GridBagLayout());
        centred.add(box);
        return centred;
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** A scroll pane without its own border, for content already inside a card. */
    static JScrollPane scroll(Component view) {
        JScrollPane pane = new JScrollPane(view);
        pane.setBorder(BorderFactory.createLineBorder(BORDER));
        pane.getVerticalScrollBar().setUnitIncrement(px(16));
        return pane;
    }

    /** A panel that tracks the viewport width so wrapped text reflows instead of scrolling sideways. */
    static class ScrollablePanel extends JPanel implements Scrollable {
        ScrollablePanel(LayoutManager layout) { super(layout); }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return px(16); }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /**
     * Fills the available height when there is room for at least {@code minHeight}; in a shorter window the
     * content keeps that height and scrolls, instead of squeezing tables down to their headers.
     */
    static JScrollPane fitOrScroll(JComponent content, int minHeight) {
        ScrollablePanel panel = new ScrollablePanel(new BorderLayout()) {
            @Override public boolean getScrollableTracksViewportHeight() {
                return getParent() instanceof JViewport viewport && viewport.getHeight() >= px(minHeight);
            }

            @Override public Dimension getPreferredSize() {
                return new Dimension(super.getPreferredSize().width, px(minHeight));
            }
        };
        panel.setOpaque(false);
        panel.add(content);
        JScrollPane scroll = new JScrollPane(panel);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(px(16));
        return scroll;
    }

    /** A label and its field that wrap together as one unit inside a wrapping row. */
    static JPanel pair(String label, JComponent field) {
        JPanel pair = transparent(new FlowLayout(FlowLayout.LEFT, px(GAP), 0));
        pair.add(fieldLabel(label, field));
        pair.add(field);
        return pair;
    }

    // ---- Search and tables ---------------------------------------------------------------------

    static JTextField searchField(String placeholder, Consumer<String> onChange) {
        JTextField field = new JTextField(16);
        field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, placeholder);
        field.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        field.getAccessibleContext().setAccessibleName(placeholder);
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { onChange.accept(field.getText().strip()); }
            @Override public void removeUpdate(DocumentEvent e) { onChange.accept(field.getText().strip()); }
            @Override public void changedUpdate(DocumentEvent e) { onChange.accept(field.getText().strip()); }
        });
        return field;
    }

    /** Matches the typed text literally, so characters like ( or [ never break the filter. */
    static <M, I> RowFilter<M, I> contains(String text) {
        if (text == null || text.isBlank()) return null;
        return RowFilter.regexFilter("(?i)" + Pattern.quote(text.strip()));
    }

    /** A table model whose cells are not editable and whose columns sort by their real type. */
    static class ReadOnlyModel extends DefaultTableModel {
        private final Class<?>[] types;

        ReadOnlyModel(String[] columns, Class<?>... types) {
            super(columns, 0);
            this.types = types;
        }

        @Override public Class<?> getColumnClass(int column) {
            return column < types.length ? types[column] : Object.class;
        }

        @Override public boolean isCellEditable(int row, int column) { return false; }
    }

    static JTable table(javax.swing.table.TableModel model) {
        JTable table = new JTable(model);
        table.setFillsViewportHeight(true);
        table.setAutoCreateRowSorter(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.setShowVerticalLines(false);
        return table;
    }

    /** Right-aligned numbers with a format, and a dash (or other text) for missing values. */
    static DefaultTableCellRenderer numbers(Function<Number, String> format, String missing) {
        return new DefaultTableCellRenderer() {
            @Override protected void setValue(Object value) {
                setHorizontalAlignment(SwingConstants.RIGHT);
                setText(value instanceof Number number ? format.apply(number) : missing);
            }
        };
    }

    static DefaultTableCellRenderer numbers(String format) {
        return numbers(number -> String.format(format, number.doubleValue()), "—");
    }

    static void column(JTable table, int viewIndex, int preferredWidth, javax.swing.table.TableCellRenderer renderer) {
        TableColumn column = table.getColumnModel().getColumn(viewIndex);
        if (preferredWidth > 0) column.setPreferredWidth(px(preferredWidth));
        if (renderer != null) column.setCellRenderer(renderer);
    }

    // ---- Formatting ----------------------------------------------------------------------------

    static String grouped(long value) { return String.format("%,d", value); }

    static String duration(long ms) {
        if (ms < 1000) return ms + " ms";
        if (ms < 60_000) return String.format("%.1f s", ms / 1000.0);
        return String.format("%d min %02d s", ms / 60_000, (ms / 1000) % 60);
    }
}
