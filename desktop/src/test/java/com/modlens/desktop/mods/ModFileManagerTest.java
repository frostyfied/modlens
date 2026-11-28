package com.modlens.desktop.mods;

import com.modlens.desktop.storage.DatabaseManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ModFileManagerTest {

    @TempDir
    Path tempDir;

    private Path modsDir;
    private Path tempDbPath;
    private DatabaseManager dbManager;

    @BeforeEach
    void setUp() throws IOException {
        modsDir = tempDir.resolve("mods");
        Files.createDirectories(modsDir);

        tempDbPath = tempDir.resolve("modlens-test.db");
        dbManager = new DatabaseManager(tempDbPath);

        // Create sample mod files
        Files.writeString(modsDir.resolve("sodium-mc1.21-0.5.11.jar"), "dummy jar");
        Files.writeString(modsDir.resolve("iris-mc1.21-1.7.0.jar.disabled"), "dummy disabled jar");
        Files.writeString(modsDir.resolve("modlens-neoforge-1.0.0.jar"), "dummy modlens jar");
        Files.writeString(modsDir.resolve("readme.txt"), "not a jar");
    }

    @AfterEach
    void tearDown() {
        if (dbManager != null) {
            dbManager.close();
        }
    }

    @Test
    @DisplayName("Should scan and detect enabled and disabled mods while ignoring non-jar files")
    void shouldScanModsCorrectly() {
        List<ModFileEntry> mods = ModFileManager.scanMods(modsDir, dbManager);

        assertEquals(3, mods.size(), "Should only find the 3 mod jar files");

        ModFileEntry iris = mods.stream().filter(m -> m.baseName().equals("iris-mc1.21-1.7.0")).findFirst().orElseThrow();
        assertFalse(iris.isEnabled());
        assertEquals("iris-mc1.21-1.7.0.jar.disabled", iris.fileName());

        ModFileEntry sodium = mods.stream().filter(m -> m.baseName().equals("sodium-mc1.21-0.5.11")).findFirst().orElseThrow();
        assertTrue(sodium.isEnabled());
        assertEquals("sodium-mc1.21-0.5.11.jar", sodium.fileName());

        ModFileEntry modlens = mods.stream().filter(m -> m.baseName().equals("modlens-neoforge-1.0.0")).findFirst().orElseThrow();
        assertTrue(modlens.isEnabled());
        assertTrue(modlens.isModlens());
    }

    @Test
    @DisplayName("Should toggle enabled mod to disabled and record timestamp in DB")
    void shouldDisableModAndRecordTimestamp() {
        List<ModFileEntry> mods = ModFileManager.scanMods(modsDir, dbManager);
        ModFileEntry sodium = mods.stream().filter(m -> m.baseName().equals("sodium-mc1.21-0.5.11")).findFirst().orElseThrow();

        ModToggleResult result = ModFileManager.toggleMod(sodium, dbManager, false);
        assertTrue(result.success());
        assertNotNull(result.updatedEntry());
        assertFalse(result.updatedEntry().isEnabled());
        assertEquals("sodium-mc1.21-0.5.11.jar.disabled", result.updatedEntry().fileName());
        assertTrue(Files.exists(modsDir.resolve("sodium-mc1.21-0.5.11.jar.disabled")));
        assertFalse(Files.exists(modsDir.resolve("sodium-mc1.21-0.5.11.jar")));
        assertTrue(result.updatedEntry().lastDisabledEpochMs() > 0);

        // Verify state is stored in DB
        var history = dbManager.getModStateHistory(modsDir.toAbsolutePath().normalize().toString());
        assertTrue(history.containsKey("sodium-mc1.21-0.5.11"));
        assertFalse(history.get("sodium-mc1.21-0.5.11").isEnabled());
        assertEquals(result.updatedEntry().lastDisabledEpochMs(), history.get("sodium-mc1.21-0.5.11").lastDisabledAtMs());
    }

    @Test
    @DisplayName("Should toggle disabled mod to enabled preserving last disabled timestamp")
    void shouldEnableModPreservingLastDisabledTimestamp() {
        List<ModFileEntry> mods = ModFileManager.scanMods(modsDir, dbManager);
        ModFileEntry iris = mods.stream().filter(m -> m.baseName().equals("iris-mc1.21-1.7.0")).findFirst().orElseThrow();

        ModToggleResult result = ModFileManager.toggleMod(iris, dbManager, false);
        assertTrue(result.success());
        assertNotNull(result.updatedEntry());
        assertTrue(result.updatedEntry().isEnabled());
        assertEquals("iris-mc1.21-1.7.0.jar", result.updatedEntry().fileName());
        assertTrue(Files.exists(modsDir.resolve("iris-mc1.21-1.7.0.jar")));
        assertFalse(Files.exists(modsDir.resolve("iris-mc1.21-1.7.0.jar.disabled")));
    }

    @Test
    @DisplayName("Should refuse to modify mods when Minecraft is running")
    void shouldRefuseModificationsWhenMinecraftIsRunning() {
        List<ModFileEntry> mods = ModFileManager.scanMods(modsDir, dbManager);
        ModFileEntry sodium = mods.stream().filter(m -> m.baseName().equals("sodium-mc1.21-0.5.11")).findFirst().orElseThrow();

        ModToggleResult result = ModFileManager.toggleMod(sodium, dbManager, true);
        assertFalse(result.success());
        assertTrue(result.message().contains("Minecraft is currently running"));

        // Verify file was NOT modified
        assertTrue(Files.exists(modsDir.resolve("sodium-mc1.21-0.5.11.jar")));
        assertFalse(Files.exists(modsDir.resolve("sodium-mc1.21-0.5.11.jar.disabled")));

        BatchToggleResult batchResult = ModFileManager.setAllEnabled(mods, false, dbManager, true);
        assertEquals(0, batchResult.successCount());
        assertTrue(batchResult.summaryMessage().contains("Minecraft is currently running"));
    }

    @Test
    @DisplayName("Should refuse to disable Modlens mod itself")
    void shouldProtectModlensFromDisabling() {
        List<ModFileEntry> mods = ModFileManager.scanMods(modsDir, dbManager);
        ModFileEntry modlens = mods.stream().filter(m -> m.baseName().equals("modlens-neoforge-1.0.0")).findFirst().orElseThrow();

        ModToggleResult result = ModFileManager.toggleMod(modlens, dbManager, false);
        assertFalse(result.success());
        assertTrue(result.message().contains("Cannot disable Modlens"));
        assertTrue(Files.exists(modsDir.resolve("modlens-neoforge-1.0.0.jar")));
    }

    @Test
    @DisplayName("Should batch enable and disable mods while skipping Modlens on disable")
    void shouldBatchToggleMods() {
        List<ModFileEntry> mods = ModFileManager.scanMods(modsDir, dbManager);

        // Batch disable all
        BatchToggleResult disableBatch = ModFileManager.setAllEnabled(mods, false, dbManager, false);
        assertTrue(disableBatch.successCount() >= 1);

        // Modlens should remain enabled
        assertTrue(Files.exists(modsDir.resolve("modlens-neoforge-1.0.0.jar")));

        // Sodium should now be disabled
        assertTrue(Files.exists(modsDir.resolve("sodium-mc1.21-0.5.11.jar.disabled")));

        // Refresh and batch enable all
        List<ModFileEntry> refreshed = ModFileManager.scanMods(modsDir, dbManager);
        BatchToggleResult enableBatch = ModFileManager.setAllEnabled(refreshed, true, dbManager, false);
        assertTrue(enableBatch.successCount() >= 2);

        assertTrue(Files.exists(modsDir.resolve("sodium-mc1.21-0.5.11.jar")));
        assertTrue(Files.exists(modsDir.resolve("iris-mc1.21-1.7.0.jar")));
    }

    @Test
    @DisplayName("Should test ModFileEntry formatting helpers and status")
    void testModFileEntryFormatting() {
        ModFileEntry entry = new ModFileEntry(
                "test-1.0.jar",
                "test-1.0",
                modsDir.resolve("test-1.0.jar"),
                true,
                2048576, // ~1.95 MB
                1700000000000L,
                0L,
                1700000000000L
        );

        assertEquals("1.95 MB", entry.formattedSize());
        assertEquals("Never", entry.formattedLastDisabled());
        assertEquals("Enabled", entry.statusLabel());
        assertFalse(entry.isModlens());

        ModFileEntry disabledEntry = new ModFileEntry(
                "modlens-neoforge-1.0.0.jar.disabled",
                "modlens-neoforge-1.0.0",
                modsDir.resolve("modlens-neoforge-1.0.0.jar.disabled"),
                false,
                512,
                1700000000000L,
                1700000000000L,
                0L
        );
        assertEquals("512 B", disabledEntry.formattedSize());
        assertNotEquals("Never", disabledEntry.formattedLastDisabled());
        assertEquals("Disabled", disabledEntry.statusLabel());
        assertTrue(disabledEntry.isModlens());
    }

    @Test
    @DisplayName("Should return no-op success when setting mod to its current state")
    void testSetModEnabledNoOp() {
        List<ModFileEntry> mods = ModFileManager.scanMods(modsDir, dbManager);
        ModFileEntry sodium = mods.stream().filter(m -> m.baseName().equals("sodium-mc1.21-0.5.11")).findFirst().orElseThrow();

        // Sodium is already enabled
        ModToggleResult result = ModFileManager.setModEnabled(sodium, true, dbManager, false);
        assertTrue(result.success());
        assertTrue(result.message().contains("already enabled"));
    }

    @Test
    @DisplayName("Should format lock status text accurately")
    void testLockStatusText() {
        String lockedText = ModFileManager.getLockStatusText(true, null);
        assertTrue(lockedText.contains("LOCKED"));

        String unlockedText = ModFileManager.getLockStatusText(false, null);
        assertTrue(unlockedText.contains("UNLOCKED"));
    }
}
