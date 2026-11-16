package com.modlens.desktop;

import com.formdev.flatlaf.FlatDarkLaf;
import com.modlens.desktop.ui.DashboardWindow;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Main application entry point for the Modlens desktop diagnostic client.
 */
public class ModlensDesktopApp {

    public static void main(String[] args) {
        // Initialize modern dark theme
        try {
            FlatDarkLaf.setup();
            UIManager.put("Button.arc", 8);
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
            // Attempt auto-discovery immediately
            dashboard.autoDiscoverAndConnect();
        });
    }
}
