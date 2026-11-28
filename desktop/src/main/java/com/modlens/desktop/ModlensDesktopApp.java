package com.modlens.desktop;

import com.formdev.flatlaf.FlatLightLaf;
import com.modlens.desktop.ui.DashboardWindow;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Main application entry point for the Modlens desktop diagnostic client.
 */
public class ModlensDesktopApp {

    public static void main(String[] args) {
        // Apply the desktop palette before constructing any components.
        try {
            FlatLightLaf.setup();
            UIManager.put("defaultFont", new java.awt.Font("Segoe UI", java.awt.Font.PLAIN, 13));
            UIManager.put("Panel.background", java.awt.Color.decode("#F6F7F4"));
            UIManager.put("Label.foreground", java.awt.Color.decode("#202923"));
            UIManager.put("Table.foreground", java.awt.Color.BLACK);
            UIManager.put("Table.selectionForeground", java.awt.Color.BLACK);
            UIManager.put("Table.selectionBackground", java.awt.Color.decode("#E3ECDF"));
            UIManager.put("Table.selectionInactiveBackground", java.awt.Color.decode("#E9F1E7"));
            UIManager.put("TableHeader.background", java.awt.Color.decode("#F2F5F0"));
            UIManager.put("Table.rowHeight", 32);
            UIManager.put("Component.focusColor", java.awt.Color.decode("#48704E"));
            UIManager.put("Button.arc", 6);
            UIManager.put("Component.arc", 8);
            UIManager.put("ProgressBar.arc", 8);
        } catch (Exception e) {
            // Fallback to system Look & Feel if FlatLaf fails
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {}
        }

        SwingUtilities.invokeLater(() -> {
            DashboardWindow dashboard = new DashboardWindow();
            dashboard.setVisible(true);
            // Attempt auto-discovery immediately without modal popup if Minecraft is offline
            dashboard.autoDiscoverAndConnect(false);
        });
    }
}
