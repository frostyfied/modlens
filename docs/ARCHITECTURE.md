# Modlens Architecture

This document describes the architectural foundation, module boundaries, telemetry pipelines, and IPC protocols for **Modlens**.

---

## 1. System Overview

Modlens is designed as a decoupled, multi-module system that separates pure diagnostic domain models and analysis logic from game-engine and mod-loader specifics.

```text
                    +---------------------------+
                    |    :desktop Application   | (FlatLaf Modern Dark Desktop UI)
                    |  - Discovers active game  |
                    |  - Displays live metrics  |
                    |  - Inspects detected mods |
                    +-------------+-------------+
                                  |
                                  | Localhost WebSocket (127.0.0.1:ephemeral)
                                  | Handshake Token Authentication
                                  v
+---------------------------------------------------------------+
|                       Minecraft Process                       |
|                                                               |
|   +-------------------------------------------------------+   |
|   |                  :neoforge Module                     |   |
|   |  - Mod Entry Point (@Mod("modlens"))                  |   |
|   |  - Collectors: ServerTick (MSPT), ClientTick (FPS),   |   |
|   |    JvmMemory (Heap), World (Chunks/Entities)          |   |
|   |  - Non-Blocking TelemetryBuffer (Drop-oldest)         |   |
|   |  - Background TelemetryWorker (2 Hz broadcast)        |   |
|   |  - ModlensLocalServer (writes modlens-session.json)   |   |
|   +---------------------------+---------------------------+   |
|                               |                               |
|                               v depends on                    |
|   +-------------------------------------------------------+   |
|   |                    :core Module                       |   |
|   |  - Metric Models (MetricSample, MetricType)           |   |
|   |  - Metadata Models (EnvironmentInfo, ModInfo)         |   |
|   |  - Telemetry Batching (TelemetryBatch)                |   |
|   |  - Protocol Messages (ProtocolMessage, MessageType)   |   |
|   |  - Buffer Contract (TelemetryBuffer)                  |   |
|   |  - Zero Minecraft or Loader Dependencies              |   |
|   +-------------------------------------------------------+   |
+---------------------------------------------------------------+
```

---

## 2. Module Responsibilities

### `:core`
- **Language & Runtime:** Pure Java 21 library (`java-library`).
- **Dependencies:** Strictly standard library, Gson (`2.10.1`), and JUnit 5. **Zero Minecraft, Forge, NeoForge, or Fabric dependencies.**
- **Purpose:** 
  - Canonical data transfer objects (DTOs) for metric samples, runtime environment descriptors, and diagnostic findings.
  - IPC protocol specifications (`ProtocolMessage`, `MessageType`, `HandshakePayload`).
  - Thread-safe, non-blocking telemetry buffering (`TelemetryBuffer`).
  - Shared directly by the Minecraft mod and the standalone desktop app.

### `:neoforge`
- **Language & Runtime:** Java 21, compiled against Minecraft 1.21.1 and NeoForge 21.1.266 using ModDevGradle 2.0.148.
- **Dependencies:** `:core`, `Java-WebSocket:1.5.7` (via `jarJar` and `additionalRuntimeClasspath`), Parchment mappings (2024.11.17).
- **Purpose:**
  - Implements the NeoForge mod lifecycle (`@Mod("modlens")`, `FMLCommonSetupEvent`).
  - High-precision game hooks:
    - Server tick duration (MSPT) and tick rate (TPS) via `ServerTickEvent.Pre` / `.Post`.
    - Client frame rate via `ClientTickEvent.Post`.
    - JVM heap occupancy and chunk/entity counts.
  - Spawns `ModlensLocalServer` on an ephemeral loopback port (`127.0.0.1:0`).
  - Writes `<gameDir>/modlens-session.json` containing the port and authentication token for local tool discovery.
  - Runs `TelemetryWorker` on a daemon thread, decoupling network and JSON serialization from the game tick.

### `:desktop`
- **Language & Runtime:** Java 21 desktop application (`application`).
- **Dependencies:** `:core`, `Java-WebSocket:1.5.7`, `FlatLaf:3.8`.
- **Purpose:**
  - Automatically discovers running Minecraft instances by reading `modlens-session.json`.
  - Connects to the local WebSocket, authenticates via handshake token, and displays live metrics.
  - Provides a searchable table of all installed mods in the active instance.
  - Displays real-time MSPT, TPS, FPS, Heap usage, and world chunk/entity metrics.

---

## 3. Local IPC & Security Protocol

1. **Loopback Only:** `ModlensLocalServer` binds to `127.0.0.1:0` and explicitly verifies incoming IP addresses, rejecting any non-loopback connections.
2. **Ephemeral Port Allocation:** Binds to port `0`, letting the OS allocate any available free port to prevent conflicts when multiple Minecraft instances run simultaneously.
3. **Session Secret Token:** Generates a cryptographically strong UUID authentication token per session.
4. **Discovery File:** Writes `<gameDir>/modlens-session.json` on startup:
   ```json
   {
     "sessionId": "...",
     "authToken": "...",
     "port": 49197,
     "minecraftVersion": "1.21.1",
     "loader": "NeoForge",
     "pid": 19252,
     "startedAtEpochMs": 1794831593848
   }
   ```
   Automatically deleted on shutdown.
5. **Handshake Sequence:**
   - Client connects -> sends `HANDSHAKE` containing `token`.
   - Server validates token -> replies with `HANDSHAKE_ACK` containing `EnvironmentInfo` (including detected mods).
   - If invalid or timeout -> connection closed with status `1008`.

---

## 4. Telemetry Safety and Performance

- **Zero Blocking on Game Threads:** All in-game collectors write samples to `TelemetryBuffer.offer()`. The buffer uses a non-blocking `ConcurrentLinkedDeque` with a drop-oldest overflow policy. Under heavy load, samples are dropped rather than stalling the tick loop.
- **Background Worker:** `TelemetryWorker` runs at 2 Hz on a daemon thread. It drains samples, batches them into `TelemetryBatch`, serializes to JSON, and broadcasts.
- **Zero-Client Optimization:** When no desktop client is connected, JSON serialization and network broadcasts are skipped entirely, keeping CPU overhead undetectable during normal play.

---

## 5. JFR Profiling & Mod Attribution Subsystem

Modlens integrates the native Java Flight Recorder (JFR) engine directly within the runtime environment:

1. **In-Engine Recording (`JfrController`):**
   - Activated dynamically via `START_RECORDING` IPC command from `:desktop`.
   - Captures `jdk.ExecutionSample` events at configurable sampling intervals (10ms, 20ms, or 50ms).
   - Captures `jdk.GarbageCollection` events for stop-the-world pause analysis.
   - Dumps to `<gameDir>/modlens-profiles/recording-<id>.jfr` on completion.

2. **Native Parsing (`JfrParser` in `:core`):**
   - Uses `jdk.jfr.consumer.RecordingFile` to process events directly from the `.jfr` file.
   - Extracts top-of-stack methods (Self Time) to pinpoint hot execution paths.
   - Aggregates stop-the-world GC pause events and cumulative pause impact.

3. **Mod Attribution (`ModAttributor`):**
   - Maps fully qualified class names to mod IDs:
     - Platform namespaces: `net.minecraft.*`, `com.mojang.*` -> `minecraft`
     - Loader namespaces: `net.neoforged.*`, `cpw.mods.*` -> `neoforge`
     - Runtime namespaces: `java.*`, `jdk.*`, `sun.*` -> `jvm`
     - Third-party mods: Matched against installed mod identifiers and package naming heuristics.
   - Marks hotspots as `isModCode` (true for third-party mods, false for vanilla/engine) to help users immediately isolate modded bottlenecks from engine overhead.

---

## 6. Deterministic Diagnostic Rules & Recommendation Engine

Modlens translates telemetry time-series and JFR profiling data into actionable diagnostic findings using an explainable, deterministic rules engine in `:core`:

### 6.1 Diagnostic Data Models
- **`DiagnosticFinding`:** Encapsulates an identified issue, categorized by domain (`SERVER_TICK`, `CLIENT_FRAMETIME`, `MEMORY_AND_GC`, `MOD_HOTSPOT`, `WORLD_GEN`), ranked by `Severity` (`CRITICAL`, `HIGH`, `MEDIUM`, `LOW`, `INFO`) and `Confidence` (`HIGH`, `MEDIUM`, `LOW`).
- **`DiagnosticEvidence`:** Key/value measurements comparing observed values against thresholds or targets (e.g. `Average MSPT: 72.4 ms (Threshold: 50.0 ms)`).
- **`DiagnosticRecommendation`:** Structured advice including immediate action, technical explanation, step-by-step verification instructions, and known limitations.

### 6.2 Analysis Rules
1. **`ServerTickLagRule`:** Evaluates tick durations and 95th percentile MSPT (`p95Mspt`). When tick times exceed the 50ms (20 TPS) budget, correlates against active JFR profiling reports to attribute the primary CPU consumer mod.
2. **`ClientFrametimeDropRule`:** Evaluates frame rate and 5th percentile lows (`p5Fps`) to detect rendering stutters and low average FPS (< 40 FPS). Correlates with client renderer methods if profiled.
3. **`MemoryPressureAndGcRule`:** Evaluates heap occupancy percentage against max configured RAM (`-Xmx`) and evaluates JFR GC pause events for stop-the-world hitches exceeding 100 ms.
4. **`ModHotspotDominanceRule`:** Analyzes JFR CPU sampling breakdown to detect any third-party mod monopolizing > 18% of total CPU execution time.

5. **`WorldGenAndChunkRule`:** Evaluates pending worker thread backlog (`maxPendingTasks`) and generation rates (`generatedChunkCount`) to distinguish heavy terrain generation from disk save bottlenecks (`savedChunkCount`).

### 6.3 Ranking and Presentation
Findings are strictly ordered by `Severity` descending, followed by `Confidence` descending. In the Desktop UI, an interactive "Diagnostic Findings" tab displays findings cards alongside an inspector pane with plain-language explanations, evidence tables, and verification guides. Clean sessions produce zero false-positive findings.

---

## 7. Chunk and World-Generation Subsystem

Modlens isolates the distinct stages of chunk lifecycle to prevent ambiguous "chunk lag" diagnosis:

1. **New Generation vs Storage Reads:**
   - Listens to `ChunkEvent.Load` on the logical server.
   - Evaluates `event.isNewChunk()`:
     - `true`: Brand-new chunk generated for the first time (`CHUNK_GEN_COUNT`).
     - `false`: Existing chunk loaded from region storage (`CHUNK_LOAD_COUNT`).
2. **Disk Serialization and Saving:**
   - Listens to `ChunkDataEvent.Save` on the logical server to measure chunk write frequency and detect disk I/O bottlenecks (`CHUNK_SAVE_COUNT`).
3. **Worker Thread Saturation:**
   - Interrogates `ServerChunkCache.getPendingTasksCount()` on server ticks to monitor the worker thread queue backlog (`CHUNK_PENDING_TASKS`).
   - Queue backlogs over 35–50 indicate asynchronous generation worker starvation that cascades into tick loop delays.

---

## 8. Minecraft Startup and Loading Time Diagnostics Subsystem

Modlens measures and attributes Minecraft initialization time from process spawn to the Title Screen:

1. **JVM Process Spawn Timestamp:**
   - Uses `ManagementFactory.getRuntimeMXBean().getStartTime()` to capture the exact millisecond when the JVM process was spawned by the launcher (Prism, CurseForge, Modrinth, etc.).
2. **Lifecycle Phase Tracking:**
   - Captures milestones during mod initialization:
     - JVM Bootstrap (Process Start -> Mod Constructor)
     - Mod Construction (`FMLConstructModEvent`)
     - Common Setup (`FMLCommonSetupEvent`)
     - Client Resource Reload (`RegisterClientReloadListenersEvent`)
     - Main Menu Ready (`ScreenEvent.Opening` on `TitleScreen`)
3. **Hybrid Profiling Attribution:**
   - A lightweight JFR recording (`boot-recording`) runs during startup at 20ms sampling rate.
   - On `TitleScreen` opening, the recording is dumped, parsed via `JfrParser`, and attributed to installed mods via `ModAttributor`.
4. **Caching & Handshake Delivery:**
   - The generated `StartupReport` is cached in `ModlensLocalServer`.
   - If the desktop app connects after the game has already reached the main menu, the cached report is transmitted immediately upon handshake completion.
5. **Desktop Auto-Listener:**
   - When the desktop app is launched before Minecraft, its auto-listener continuously monitors `modlens-session.json`. As soon as the file is created by the mod, it connects, displays live startup elapsed time, and renders the waterfall breakdown upon completion.
6. **`StartupDelayRule` in `:core`:**
   - Evaluates total boot duration against a 45-second threshold and isolates mods consuming > 18% of boot CPU samples.

---

## 9. Repeatable Benchmarks & Comparative Diagnostics Subsystem

Modlens provides automated, reproducible benchmarks to support objective A/B performance evaluations:

1. **Standardized Scenarios:**
   - `IDLE_STATIONARY`: Locks camera orientation and player coordinates to evaluate baseline tick rhythm and render overhead without movement bias.
   - `FLIGHT_WAYPOINT`: Automatically interpolates player/camera position smoothly along a fixed 3D trajectory at a constant rate, ensuring identical view frustums, chunk loading, and draw calls across repeated runs.
   - `WORLD_GEN_STRESS`: Pre-generates chunk radii to test world generation and worker thread saturation.
   - `MANUAL_FREEPLAY`: Timed recording of player-driven gameplay.
2. **Dual-Clock & Warm-up Gate:**
   - **Warm-up Window (5s):** Discards initial JVM JIT compilation hitches and asset baking.
   - **Measurement Window (30s):** Samples render FPS and server tick duration (MSPT) with high precision (`System.nanoTime()`), recording both wall-clock elapsed time and actual server tick counts.
3. **Percentile & Stutter Analysis:**
   - Computes Average FPS, 5% low FPS, 1% low FPS (average of worst 1% frames), and 0.1% low FPS (stutter detection).
   - Computes MSPT percentiles: p50 (median), p95, p99, and peak.
4. **A/B Comparison Engine (`BenchmarkComparison`):**
   - Evaluates two selected runs (`Baseline` vs `Target`).
   - Computes absolute and percentage deltas for FPS, 1% lows, MSPT, and heap usage.
   - Assigns a statistical verdict (`SIGNIFICANT_IMPROVEMENT`, `MODERATE_IMPROVEMENT`, `NEGLIGIBLE_CHANGE`, `MODERATE_REGRESSION`, `SIGNIFICANT_REGRESSION`).
   - Validates comparability, warning if scenarios or world seeds differ.
5. **1:1 Strict Reproducibility Guards:**
   - **Fixed Anchor & Player Restore:** Snaps view to deterministic North (0.0° yaw) and level horizon (0.0° pitch) at an exact anchor. Automatically saves and restores player position upon test completion or cancellation.
   - **Corridor Pre-Generation Option:** Pre-loads all chunks along the flight corridor during warmup, guaranteeing repeated runs test chunk loading/rendering rather than fresh terrain generation.
   - **Weather & Time Normalization:** Normalizes time of day to noon (`6000L`) and clears rain/thunder for identical lighting.

---

## 10. Persistence & Report Export Subsystem

Modlens features local-first, zero-cloud persistence and export capabilities:

1. **Desktop SQLite Storage (`~/.modlens/modlens.db`):**
   - **Zero Mod Footprint:** Managed exclusively by `:desktop` via `sqlite-jdbc`. The Minecraft mod JAR does not package SQLite native binaries or depend on JDBC, keeping the mod lightweight (< 250 KB) and non-intrusive.
   - **Auto-Migrating Schema:** Automatically creates `sessions`, `diagnostic_findings`, and `benchmark_runs` tables on first launch.
   - **Session Tracking:** Tracks historical gameplay sessions, Minecraft versions, loader versions, mod counts, average FPS/MSPT, peak heap, and boot time across game restarts.
   - **Benchmark Persistence:** Benchmark runs and diagnostic findings are persisted and automatically restored to the Desktop UI upon subsequent launches.
2. **Standalone Report Exporter (`ReportExporter`):**
   - **Dual Format:** Exports complete session performance diagnostics to standalone, self-contained HTML (with embedded CSS and dark-mode styling) and clean Markdown.
   - **Comprehensive Coverage:** Synthesizes environment metadata, telemetry summary metrics (MSPT, FPS, Heap, Chunks), startup phase/mod waterfall breakdown, diagnostic findings with evidence and recommendations, and repeatable benchmark comparison histories.
   - **Export Trigger:** One-click "Export Report" button in the Desktop header with format selection dialog.

---

## 11. Mod Management, Safe Toggling & Process Locking Subsystem

Modlens Desktop includes a local mod manager for inspecting, enabling, and disabling mod JARs across launcher instances with strict process safety:

1. **Instance & Folder Auto-Discovery (`InstanceDiscovery`):**
   - Automatically discovers mods directories across Prism Launcher instances (`%APPDATA%/PrismLauncher/instances/*` and Unix/macOS paths), CurseForge profiles, Modrinth profiles, default `.minecraft/mods`, and active development runs (`run/mods`).
   - Supports selecting custom instance folders or browsing arbitrary paths via `JFileChooser`.
   - Persists the active selection in SQLite `app_settings` across desktop restarts.
2. **Process Safety Lock Guard (`ModFileManager`):**
   - **Zero-Corruption Principle:** The Windows OS and JVM file locking hold exclusive open handles on active mod JARs during Minecraft execution. Modifying or renaming files while Minecraft is running can corrupt state or cause process crashes.
   - **Dual Liveness Check:** Checks if Minecraft is active via either:
     1. Active WebSocket IPC connection (`client != null && client.isOpen() && client.isAuthenticated()`)
     2. OS process handle (`session.pid() > 0 && ProcessHandle.of(pid).isAlive()`)
   - **Dynamic Safety State:** When running, toggling controls are disabled, and the UI displays `🔒 LOCKED: Minecraft is running (PID ...) — Mod modifications disabled for safety.` When closed, controls re-enable and the UI switches to `🔓 UNLOCKED: Minecraft closed — Safe to enable or disable mods.`
   - **Backend Guard:** `ModFileManager.toggleMod()` and `setAllEnabled()` enforce this safety check at the method level, immediately rejecting modification attempts if Minecraft is active.
3. **Renaming & State Conventions:**
   - Standard mod loader disabling standard: `<basename>.jar` $\leftrightarrow$ `<basename>.jar.disabled`.
   - Modlens self-protection: Disabling `modlens-*.jar` is prevented to preserve diagnostic and profiling capabilities.
4. **Persistent State History (`mod_state_history`):**
   - SQLite table tracks `(instance_dir, base_name)` with `file_name`, `is_enabled`, `last_disabled_at_ms`, and `last_enabled_at_ms`.
   - Preserves historical **Last Disabled** timestamps across re-enabling cycles, desktop restarts, and game sessions.



