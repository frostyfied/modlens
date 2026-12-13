package com.modlens.desktop.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import java.awt.Font;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Light, dark or system theme, backed by FlatLaf and the properties in com/modlens/desktop/themes. */
public final class Theme {

    public static final String SETTING_KEY = "ui.theme";

    public enum Mode {
        SYSTEM("Match Windows"), LIGHT("Light"), DARK("Dark");

        private final String label;

        Mode(String label) { this.label = label; }

        public String label() { return label; }

        public static Mode parse(String value) {
            if (value != null) {
                for (Mode mode : values()) {
                    if (mode.name().equalsIgnoreCase(value)) return mode;
                }
            }
            return SYSTEM;
        }
    }

    private static boolean registered;
    private static Mode current = Mode.SYSTEM;

    private Theme() {}

    /** Applies a theme. Call before creating components, or with {@code refreshOpenWindows} to switch live. */
    public static void apply(Mode mode, boolean refreshOpenWindows) {
        if (!registered) {
            FlatLaf.registerCustomDefaultsSource("com.modlens.desktop.themes");
            registered = true;
        }
        current = mode;
        boolean dark = mode == Mode.DARK || (mode == Mode.SYSTEM && systemPrefersDark());
        // UIManager.put survives look-and-feel changes: drop our earlier override so the step below
        // starts from the system font again instead of growing by one point on every switch.
        UIManager.put("defaultFont", null);
        if (dark) FlatDarkLaf.setup(); else FlatLightLaf.setup();
        // One step above the system UI font, derived from it so Windows text scaling still applies.
        Font base = UIManager.getFont("defaultFont");
        if (base != null) UIManager.put("defaultFont", new FontUIResource(base.deriveFont(base.getSize2D() + 1f)));
        if (refreshOpenWindows) FlatLaf.updateUI();
    }

    public static Mode current() { return current; }

    public static boolean isDark() { return FlatLaf.isLafDark(); }

    /** Reads the Windows "app mode" setting. Other systems default to light. */
    static boolean systemPrefersDark() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return false;
        try {
            Process process = new ProcessBuilder("reg", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v", "AppsUseLightTheme").redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroy();
            return output.matches("(?s).*AppsUseLightTheme\\s+REG_DWORD\\s+0x0+\\s.*");
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
