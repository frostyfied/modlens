package com.modlens.desktop.discovery;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class InstanceDiscoveryTest {

    @Test
    @DisplayName("Should parse valid discovery JSON file")
    void shouldParseValidDiscoveryFile(@TempDir Path tempDir) throws IOException {
        Path sessionFile = tempDir.resolve("modlens-session.json");
        String json = """
                {
                    "sessionId": "sess-12345",
                    "authToken": "token-abcde",
                    "port": 49152,
                    "minecraftVersion": "1.21.1",
                    "loader": "NeoForge",
                    "pid": 9999,
                    "startedAtEpochMs": 1700000000000
                }
                """;
        Files.writeString(sessionFile, json);

        Optional<InstanceDiscovery.DiscoveredSession> sessionOpt = InstanceDiscovery.readSessionFile(sessionFile);
        assertTrue(sessionOpt.isPresent());

        InstanceDiscovery.DiscoveredSession session = sessionOpt.get();
        assertEquals("sess-12345", session.sessionId());
        assertEquals("token-abcde", session.authToken());
        assertEquals(49152, session.port());
        assertEquals("1.21.1", session.minecraftVersion());
        assertEquals(9999, session.pid());
        assertNotNull(session.sessionFilePath());
        assertEquals(tempDir.toAbsolutePath().normalize(), session.getGameDirectory().toAbsolutePath().normalize());
        assertEquals(tempDir.resolve("mods").toAbsolutePath().normalize(), session.getModsDirectory().toAbsolutePath().normalize());
    }

    @Test
    @DisplayName("Should return empty optional for non-existent file")
    void shouldReturnEmptyForMissingFile(@TempDir Path tempDir) {
        Path missingFile = tempDir.resolve("does-not-exist.json");
        Optional<InstanceDiscovery.DiscoveredSession> sessionOpt = InstanceDiscovery.readSessionFile(missingFile);
        assertTrue(sessionOpt.isEmpty());
    }

    @Test
    @DisplayName("Should find known instances without throwing exceptions")
    void shouldFindKnownInstances() {
        assertDoesNotThrow(() -> {
            var instances = InstanceDiscovery.findKnownInstances();
            assertNotNull(instances);
        });
    }

    @Test
    void findsPortableScoopPrismFromItsShimsWithoutScoopEnvironment(@TempDir Path tempDir) throws IOException {
        Path prism = Files.createDirectories(tempDir.resolve("apps/prismlauncher/current"));
        Path shims = Files.createDirectories(tempDir.resolve("shims"));
        assertTrue(InstanceDiscovery.prismInstanceRoots(null, null, null, null, shims.toString())
                .contains(prism.resolve("instances")));

        Files.writeString(prism.resolve("prismlauncher.cfg"), "InstanceDir=custom-instances\n");
        assertTrue(InstanceDiscovery.prismInstanceRoots(null, null, null, null, shims.toString())
                .contains(prism.resolve("custom-instances")));
    }

    @Test
    void acceptsAnInstanceFolderAndRejectsAReusedPid(@TempDir Path instance) throws IOException {
        Path gameDir = Files.createDirectory(instance.resolve("minecraft"));
        Path file = gameDir.resolve("modlens-session.json");
        long pid = ProcessHandle.current().pid();
        String json = """
                {"sessionId":"test", "authToken":"test", "port":49152, "pid":%d, "startedAtEpochMs":%d}
                """;
        Files.writeString(file, json.formatted(pid, System.currentTimeMillis()));
        assertEquals(gameDir, InstanceDiscovery.readActiveSession(instance).orElseThrow().getGameDirectory());

        Files.writeString(file, json.formatted(pid, 1));
        assertTrue(InstanceDiscovery.readActiveSession(instance).isEmpty());
    }
}
