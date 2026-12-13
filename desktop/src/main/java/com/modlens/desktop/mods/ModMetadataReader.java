package com.modlens.desktop.mods;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads a mod's ID, display name and version from its JAR: NeoForge/Forge mods.toml or fabric.mod.json.
 * Results are cached by path, size and modification time.
 */
public final class ModMetadataReader {

    public record ModMetadata(String modId, String displayName, String version) {}

    private record Key(Path path, long size, long modified) {}

    private static final Map<Key, Optional<ModMetadata>> CACHE = new ConcurrentHashMap<>();
    private static final Pattern ENTRY = Pattern.compile(
            "^\\s*([A-Za-z_]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", Pattern.MULTILINE);

    private ModMetadataReader() {}

    public static Optional<ModMetadata> read(Path jar) {
        try {
            Key key = new Key(jar.toAbsolutePath().normalize(), Files.size(jar), Files.getLastModifiedTime(jar).toMillis());
            return CACHE.computeIfAbsent(key, k -> readUncached(k.path()));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    static Optional<ModMetadata> readUncached(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (String descriptor : new String[]{"META-INF/neoforge.mods.toml", "META-INF/mods.toml"}) {
                ZipEntry entry = zip.getEntry(descriptor);
                if (entry != null) return fromToml(text(zip, entry), manifestVersion(zip));
            }
            ZipEntry fabric = zip.getEntry("fabric.mod.json");
            if (fabric != null) return fromFabric(text(zip, fabric));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    /** Reads the first [[mods]] block. A version like ${file.jarVersion} comes from the manifest. */
    static Optional<ModMetadata> fromToml(String toml, String manifestVersion) {
        int start = toml.indexOf("[[mods]]");
        if (start < 0) return Optional.empty();
        int end = toml.indexOf("\n[", start + 8);
        String block = end < 0 ? toml.substring(start) : toml.substring(start, end);
        String modId = null, name = null, version = null;
        Matcher matcher = ENTRY.matcher(block);
        while (matcher.find()) {
            String value = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
            switch (matcher.group(1)) {
                case "modId" -> modId = value;
                case "displayName" -> name = value;
                case "version" -> version = value;
                default -> { }
            }
        }
        if (modId == null) return Optional.empty();
        if (version != null && version.contains("${")) version = manifestVersion;
        return Optional.of(new ModMetadata(modId, name != null && !name.isBlank() ? name : modId, blankToNull(version)));
    }

    static Optional<ModMetadata> fromFabric(String json) {
        JsonObject object = JsonParser.parseString(json).getAsJsonObject();
        if (!object.has("id")) return Optional.empty();
        String id = object.get("id").getAsString();
        String name = object.has("name") ? object.get("name").getAsString() : id;
        String version = object.has("version") ? object.get("version").getAsString() : null;
        return Optional.of(new ModMetadata(id, name, blankToNull(version)));
    }

    private static String manifestVersion(ZipFile zip) throws IOException {
        ZipEntry entry = zip.getEntry("META-INF/MANIFEST.MF");
        if (entry == null) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            return new Manifest(in).getMainAttributes().getValue("Implementation-Version");
        }
    }

    private static String text(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return new String(in.readNBytes(256 * 1024), StandardCharsets.UTF_8);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
