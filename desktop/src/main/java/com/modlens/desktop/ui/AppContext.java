package com.modlens.desktop.ui;

import com.modlens.desktop.client.ModlensClient;
import com.modlens.desktop.discovery.InstanceDiscovery;
import com.modlens.desktop.storage.DatabaseManager;

/** What pages need from the main window: storage, the game connection and navigation. */
interface AppContext {

    String LIVE = "Live session";
    String BENCHMARKS = "Benchmarks";
    String EXPERIMENTS = "Experiments";
    String FINDINGS = "Findings";
    String PROFILER = "CPU profiler";
    String STARTUP = "Startup";
    String HOST_PROCESSES = "Host processes";
    String MOD_LIBRARY = "Mod library";
    String SERVER_PACK = "Server pack";
    String RUN_HISTORY = "Run history";

    DatabaseManager db();

    /** The live connection, or null. */
    ModlensClient client();

    /** True once the game accepted the connection. */
    default boolean isConnected() {
        ModlensClient client = client();
        return client != null && client.isOpen() && client.isAuthenticated();
    }

    /** The game session found on disk, or null. */
    InstanceDiscovery.DiscoveredSession session();

    /** True while the game process for the selected instance is alive. */
    boolean isMinecraftRunning();

    void showPage(String page);

    /** Opens the "find a running game" flow, including the manual browse prompt. */
    void findGame();

    /** Settings stored in the local database. */
    default String setting(String key, String fallback) {
        return db().getAppSetting(key, fallback);
    }

    default void saveSetting(String key, String value) {
        db().saveAppSetting(key, value);
    }
}
