package com.modlens.desktop.mods;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ModMetadataReaderTest {

    @Test
    void readsNeoForgeDescriptorAndResolvesJarVersionFromManifest(@TempDir Path dir) throws IOException {
        Path jar = jar(dir.resolve("sodium.jar"), Map.of(
                "META-INF/neoforge.mods.toml", """
                        modLoader="javafml"
                        [[mods]]
                        modId="sodium"
                        displayName="Sodium"
                        version="${file.jarVersion}"
                        [[dependencies.sodium]]
                        modId="minecraft"
                        version="ignored"
                        """,
                "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nImplementation-Version: 0.6.0\r\n\r\n"));

        var meta = ModMetadataReader.read(jar).orElseThrow();
        assertEquals("sodium", meta.modId());
        assertEquals("Sodium", meta.displayName());
        assertEquals("0.6.0", meta.version());
    }

    @Test
    void readsForgeDescriptorWithSingleQuotes(@TempDir Path dir) throws IOException {
        Path jar = jar(dir.resolve("jei.jar"), Map.of("META-INF/mods.toml", """
                [[mods]]
                modId='jei'
                version='15.2.0'
                """));

        var meta = ModMetadataReader.read(jar).orElseThrow();
        assertEquals("jei", meta.displayName(), "Falls back to the mod ID without a display name");
        assertEquals("15.2.0", meta.version());
    }

    @Test
    void readsFabricDescriptor(@TempDir Path dir) throws IOException {
        Path jar = jar(dir.resolve("lithium.jar"), Map.of("fabric.mod.json",
                "{\"id\":\"lithium\",\"name\":\"Lithium\",\"version\":\"0.11\"}"));

        var meta = ModMetadataReader.read(jar).orElseThrow();
        assertEquals("Lithium", meta.displayName());
    }

    @Test
    void returnsEmptyForUnreadableFiles(@TempDir Path dir) throws IOException {
        Path notAJar = Files.writeString(dir.resolve("broken.jar"), "not a zip");
        assertTrue(ModMetadataReader.read(notAJar).isEmpty());
        assertTrue(ModMetadataReader.read(jar(dir.resolve("empty.jar"), Map.of("a.txt", "x"))).isEmpty());
    }

    private static Path jar(Path path, Map<String, String> entries) throws IOException {
        try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return path;
    }
}
