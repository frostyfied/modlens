package com.modlens.desktop.ui;

import javax.swing.Icon;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/** Small icons drawn in code, so they stay sharp at any display scale and follow the theme. */
final class Icons {

    private Icons() {}

    private abstract static class Painted implements Icon {
        final int width;
        final int height;

        Painted(int width, int height) {
            this.width = Ui.px(width);
            this.height = Ui.px(height);
        }

        @Override public int getIconWidth() { return width; }
        @Override public int getIconHeight() { return height; }

        @Override
        public final void paintIcon(Component c, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.translate(x, y);
            paint(g, c);
            g.dispose();
        }

        abstract void paint(Graphics2D g, Component c);
    }

    /** An on/off switch: filled green track with the knob on the right when on, grey with the knob left when off. */
    static Icon toggle(boolean on, boolean enabled) {
        return new Painted(32, 18) {
            @Override void paint(Graphics2D g, Component c) {
                Color track = on ? Ui.SWITCH_ON : Ui.SWITCH_OFF;
                if (!enabled) track = new Color(track.getRed(), track.getGreen(), track.getBlue(), 110);
                g.setColor(track);
                g.fill(new RoundRectangle2D.Float(0, 0, width, height, height, height));
                int inset = Ui.px(3);
                int knob = height - inset * 2;
                int knobX = on ? width - inset - knob : inset;
                g.setColor(enabled ? Color.WHITE : new Color(255, 255, 255, 200));
                g.fillOval(knobX, inset, knob, knob);
            }
        };
    }

    /** A padlock, closed or open. */
    static Icon lock(boolean locked, Color color) {
        return new Painted(12, 14) {
            @Override void paint(Graphics2D g, Component c) {
                g.setColor(color);
                float w = width, h = height;
                float bodyTop = h * 0.45f;
                g.fill(new RoundRectangle2D.Float(0, bodyTop, w, h - bodyTop, w * 0.25f, w * 0.25f));
                g.setStroke(new BasicStroke(Math.max(1.5f, w * 0.15f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                float shackleW = w * 0.62f;
                float left = (w - shackleW) / 2f;
                Path2D shackle = new Path2D.Float();
                shackle.moveTo(left, bodyTop);
                shackle.lineTo(left, h * 0.3f);
                shackle.append(new Arc2D.Float(left, h * 0.06f, shackleW, h * 0.48f, 180, -180, Arc2D.OPEN), true);
                if (locked) shackle.lineTo(left + shackleW, bodyTop);
                else shackle.lineTo(left + shackleW, h * 0.22f);
                g.draw(shackle);
            }
        };
    }

    /** Status shapes differ, not only colours: circle = good, triangle = warning, diamond = bad. */
    static Icon status(Ui.Status status) {
        return new Painted(10, 10) {
            @Override void paint(Graphics2D g, Component c) {
                g.setColor(status.tone);
                float s = width;
                switch (status) {
                    case GOOD, NEUTRAL -> g.fillOval(0, 0, width, height);
                    case WARNING -> {
                        Path2D triangle = new Path2D.Float();
                        triangle.moveTo(s / 2, 0);
                        triangle.lineTo(s, s);
                        triangle.lineTo(0, s);
                        triangle.closePath();
                        g.fill(triangle);
                    }
                    case BAD -> {
                        Path2D diamond = new Path2D.Float();
                        diamond.moveTo(s / 2, 0);
                        diamond.lineTo(s, s / 2);
                        diamond.lineTo(s / 2, s);
                        diamond.lineTo(0, s / 2);
                        diamond.closePath();
                        g.fill(diamond);
                    }
                }
            }
        };
    }

    /** A plain filled dot in a colour, for the connection indicator. */
    static Icon dot(Color color) {
        return new Painted(10, 10) {
            @Override void paint(Graphics2D g, Component c) {
                g.setColor(color);
                g.fillOval(0, 0, width, height);
            }
        };
    }
}
