package com.modlens.core.profiler.attribution;

import com.modlens.core.model.ModInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ModAttributorTest {

    @Test
    @DisplayName("Should attribute platform classes to minecraft, neoforge, and jvm")
    void shouldAttributePlatformClasses() {
        ModAttributor attributor = new ModAttributor();

        assertEquals("minecraft", attributor.attributeClass("net.minecraft.world.level.Level"));
        assertEquals("minecraft", attributor.attributeClass("com.mojang.math.Matrix4f"));
        assertEquals("neoforge", attributor.attributeClass("net.neoforged.neoforge.common.NeoForge"));
        assertEquals("neoforge", attributor.attributeClass("cpw.mods.modlauncher.Launcher"));
        assertEquals("jvm", attributor.attributeClass("java.util.ArrayList"));
        assertEquals("jvm", attributor.attributeClass("jdk.internal.misc.Unsafe"));

        assertFalse(attributor.isThirdPartyMod("minecraft"));
        assertFalse(attributor.isThirdPartyMod("neoforge"));
        assertFalse(attributor.isThirdPartyMod("jvm"));
    }

    @Test
    @DisplayName("Should attribute third party mods using installed mod list")
    void shouldAttributeThirdPartyMods() {
        List<ModInfo> mods = List.of(
                new ModInfo("jei", "Just Enough Items", "19.0.0"),
                new ModInfo("create", "Create", "0.5.1")
        );
        ModAttributor attributor = new ModAttributor(mods);

        assertEquals("jei", attributor.attributeClass("mezz.jei.common.gui.GuiHelper"));
        assertEquals("create", attributor.attributeClass("com.simibubi.create.content.contraptions.Contraption"));
        assertEquals("unknown", attributor.attributeClass("org.unregistered.somepackage.SomeClass"));

        assertTrue(attributor.isThirdPartyMod("jei"));
        assertTrue(attributor.isThirdPartyMod("create"));
        assertFalse(attributor.isThirdPartyMod("unknown"));
    }

    @Test
    @DisplayName("Should handle null and empty class names gracefully")
    void shouldHandleNullClass() {
        ModAttributor attributor = new ModAttributor();
        assertEquals("unknown", attributor.attributeClass(null));
        assertEquals("unknown", attributor.attributeClass(""));
        assertEquals("unknown", attributor.attributeClass("   "));
    }
}
