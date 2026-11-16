package com.modlens.neoforge;

import com.mojang.logging.LogUtils;
import com.modlens.core.model.EnvironmentInfo;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

/**
 * Main NeoForge mod entry point for Modlens on Minecraft 1.21.1.
 */
@Mod(ModlensMod.MOD_ID)
public class ModlensMod {

    public static final String MOD_ID = "modlens";
    private static final Logger LOGGER = LogUtils.getLogger();

    private final EnvironmentInfo environmentInfo;

    public ModlensMod(IEventBus modEventBus, ModContainer modContainer) {
        String modVersion = modContainer.getModInfo().getVersion().toString();

        this.environmentInfo = EnvironmentInfo.createCurrent(
                "1.21.1",
                "NeoForge",
                modContainer.getClass().getPackage().getImplementationVersion() != null
                        ? modContainer.getClass().getPackage().getImplementationVersion()
                        : "21.1.x",
                modVersion
        );

        LOGGER.info("[Modlens] Initializing Modlens {} for Minecraft 1.21.1 (NeoForge)", modVersion);

        // Register lifecycle event listeners
        modEventBus.addListener(this::onCommonSetup);
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("[Modlens] Common setup complete. Runtime environment: {}", environmentInfo);
    }

    public EnvironmentInfo getEnvironmentInfo() {
        return environmentInfo;
    }
}
