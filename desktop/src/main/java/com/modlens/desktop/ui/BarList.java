package com.modlens.desktop.ui;

import javax.swing.JComponent;
import javax.swing.UIManager;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;

/**
 * Ranked horizontal bars (one series): a name, a thin bar grown from a shared baseline, and the value at its tip.
 * Hovering a row shows its detail; the same numbers are always in a table elsewhere on the page.
 */
final class BarList extends JComponent {

    record Row(String name, double value, String valueText, String detail) {}

    private final List<Row> rows = new ArrayList<>();
    private int preferredWidth = 260;

    BarList() {
        setOpaque(false);
        setToolTipText("");
    }

    /** Plain JComponents have no accessible context; give the bars one so their summary is announced. */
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

    BarList width(int width) {
        preferredWidth = width;
        revalidate();
        return this;
    }

    void setRows(List<Row> newRows) {
        rows.clear();
        rows.addAll(newRows);
        StringBuilder description = new StringBuilder();
        for (Row row : rows) description.append(row.name()).append(' ').append(row.valueText()).append(". ");
        getAccessibleContext().setAccessibleDescription(description.toString());
        revalidate();
        repaint();
    }

    private int rowHeight() {
        Font font = UIManager.getFont("Label.font");
        return getFontMetrics(font).getHeight() + Ui.px(8);
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(Ui.px(preferredWidth), Math.max(rowHeight(), rows.size() * rowHeight()));
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int index = event.getY() / rowHeight();
        return index >= 0 && index < rows.size() ? rows.get(index).detail() : null;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font font = UIManager.getFont("Label.font");
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();
        int rowHeight = rowHeight();
        if (rows.isEmpty()) {
            g.setColor(Ui.MUTED);
            g.drawString("Nothing recorded", 0, metrics.getAscent());
            g.dispose();
            return;
        }
        int nameWidth = 0, valueWidth = 0;
        double max = 0;
        for (Row row : rows) {
            nameWidth = Math.max(nameWidth, metrics.stringWidth(row.name()));
            valueWidth = Math.max(valueWidth, metrics.stringWidth(row.valueText()));
            max = Math.max(max, row.value());
        }
        // Names get up to just over half the width; long phase names matter more than extra bar length.
        nameWidth = Math.min(nameWidth, getWidth() * 11 / 20);
        int barX = nameWidth + Ui.px(10);
        int barSpace = Math.max(1, getWidth() - barX - valueWidth - Ui.px(8));
        int thickness = Ui.px(10);
        float radius = Ui.px(4);
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int top = i * rowHeight;
            int textY = top + (rowHeight - metrics.getHeight()) / 2 + metrics.getAscent();
            g.setColor(Ui.TEXT);
            g.drawString(clip(row.name(), metrics, nameWidth), 0, textY);
            float length = max > 0 ? (float) (row.value() / max * barSpace) : 0;
            float barY = top + (rowHeight - thickness) / 2f;
            if (length >= 1) {
                // Rounded at the data end, square at the baseline.
                float r = Math.min(radius, length);
                Path2D bar = new Path2D.Float();
                bar.moveTo(barX, barY);
                bar.lineTo(barX + length - r, barY);
                bar.quadTo(barX + length, barY, barX + length, barY + r);
                bar.lineTo(barX + length, barY + thickness - r);
                bar.quadTo(barX + length, barY + thickness, barX + length - r, barY + thickness);
                bar.lineTo(barX, barY + thickness);
                bar.closePath();
                g.setColor(Ui.SERIES);
                g.fill(bar);
            }
            g.setColor(Ui.TEXT);
            g.drawString(row.valueText(), barX + (int) length + Ui.px(6), textY);
        }
        g.dispose();
    }

    private static String clip(String text, FontMetrics metrics, int width) {
        if (metrics.stringWidth(text) <= width) return text;
        String ellipsis = "…";
        int end = text.length();
        while (end > 0 && metrics.stringWidth(text.substring(0, end) + ellipsis) > width) end--;
        return text.substring(0, end) + ellipsis;
    }
}
