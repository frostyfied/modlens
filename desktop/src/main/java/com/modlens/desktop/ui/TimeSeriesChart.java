package com.modlens.desktop.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.function.DoubleFunction;

/**
 * A rolling line chart for one metric. Each pixel column shows the worst value in that slice of time
 * (highest tick time, lowest frame rate), so short spikes stay visible at any zoom.
 * Hover or use the arrow keys for exact values; the raw samples table is the full alternative view.
 */
final class TimeSeriesChart extends JComponent {

    enum Aggregate {
        HIGHEST("Highest"), LOWEST("Lowest"), LATEST("Value");

        final String word;

        Aggregate(String word) { this.word = word; }
    }

    private static final int CAPACITY = 24_000;
    private static final SimpleDateFormat CLOCK = new SimpleDateFormat("HH:mm:ss");

    private final String title;
    private final DoubleFunction<String> valueFormat;
    private final DoubleFunction<String> axisFormat;
    private final Aggregate aggregate;
    private final long[] times = new long[CAPACITY];
    private final double[] values = new double[CAPACITY];
    private int head;
    private int size;
    private long latestTime;
    private double latestValue;
    private long windowMs = 60_000;
    private double reference = Double.NaN;
    private String referenceLabel;
    private int hoverColumn = -1;

    // Layout from the last paint, used to map the pointer to a column.
    private Rectangle plot = new Rectangle();
    private double[] buckets = new double[0];
    private long viewStart;

    /** Plain JComponents have no accessible context; give the chart one so its name and summary are announced. */
    @Override
    public javax.accessibility.AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                @Override public javax.accessibility.AccessibleRole getAccessibleRole() {
                    return javax.accessibility.AccessibleRole.CANVAS;
                }
            };
        }
        return accessibleContext;
    }

    TimeSeriesChart(String title, Aggregate aggregate, DoubleFunction<String> valueFormat, DoubleFunction<String> axisFormat) {
        this.title = title;
        this.aggregate = aggregate;
        this.valueFormat = valueFormat;
        this.axisFormat = axisFormat;
        setOpaque(false);
        setFocusable(true);
        setPreferredSize(new Dimension(Ui.px(400), Ui.px(150)));
        setMinimumSize(new Dimension(Ui.px(200), Ui.px(110)));
        getAccessibleContext().setAccessibleName(title + " chart");
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent e) { hoverAt(e.getX()); }
            @Override public void mouseExited(MouseEvent e) { hoverColumn = -1; repaint(); }
            @Override public void mousePressed(MouseEvent e) { requestFocusInWindow(); }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) {
                if (hoverColumn < 0) hoverColumn = lastFilledColumn();
                repaint();
            }
            @Override public void focusLost(FocusEvent e) { hoverColumn = -1; repaint(); }
        });
        bindKey("LEFT", () -> step(-1));
        bindKey("RIGHT", () -> step(1));
        bindKey("HOME", () -> { hoverColumn = nearestFilled(0); repaint(); });
        bindKey("END", () -> { hoverColumn = lastFilledColumn(); repaint(); });
        bindKey("ESCAPE", () -> { hoverColumn = -1; repaint(); });
    }

    private void bindKey(String key, Runnable action) {
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), key);
        getActionMap().put(key, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { action.run(); }
        });
    }

    void add(long time, double value) {
        if (!Double.isFinite(value)) return;
        int index = (head + size) % CAPACITY;
        if (size == CAPACITY) head = (head + 1) % CAPACITY; else size++;
        times[index] = time;
        values[index] = value;
        if (time >= latestTime) {
            latestTime = time;
            latestValue = value;
        }
    }

    /** Call after a batch of {@link #add} calls. */
    void refresh() {
        updateDescription();
        repaint();
    }

    void clear() {
        size = 0;
        head = 0;
        latestTime = 0;
        hoverColumn = -1;
        refresh();
    }

    void setWindow(long windowMs) {
        this.windowMs = windowMs;
        hoverColumn = -1;
        refresh();
    }

    void setReference(double value, String label) {
        this.reference = value;
        this.referenceLabel = label;
        repaint();
    }

    boolean isEmpty() { return size == 0; }

    private void updateDescription() {
        if (size == 0) {
            getAccessibleContext().setAccessibleDescription("No data yet");
            return;
        }
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        long start = latestTime - windowMs;
        for (int i = 0; i < size; i++) {
            int index = (head + i) % CAPACITY;
            if (times[index] < start) continue;
            low = Math.min(low, values[index]);
            high = Math.max(high, values[index]);
        }
        getAccessibleContext().setAccessibleDescription("Latest " + valueFormat.apply(latestValue)
                + ", lowest " + valueFormat.apply(low) + ", highest " + valueFormat.apply(high)
                + " in the last " + windowLabel(windowMs) + ".");
    }

    static String windowLabel(long ms) {
        long minutes = ms / 60_000;
        return minutes >= 1 ? minutes + " min" : (ms / 1000) + " s";
    }

    // ---- Interaction ---------------------------------------------------------------------------

    private void hoverAt(int x) {
        if (buckets.length == 0 || !plot.contains(x, plot.y + 1)) {
            hoverColumn = -1;
        } else {
            hoverColumn = nearestFilled(x - plot.x);
        }
        repaint();
    }

    private void step(int direction) {
        if (buckets.length == 0) return;
        int stride = Math.max(1, buckets.length / 60);
        int from = hoverColumn < 0 ? lastFilledColumn() : hoverColumn;
        int target = Math.max(0, Math.min(buckets.length - 1, from + direction * stride));
        int found = nearestFilled(target);
        if (found >= 0) hoverColumn = found;
        repaint();
    }

    private int nearestFilled(int column) {
        for (int distance = 0; distance < buckets.length; distance++) {
            int left = column - distance, right = column + distance;
            if (left >= 0 && left < buckets.length && !Double.isNaN(buckets[left])) return left;
            if (right >= 0 && right < buckets.length && !Double.isNaN(buckets[right])) return right;
        }
        return -1;
    }

    private int lastFilledColumn() {
        for (int i = buckets.length - 1; i >= 0; i--) if (!Double.isNaN(buckets[i])) return i;
        return -1;
    }

    // ---- Painting ------------------------------------------------------------------------------

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

        int pad = Ui.px(12);
        Font base = getFont() != null ? getFont() : UIManager.getFont("Label.font");
        Font titleFont = base.deriveFont(Font.BOLD);
        Font small = base.deriveFont(base.getSize2D() - 1f);
        FontMetrics titleMetrics = g.getFontMetrics(titleFont);
        FontMetrics smallMetrics = g.getFontMetrics(small);

        // Card surface
        g.setColor(Ui.SURFACE);
        int arc = Ui.px(10);
        g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
        g.setColor(isFocusOwner() ? UIManager.getColor("Component.focusColor") : Ui.BORDER);
        g.setStroke(new BasicStroke(isFocusOwner() ? 2f : 1f));
        g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);

        // Title and latest value (the one direct label)
        int baseline = pad + titleMetrics.getAscent();
        g.setFont(titleFont);
        g.setColor(Ui.TEXT);
        g.drawString(title, pad, baseline);
        if (size > 0) {
            String latest = "Latest " + valueFormat.apply(latestValue);
            g.drawString(latest, getWidth() - pad - titleMetrics.stringWidth(latest), baseline);
        }

        int top = baseline + titleMetrics.getDescent() + Ui.px(10);
        int bottom = getHeight() - pad - smallMetrics.getHeight();
        if (size == 0) {
            buckets = new double[0];
            g.setFont(base);
            g.setColor(Ui.MUTED);
            String empty = "No data yet";
            FontMetrics fm = g.getFontMetrics();
            g.drawString(empty, (getWidth() - fm.stringWidth(empty)) / 2, (top + bottom) / 2 + fm.getAscent() / 2);
            g.dispose();
            return;
        }

        // Scale
        viewStart = latestTime - windowMs;
        double high = 0;
        for (int i = 0; i < size; i++) {
            int index = (head + i) % CAPACITY;
            if (times[index] >= viewStart) high = Math.max(high, values[index]);
        }
        if (!Double.isNaN(reference)) high = Math.max(high, reference);
        // As many gridlines as fit without labels touching (at most 4, at least 1).
        int ticks = Math.max(1, Math.min(4, (bottom - top) / Math.max(1, smallMetrics.getHeight() * 2)));
        double yMax = niceCeiling(high * 1.1 / ticks) * ticks;

        g.setFont(small);
        int labelWidth = 0;
        for (int t = 0; t <= ticks; t++) labelWidth = Math.max(labelWidth, smallMetrics.stringWidth(axisFormat.apply(yMax * t / ticks)));
        plot = new Rectangle(pad + labelWidth + Ui.px(8), top, getWidth() - pad * 2 - labelWidth - Ui.px(8), Math.max(1, bottom - top));

        // Gridlines and y labels: solid hairlines, recessive
        for (int t = 0; t <= ticks; t++) {
            double value = yMax * t / ticks;
            int y = yFor(value, yMax);
            g.setColor(t == 0 ? Ui.AXIS : Ui.GRID);
            g.setStroke(new BasicStroke(1f));
            g.draw(new Line2D.Float(plot.x, y, plot.x + plot.width, y));
            String label = axisFormat.apply(value);
            g.setColor(Ui.MUTED);
            g.drawString(label, plot.x - Ui.px(8) - smallMetrics.stringWidth(label), y + smallMetrics.getAscent() / 2 - 1);
        }

        // X labels: start of window and latest sample
        g.setColor(Ui.MUTED);
        int xLabelY = plot.y + plot.height + smallMetrics.getAscent() + Ui.px(3);
        g.drawString("−" + windowLabel(windowMs), plot.x, xLabelY);
        String now = "Latest sample";
        g.drawString(now, plot.x + plot.width - smallMetrics.stringWidth(now), xLabelY);

        // Bucket the visible samples into pixel columns
        int columns = Math.max(1, plot.width);
        buckets = new double[columns];
        java.util.Arrays.fill(buckets, Double.NaN);
        long[] bucketTimes = new long[columns];
        for (int i = 0; i < size; i++) {
            int index = (head + i) % CAPACITY;
            long time = times[index];
            if (time < viewStart) continue;
            int column = (int) Math.min(columns - 1, (time - viewStart) * (columns - 1) / Math.max(1, windowMs));
            double value = values[index];
            double current = buckets[column];
            boolean replace = Double.isNaN(current)
                    || (aggregate == Aggregate.HIGHEST && value > current)
                    || (aggregate == Aggregate.LOWEST && value < current)
                    || (aggregate == Aggregate.LATEST && time >= bucketTimes[column]);
            if (replace) {
                buckets[column] = value;
                bucketTimes[column] = time;
            }
        }

        // Line and wash. Gaps longer than 3% of the window break the line.
        int maxGap = Math.max(2, columns * 3 / 100);
        Path2D line = new Path2D.Float();
        Path2D area = new Path2D.Float();
        int previous = -1;
        int baseY = yFor(0, yMax);
        for (int column = 0; column < columns; column++) {
            if (Double.isNaN(buckets[column])) continue;
            float x = plot.x + column;
            float y = yFor(buckets[column], yMax);
            if (previous < 0 || column - previous > maxGap) {
                if (previous >= 0) area.lineTo(plot.x + previous, baseY);
                line.moveTo(x, y);
                area.moveTo(x, baseY);
                area.lineTo(x, y);
            } else {
                line.lineTo(x, y);
                area.lineTo(x, y);
            }
            previous = column;
        }
        if (previous >= 0) area.lineTo(plot.x + previous, baseY);
        g.setColor(Ui.SERIES.alpha(26));
        g.fill(area);

        // Reference line (limit, maximum): dashed, secondary ink, named with its value
        if (!Double.isNaN(reference) && reference <= yMax) {
            int y = yFor(reference, yMax);
            g.setColor(Ui.MUTED);
            g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                    new float[]{Ui.px(6), Ui.px(4)}, 0f));
            g.draw(new Line2D.Float(plot.x, y, plot.x + plot.width, y));
            if (referenceLabel != null) {
                int labelX = plot.x + plot.width - smallMetrics.stringWidth(referenceLabel) - Ui.px(4);
                int labelY = y - Ui.px(4);
                if (labelY - smallMetrics.getAscent() < plot.y) labelY = y + smallMetrics.getAscent() + Ui.px(2);
                g.drawString(referenceLabel, labelX, labelY);
            }
        }

        g.setColor(Ui.SERIES);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(line);

        // End dot with a surface ring
        if (previous >= 0) drawDot(g, plot.x + previous, yFor(buckets[previous], yMax));

        // Crosshair and readout
        if (hoverColumn >= 0 && hoverColumn < columns && !Double.isNaN(buckets[hoverColumn])) {
            float x = plot.x + hoverColumn;
            float y = yFor(buckets[hoverColumn], yMax);
            g.setColor(Ui.MUTED);
            g.setStroke(new BasicStroke(1f));
            g.draw(new Line2D.Float(x, plot.y, x, plot.y + plot.height));
            drawDot(g, x, y);
            long time = bucketTimes[hoverColumn];
            String value = valueFormat.apply(buckets[hoverColumn]);
            String detail = (aggregate == Aggregate.LATEST ? "" : aggregate.word + " · ") + CLOCK.format(new Date(time));
            paintReadout(g, base, small, x, value, detail);
        }
        g.dispose();
    }

    private void paintReadout(Graphics2D g, Font base, Font small, float x, String value, String detail) {
        Font strong = base.deriveFont(Font.BOLD);
        FontMetrics strongMetrics = g.getFontMetrics(strong);
        FontMetrics smallMetrics = g.getFontMetrics(small);
        int padX = Ui.px(8), padY = Ui.px(5);
        int width = Math.max(strongMetrics.stringWidth(value), smallMetrics.stringWidth(detail)) + padX * 2;
        int height = strongMetrics.getHeight() + smallMetrics.getHeight() + padY * 2;
        int boxX = (int) x + Ui.px(10);
        if (boxX + width > plot.x + plot.width) boxX = (int) x - Ui.px(10) - width;
        int boxY = plot.y + Ui.px(2);
        int arc = Ui.px(8);
        g.setColor(Ui.SURFACE);
        g.fillRoundRect(boxX, boxY, width, height, arc, arc);
        g.setColor(Ui.BORDER);
        g.setStroke(new BasicStroke(1f));
        g.drawRoundRect(boxX, boxY, width, height, arc, arc);
        g.setFont(strong);
        g.setColor(Ui.TEXT);
        g.drawString(value, boxX + padX, boxY + padY + strongMetrics.getAscent());
        g.setFont(small);
        g.setColor(Ui.MUTED);
        g.drawString(detail, boxX + padX, boxY + padY + strongMetrics.getHeight() + smallMetrics.getAscent());
    }

    private void drawDot(Graphics2D g, float x, float y) {
        float radius = Ui.px(4);
        float ring = Ui.px(2);
        g.setColor(Ui.SURFACE);
        g.fill(new Ellipse2D.Float(x - radius - ring, y - radius - ring, (radius + ring) * 2, (radius + ring) * 2));
        g.setColor(Ui.SERIES);
        g.fill(new Ellipse2D.Float(x - radius, y - radius, radius * 2, radius * 2));
    }

    private int yFor(double value, double max) {
        return plot.y + plot.height - (int) Math.round(value / max * plot.height);
    }

    /** Rounds up to 1, 2 or 5 times a power of ten, so axis ticks are clean numbers. */
    static double niceCeiling(double value) {
        if (value <= 0 || !Double.isFinite(value)) return 1;
        double magnitude = Math.pow(10, Math.floor(Math.log10(value)));
        // Round tick steps that keep headroom small (a 95 ms spike gets a 120 ms axis, not 200 ms).
        for (double step : new double[]{1, 2, 3, 4, 5, 6, 8, 10}) {
            if (step * magnitude >= value) return step * magnitude;
        }
        return 10 * magnitude;
    }
}
