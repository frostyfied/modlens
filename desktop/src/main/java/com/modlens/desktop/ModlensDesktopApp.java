package com.modlens.desktop;

import com.modlens.desktop.storage.DatabaseManager;
import com.modlens.desktop.ui.DashboardWindow;
import com.modlens.desktop.ui.Theme;

import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Frame;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Main application entry point for the Modlens desktop diagnostic client.
 */
public class ModlensDesktopApp {

    /** Held for the life of the app; the operating system releases the lock when the process ends. */
    private static SingleInstance guard;

    public static void main(String[] args) {
        AtomicReference<JFrame> window = new AtomicReference<>();
        try {
            guard = SingleInstance.acquire(Path.of(System.getProperty("user.home", "."), ".modlens"),
                    () -> SwingUtilities.invokeLater(() -> bringToFront(window.get())));
        } catch (Exception e) {
            // Another copy holds the lock but did not answer (or the data folder is unusable): say so, don't start a second one.
            JOptionPane.showMessageDialog(null, "ModLens is already running.\n\nIf you cannot find its window, end the "
                    + "\"javaw\" process for ModLens in Task Manager and start it again.\n\nDetails: " + e.getMessage(),
                    "ModLens", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (guard == null) return; // The copy already running was asked to show its window.

        SwingUtilities.invokeLater(() -> {
            DatabaseManager db = new DatabaseManager();
            // The theme (light, dark or following Windows) must be in place before any component is created.
            try {
                Theme.apply(Theme.Mode.parse(db.getAppSetting(Theme.SETTING_KEY, Theme.Mode.SYSTEM.name())), false);
            } catch (Exception e) {
                try {
                    UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                } catch (Exception ignored) {
                    // Swing's default look still works.
                }
            }
            DashboardWindow dashboard = new DashboardWindow(db);
            window.set(dashboard);
            dashboard.setVisible(true);
            // Connect straight away if the game is already running; no prompt when it is not.
            dashboard.autoDiscoverAndConnect(false);
        });
    }

    /** Restores the window if minimized and raises it; Windows only lets an app take the foreground this way. */
    private static void bringToFront(JFrame frame) {
        if (frame == null) return;
        int state = frame.getExtendedState();
        if ((state & Frame.ICONIFIED) != 0) frame.setExtendedState(state & ~Frame.ICONIFIED);
        frame.setVisible(true);
        frame.setAlwaysOnTop(true);
        frame.toFront();
        frame.requestFocus();
        frame.setAlwaysOnTop(false);
    }
}
