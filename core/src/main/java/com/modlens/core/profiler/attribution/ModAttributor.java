package com.modlens.core.profiler.attribution;

import com.modlens.core.model.ModInfo;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps JVM class names to the mod ID that owns them based on package namespace heuristics
 * and registered mod lists.
 */
public class ModAttributor {

    private final Map<String, String> classOwners = new HashMap<>();

    public void indexJar(java.nio.file.Path path, String owner) throws java.io.IOException {
        try (var jar = new java.util.zip.ZipFile(path.toFile())) {
            jar.stream().map(java.util.zip.ZipEntry::getName)
                    .filter(name -> name.endsWith(".class") && !name.startsWith("META-INF/"))
                    .map(name -> name.substring(0, name.length() - 6).replace('/', '.'))
                    .forEach(name -> classOwners.merge(name, owner, (a, b) -> a.equals(b) ? a : "shared"));
        }
    }

    private final Map<String, String> packagePrefixToModId = new HashMap<>();

    public ModAttributor() {
        this(Collections.emptyList());
    }

    public ModAttributor(List<ModInfo> installedMods) {
        // Known platform namespaces
        packagePrefixToModId.put("net.minecraft.", "minecraft");
        packagePrefixToModId.put("com.mojang.", "minecraft");
        packagePrefixToModId.put("net.neoforged.", "neoforge");
        packagePrefixToModId.put("net.minecraftforge.", "forge");
        boolean forge = installedMods != null && installedMods.stream().anyMatch(mod -> mod.modId().equals("forge"));
        packagePrefixToModId.put("cpw.mods.", forge ? "forge" : "neoforge");
        packagePrefixToModId.put("java.", "jvm");
        packagePrefixToModId.put("jdk.", "jvm");
        packagePrefixToModId.put("sun.", "jvm");

        // Register installed mods heuristics
        if (installedMods != null) {
            for (ModInfo mod : installedMods) {
                registerMod(mod);
            }
        }
    }

    public void registerMod(ModInfo mod) {
        String modId = mod.modId();
        if ("minecraft".equals(modId) || "neoforge".equals(modId) || "forge".equals(modId)) return;

        // Common package pattern: mod id appearing in package name
        String normalizedId = modId.toLowerCase().replaceAll("[^a-z0-9]", "");
        packagePrefixToModId.put(normalizedId, modId);
    }

    public void registerPackagePrefix(String packagePrefix, String modId) {
        packagePrefixToModId.put(packagePrefix, modId);
    }

    /**
     * Attributes a class name to a mod ID.
     *
     * @param className fully qualified class name
     * @return the attributed mod ID (e.g. "minecraft", "neoforge", "modlens", or "unknown")
     */
    public String attributeClass(String className) {
        if (className == null || className.isBlank()) return "unknown";

        String exact = classOwners.get(className);
        if (exact != null) return exact;

        // 1. Check exact package prefix matches
        for (Map.Entry<String, String> entry : packagePrefixToModId.entrySet()) {
            if (className.startsWith(entry.getKey())) {
                return entry.getValue();
            }
        }

        if (!classOwners.isEmpty()) return "unknown";

        // 2. Check if any modId appears as a package token (e.g. com.something.modid.SomeClass)
        String lowerClass = className.toLowerCase();
        for (Map.Entry<String, String> entry : packagePrefixToModId.entrySet()) {
            String token = "." + entry.getKey() + ".";
            if (lowerClass.contains(token)) {
                return entry.getValue();
            }
        }

        return "unknown";
    }

    public boolean isThirdPartyMod(String modId) {
        return !"shared".equals(modId) && !"minecraft".equals(modId) && !"forge".equals(modId) && !"neoforge".equals(modId) && !"jvm".equals(modId) && !"unknown".equals(modId);
    }
}
