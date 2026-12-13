package com.modlens.neoforge.startup;

import com.modlens.core.model.ModInfo;
import com.modlens.core.profiler.attribution.ModAttributor;
import com.modlens.core.profiler.model.ExecutionHotspot;
import com.modlens.core.profiler.model.ProfilingReport;
import com.modlens.core.profiler.parser.JfrParser;
import com.modlens.core.startup.ModStartupContribution;
import com.modlens.core.startup.StartupPhase;
import com.modlens.core.startup.StartupPhaseTiming;
import com.modlens.core.startup.StartupReport;
import com.modlens.neoforge.ipc.ModlensLocalServer;
import jdk.jfr.Recording;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.client.event.ScreenEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tracks Minecraft startup milestones from JVM process launch to the TitleScreen.
 * Captures background CPU execution profiling during boot to attribute slow startup times to specific mods.
 */
public class StartupTracker {

    private static final Logger LOGGER = LoggerFactory.getLogger(StartupTracker.class);

    private final long jvmStartTime;
    private final long modInitTime;
    private volatile long commonSetupTime = 0;
    private volatile long clientSetupTime = 0;
    private volatile long titleScreenTime = 0;
    private volatile boolean titleScreenReached = false;

    private Recording bootRecording;
    private volatile StartupReport cachedReport = null;
    private ModlensLocalServer localServer;
    private final List<ModInfo> installedMods;

    public StartupTracker(List<ModInfo> installedMods) {
        this.installedMods = installedMods != null ? List.copyOf(installedMods) : Collections.emptyList();
        this.jvmStartTime = ManagementFactory.getRuntimeMXBean().getStartTime();
        this.modInitTime = System.currentTimeMillis();

        try {
            this.bootRecording = new Recording();
            this.bootRecording.setName("modlens-startup-boot");
            this.bootRecording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(20));
            this.bootRecording.start();
            LOGGER.info("[Modlens] Initiated boot JFR profiling session (JVM age: {} ms)", modInitTime - jvmStartTime);
        } catch (Throwable t) {
            LOGGER.warn("[Modlens] Could not initiate boot JFR recording: {}", t.getMessage());
            this.bootRecording = null;
        }
    }

    public void markCommonSetup() {
        this.commonSetupTime = System.currentTimeMillis();
    }

    public void markClientSetup() {
        this.clientSetupTime = System.currentTimeMillis();
    }

    public void setLocalServer(ModlensLocalServer server) {
        this.localServer = server;
        if (cachedReport != null && localServer != null) {
            localServer.broadcastStartupReport(cachedReport);
        }
    }

    @SubscribeEvent
    public void onScreenOpening(ScreenEvent.Opening event) {
        if (!titleScreenReached && event.getScreen() instanceof TitleScreen) {
            titleScreenReached = true;
            this.titleScreenTime = System.currentTimeMillis();
            LOGGER.info("[Modlens] TitleScreen reached! Total startup duration: {} ms. Processing startup report...",
                    titleScreenTime - jvmStartTime);

            // Process report asynchronously on a daemon thread so we don't stall the main render thread
            Thread reportWorker = new Thread(this::finishAndGenerateReport, "modlens-startup-report-worker");
            reportWorker.setDaemon(true);
            reportWorker.start();
        }
    }

    private void finishAndGenerateReport() {
        List<ModStartupContribution> modContributions = new ArrayList<>();

        if (bootRecording != null) {
            try {
                Path tempJfr = Files.createTempFile("modlens-boot-recording-", ".jfr");
                bootRecording.stop();
                bootRecording.dump(tempJfr);
                bootRecording.close();

                ModAttributor attributor = new ModAttributor(installedMods);
                JfrParser parser = new JfrParser(attributor);
                ProfilingReport report = parser.parse(tempJfr, "boot-recording", "Startup Boot Profile");
                Files.deleteIfExists(tempJfr);

                long totalSamples = report.totalExecutionSamples();
                for (Map.Entry<String, Long> entry : report.samplesByMod().entrySet()) {
                    String modId = entry.getKey();
                    long sampleCount = entry.getValue();
                    double pct = totalSamples > 0 ? (sampleCount / (double) totalSamples) * 100.0 : 0.0;

                    // Find display name
                    String displayName = modId;
                    for (ModInfo info : installedMods) {
                        if (info.modId().equalsIgnoreCase(modId)) {
                            displayName = info.displayName();
                            break;
                        }
                    }

                    // Find top startup method
                    String topMethod = "None";
                    for (ExecutionHotspot hotspot : report.topHotspots()) {
                        if (modId.equalsIgnoreCase(hotspot.attributedModId())) {
                            topMethod = hotspot.method().toSimpleString();
                            break;
                        }
                    }

                    modContributions.add(new ModStartupContribution(modId, displayName, sampleCount, pct, topMethod));
                }

                // Rank mods by CPU percentage descending
                modContributions.sort(Comparator.comparingDouble(ModStartupContribution::cpuPercentOfBoot).reversed());
            } catch (Throwable t) {
                LOGGER.warn("[Modlens] Error analyzing startup JFR recording: {}", t.getMessage());
            }
        }

        long now = titleScreenTime > 0 ? titleScreenTime : System.currentTimeMillis();
        long cSetup = commonSetupTime > 0 ? commonSetupTime : modInitTime;
        long clSetup = clientSetupTime > 0 ? clientSetupTime : cSetup;

        List<StartupPhaseTiming> phases = List.of(
                new StartupPhaseTiming(StartupPhase.JVM_BOOTSTRAP, jvmStartTime, modInitTime, modInitTime - jvmStartTime),
                new StartupPhaseTiming(StartupPhase.MOD_CONSTRUCTION, modInitTime, cSetup, cSetup - modInitTime),
                new StartupPhaseTiming(StartupPhase.COMMON_SETUP, cSetup, clSetup, clSetup - cSetup),
                new StartupPhaseTiming(StartupPhase.CLIENT_RESOURCE_LOAD, clSetup, now, now - clSetup),
                new StartupPhaseTiming(StartupPhase.MAIN_MENU_READY, now, now, 0)
        );

        this.cachedReport = new StartupReport(jvmStartTime, now, now - jvmStartTime, phases, modContributions);
        LOGGER.info("[Modlens] Startup report successfully generated! Total boot: {} seconds across {} phases",
                String.format("%.1f", (now - jvmStartTime) / 1000.0), phases.size());

        if (localServer != null) {
            localServer.broadcastStartupReport(cachedReport);
        }
    }

    public Optional<StartupReport> getCachedReport() {
        return Optional.ofNullable(cachedReport);
    }
}
