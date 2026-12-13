# Modlens

For the current build, paired Prism trials, dedicated server checks, and the feature-by-feature acceptance procedure, see [Testing Modlens](docs/TESTING.md).


**Modlens** is a performance diagnostic tool and Minecraft mod that identifies why modpacks experience low FPS, high tick times (MSPT), memory pressure, or world generation lag, and provides actionable, evidence-based recommendations.

---

## Forge 1.20.1

Build the Minecraft Forge mod with `.\gradlew.bat :forge:build`. Install the JAR from `forge/build/libs/` in a Minecraft 1.20.1 instance running Forge 47.3 or later in the 47.x series and Java 17. The same ModLens desktop app connects to either loader. For Prism installations, `tools/Update-Test-Mod.ps1 -InstancePath "<instance folder>"` builds and copies the matching JAR.

## Prerequisites

- **Java Development Kit (JDK):** Java 21 LTS (e.g. Eclipse Adoptium Temurin 21)
- **Operating System:** Windows, macOS, or Linux

---

## Project Structure

This repository uses a Gradle multi-module layout configured with Kotlin DSL (`.gradle.kts`):

```text
modlens/
├── core/                       # Loader-independent domain models, buffer, & protocol
│   └── src/
│       ├── main/java/          # MetricSample, TelemetryBatch, EnvironmentInfo, TelemetryBuffer, etc.
│       └── test/java/          # Core unit tests
├── neoforge/                   # Minecraft 1.21.1 NeoForge mod integration
│   └── src/
│       ├── main/java/          # ModlensMod, collectors (Server, Client, JVM), & ModlensLocalServer
│       └── resources/          # neoforge.mods.toml mod metadata
├── desktop/                    # Standalone diagnostic desktop application (FlatLaf Dark Theme)
│   └── src/
│       ├── main/java/          # ModlensDesktopApp, DashboardWindow, & ModlensClient
│       └── test/java/          # Desktop & end-to-end telemetry integration tests
├── docs/                       # Architecture notes and specifications
│   ├── ARCHITECTURE.md         # Detailed module, IPC protocol, and classloading architecture
│   ├── DECISIONS.md            # Architecture Decision Records (ADRs 001–007)
│   └── PROJECT_PLAN.md         # Product roadmap and phase specifications
├── build.gradle.kts            # Root build script
├── settings.gradle.kts         # Multi-module settings and plugin repositories
├── gradle.properties           # Centralized dependency and mod versions
└── README.md                   # Project documentation
```

---

## Building and Testing

### 1. Build Entire Project
Compiles all modules, runs unit and integration tests, and packages the mod and desktop artifacts:
```bash
# Windows
.\gradlew.bat build

# Linux / macOS
./gradlew build
```
The output mod JAR is generated at `neoforge/build/libs/modlens-<version>.jar` with `:core` and `Java-WebSocket` bundled inside (`jarJar`).

### 2. Run Automated Tests
Runs all unit and end-to-end integration tests:
```bash
.\gradlew.bat test
```

### 3. Launch the Minecraft Development Client
Launches the Minecraft 1.21.1 development client with Modlens loaded:
```bash
.\gradlew.bat :neoforge:runClient
```
*(On startup, the mod starts a localhost WebSocket server and writes `neoforge/run/modlens-session.json`)*.

### 4. Launch the Desktop Diagnostic Dashboard
Launches the standalone Modlens Desktop application:
```bash
.\gradlew.bat :desktop:run
```
The desktop application automatically discovers the running Minecraft session, authenticates using the session token, and streams real-time metrics (MSPT, TPS, FPS, Heap usage, and loaded mod metadata).

### 5. Running a CPU & GC Profiling Session
1. In the Modlens desktop app, navigate to the **"CPU Profiler & Hotspots"** tab.
2. Enter a session name, select a sampling rate (10ms, 20ms, or 50ms), and click **Start Profiling**.
3. Play or perform your test scenario in Minecraft.
4. Click **Stop & Generate Report**. The app automatically parses the JFR recording, ranks the top CPU hotspot methods, calculates the mod CPU percentage breakdown, and summarizes GC pause impact.

### 6. Inspecting Diagnostic Findings & Recommendations
1. Navigate to the **"Diagnostic Findings"** tab in the desktop app.
2. Click **Run Diagnostic Analysis** (or let it automatically evaluate upon completing a profiling run).
3. The engine evaluates server tick lag, client frame drops, memory pressure/GC pauses, and mod CPU dominance.
4. Select any finding from the list to view its category, severity, confidence level, supporting evidence card, and step-by-step verification instructions.

### 7. Inspecting Startup & Loading Time Breakdown
1. You can launch the desktop app before or after launching Minecraft.
2. In the desktop app, click on the **"Startup & Loading"** tab.
3. If Minecraft is still loading, an elapsed stopwatch displays live startup progress.
4. Once the Main Menu (`TitleScreen`) opens, Modlens renders:
   - Total startup time (from JVM process spawn to Title Screen).
   - Slowest third-party mod and top CPU method.
   - Lifecycle phase waterfall breakdown (JVM Bootstrap, Mod Construction, Common Setup, Client Reload, Main Menu Ready).
   - Ranked mod CPU contribution table during boot.

### 8. Running Repeatable Benchmarks & A/B Comparisons
1. In the desktop app, navigate to the **"Repeatable Benchmarks"** tab.
2. Select a scenario from the dropdown:
   - **Automated Waypoint Flight (30s):** The mod smoothly flies the player camera along a fixed 3D trajectory at an exact North orientation (`0.0° yaw`, `0.0° pitch`).
   - **Stationary Simulation Baseline (30s):** Evaluates baseline tick rhythm and mob/machinery ticking at an exact anchor.
   - **World-Gen Stress (45s):** Pre-generates chunks to measure terrain generation speed.
3. Configure 1:1 reproducibility options:
   - Check **Pre-generate corridor chunks during warm-up** if reusing the same test world (guarantees both runs test chunk loading/rendering rather than fresh terrain generation).
   - Optionally specify fixed **Custom Anchor Coordinates** (or let it anchor to your current position). Modlens automatically saves your location and teleports you back when the test finishes.
4. Click **Start Benchmark**. Modlens sets the weather to clear and time of day to noon, completes the 5s warm-up, and records for 30s.
5. In the **A/B Comparative Studio** on the right, select **Run A (Baseline)** and **Run B (Target)** and click **Compare Runs** to inspect the performance delta, percentage gains/losses, and statistical verdict.

### 9. Session History & SQLite Storage
1. In the desktop app, navigate to the **"Session & History"** tab.
2. Modlens automatically persists every Minecraft gameplay session, recorded benchmark run, and diagnostic finding into a local SQLite database (`~/.modlens/modlens.db`).
3. View past sessions across Minecraft restarts, including Minecraft/loader versions, active mod count, average FPS, MSPT, and total startup duration.
4. Benchmark runs from past sessions are automatically reloaded into the Benchmarks history table on launch.

### 10. Exporting Diagnostic & Performance Reports
1. Click the **"Export Report"** button in the top-right header of the desktop application.
2. Choose between **HTML Report (*.html)** and **Markdown Report (*.md)** and select your destination file.
3. Modlens generates a self-contained, beautifully styled dark-mode report containing:
   - System & mod loader environment details.
   - Live telemetry summary (MSPT, FPS, Heap, Chunks).
   - Startup & loading breakdown (waterfall timings and slowest startup mod attribution).
   - Diagnostic findings, measured evidence, and recommended solutions.
   - Repeatable benchmark history.

### 11. Mod Management & Safe Toggling
1. In the desktop app, navigate to the **"Mods Manager"** tab.
2. **Instance & Folder Discovery:** The app automatically discovers and populates instances from Prism Launcher, CurseForge, Modrinth, and standard `.minecraft`, or lets you browse to any custom mods folder with the directory selector and "Browse Folder..." dialog.
3. **Comprehensive Mod Inventory:** Lists all available mods with visual status (`🟢 Enabled` vs `⚪ Disabled`), file sizes, last modified times, and persistent **Last Disabled** timestamps.
4. **Process Safety Lock:** If Minecraft is running (verified through active WebSocket IPC or the OS process PID), mod toggling and batch actions are automatically locked (`🔒 LOCKED: Minecraft is running`) to protect against file corruption and JVM file-handle collisions. When Minecraft closes, the app automatically transitions to `🔓 UNLOCKED: Minecraft closed — Safe to enable or disable mods.`
5. **Interactive Toggling & Batch Operations:** Toggle any selected mod via button or table double-click, or use "Enable All" and "Disable All" (which safely protects the Modlens mod from being disabled).
6. **Persistent State History:** Mod state transitions and disabled timestamps are stored in SQLite (`mod_state_history`), keeping a permanent audit trail across app launches.

---

## Roadmap

- **Phase 0 (Completed):** Project Foundation — Multi-module Gradle build, verified NeoForge 1.21.1 setup, pure core domain models, minimal mod entry point, automated unit tests.
- **Phase 1 (Completed):** Telemetry & Local Communication — Non-blocking `TelemetryBuffer`, game-loop metric collectors (MSPT, TPS, FPS, JVM heap, chunks, entities), authenticated localhost WebSocket IPC, and standalone `:desktop` dashboard.
- **Phase 2 (Completed):** Profiling Foundation — Controlled Java Flight Recorder (JFR) capture, native parser in `:core`, class-to-mod attribution (`ModAttributor`), and interactive profiler dashboard.
- **Phase 3 (Completed):** Diagnostic Findings & Recommendation Engine — Deterministic analysis rules (`ServerTickLagRule`, `ClientFrametimeDropRule`, `MemoryPressureAndGcRule`, `ModHotspotDominanceRule`), evidence attribution, confidence scoring, actionable recommendations with verification steps, and interactive findings inspector.
- **Phase 4 (Completed):** Chunk and World-Generation Diagnostics — Separates new chunk generation (`isNewChunk()`) from storage reads, tracks disk save counts (`ChunkDataEvent.Save`), monitors chunk worker queue backlog (`ServerChunkCache.getPendingTasksCount()`), and diagnoses worker queue saturation via `WorldGenAndChunkRule`.
- **Phase 4.5 (Completed):** Minecraft Startup & Loading Time Diagnostics — Automatic process launch detection, lifecycle phase timing, boot JFR CPU attribution for slowest startup mods, and diagnostic rule `StartupDelayRule`.
- **Phase 5 (Completed):** Repeatable Benchmarks & Scenarios — Automated waypoint flight navigation, stationary simulation baseline, 1% low stutter analysis, and A/B comparison studio with statistical verdicts.
- **Phase 6 (Completed):** Session History, Report Export & Safe Mod Management — Embedded SQLite persistence (`~/.modlens/modlens.db`) in `:desktop`, dual-format HTML and Markdown standalone report generation (`ReportExporter`), automated launcher instance discovery (Prism, CurseForge, Modrinth, `.minecraft`), live safety process locks, and interactive mod enable/disable management with persistent disabled timestamps.

For full specifications, refer to [ARCHITECTURE.md](file:///D:/Projects/modlens/docs/ARCHITECTURE.md) and [PROJECT_PLAN.md](file:///D:/Projects/modlens/docs/PROJECT_PLAN.md).
