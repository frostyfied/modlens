package com.modlens.desktop.ui;

import javax.swing.SwingUtilities;
import java.awt.*;

/**
 * A FlowLayout whose preferred height includes every wrapped row.
 * Plain FlowLayout reports a single row, so controls that wrap get clipped by the parent.
 */
final class WrapLayout extends FlowLayout {

    WrapLayout(int align, int hgap, int vgap) {
        super(align, hgap, vgap);
    }

    @Override
    public Dimension preferredLayoutSize(Container target) {
        return size(target, true);
    }

    @Override
    public Dimension minimumLayoutSize(Container target) {
        Dimension minimum = size(target, false);
        minimum.width -= getHgap() + 1;
        return minimum;
    }

    private int lastWidth = -1;

    @Override
    public void layoutContainer(Container target) {
        Dimension before = target.getSize();
        super.layoutContainer(target);
        // When the width changed, the parent sized us with the old row count: ask it to lay out again,
        // once per width so a parent that fixes our height cannot cause a layout loop.
        Dimension wanted = size(target, true);
        if (before.height > 0 && wanted.height != before.height && before.width != lastWidth) {
            lastWidth = before.width;
            SwingUtilities.invokeLater(() -> {
                target.invalidate();
                Container parent = target.getParent();
                if (parent != null) parent.revalidate();
            });
        }
    }

    private Dimension size(Container target, boolean preferred) {
        synchronized (target.getTreeLock()) {
            int width = availableWidth(target);
            Insets insets = target.getInsets();
            int maxWidth = width - insets.left - insets.right - getHgap() * 2;
            Dimension result = new Dimension(0, 0);
            int rowWidth = 0;
            int rowHeight = 0;
            for (Component component : target.getComponents()) {
                if (!component.isVisible()) continue;
                Dimension d = preferred ? component.getPreferredSize() : component.getMinimumSize();
                if (rowWidth > 0 && rowWidth + getHgap() + d.width > maxWidth) {
                    addRow(result, rowWidth, rowHeight);
                    rowWidth = 0;
                    rowHeight = 0;
                }
                if (rowWidth > 0) rowWidth += getHgap();
                rowWidth += d.width;
                rowHeight = Math.max(rowHeight, d.height);
            }
            addRow(result, rowWidth, rowHeight);
            result.width += insets.left + insets.right + getHgap() * 2;
            result.height += insets.top + insets.bottom + getVgap() * 2;
            return result;
        }
    }

    private static int availableWidth(Container target) {
        // In a BorderLayout side slot our width *is* our preferred width; measuring against it would
        // lock in whatever wrapping happened first. Such a row lays out on one line.
        if (target.getParent() != null && target.getParent().getLayout() instanceof BorderLayout border) {
            Object slot = border.getConstraints(target);
            if (BorderLayout.EAST.equals(slot) || BorderLayout.WEST.equals(slot)
                    || BorderLayout.LINE_START.equals(slot) || BorderLayout.LINE_END.equals(slot)) {
                return Integer.MAX_VALUE;
            }
        }
        Container container = target;
        while (container.getSize().width == 0 && container.getParent() != null) {
            container = container.getParent();
        }
        int width = container.getSize().width;
        return width == 0 ? Integer.MAX_VALUE : width;
    }

    private void addRow(Dimension size, int rowWidth, int rowHeight) {
        if (rowHeight == 0) return;
        size.width = Math.max(size.width, rowWidth);
        if (size.height > 0) size.height += getVgap();
        size.height += rowHeight;
    }
}
