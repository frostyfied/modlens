# Architectural Decision Records (ADRs)

This document tracks significant technical and architectural choices made for Modlens.

---

## ADR 001: Initial Platform & Loader Target (Minecraft 1.21.1, NeoForge)

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  Modlens aims to be a long-term cross-platform diagnostic platform for modern Minecraft modpacks. To deliver a working vertical slice, we must focus on a single modern, popular loader before expanding to multi-loader abstractions.
- **Decision:**
  Target **NeoForge** on **Minecraft 1.21.1** as the first platform. Java 21 LTS is used as the base JVM runtime.
- **Consequences:**
  - Fast feedback loop with modern official tooling.
  - Multi-loader support (e.g. Fabric) is deferred to subsequent milestones, but architectural boundaries are maintained to prevent loader coupling.

---

## ADR 002: Multi-Module Gradle with Kotlin DSL

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  The project requires strict isolation between loader-independent domain logic and Minecraft-specific code. Furthermore, a type-safe and modern build system is needed.
- **Decision:**
  Implement a Gradle multi-module project using Kotlin DSL (`.gradle.kts`):
  - `:core`: Pure Java 21 domain models and analysis contracts. Zero engine dependencies.
  - `:neoforge`: NeoForge 1.21.1 integration mod.
  - `:desktop`: Standalone diagnostic dashboard application.
- **Consequences:**
  - Type safety in build scripts with autocompletion and early error detection.
  - Core models can be shared directly with desktop and analysis applications without dragging in Minecraft or Forge runtime classes.

---

## ADR 003: ModDevGradle 2.0 as the NeoForge Build Tool

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  NeoForge transitioned from NeoGradle to ModDevGradle (`net.neoforged.moddev`) for Minecraft 1.20.4+. Version 2.0 provides streamlined configuration, built-in Parchment mapping support, and automatic run generation.
- **Decision:**
  Adopt `net.neoforged.moddev` plugin version `2.0.148` targeting NeoForge `21.1.266`.
- **Consequences:**
  - Faster configuration cache and decompile/patch pipeline.
  - Required learning the new `neoForge { ... }` block DSL in Kotlin.

---

## ADR 004: Pure Domain Core with Jar-in-Jar Packaging

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  When separating `:core` into its own module, the compiled mod JAR must include `:core` classes for standalone installation into user modpacks. In addition, development client runs must resolve `:core` classes without manual jar packaging.
- **Decision:**
  - Use NeoForge's `jarJar` configuration (`jarJar(project(":core"))`) to bundle the compiled `:core` library into `META-INF/jarjar/` within the final mod artifact.
  - Register `:core`'s main source set into ModDevGradle's `mods` block to make classes immediately available in dev runs.
- **Consequences:**
  - Production JAR is completely self-contained.
  - Developer experience during coding and debugging in IDE/Gradle runs is instant.

---

## ADR 005: Localhost Authenticated WebSocket IPC with Ephemeral Port & Session Discovery

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  Communication between the Minecraft mod and the desktop application must be secure, local-only, robust against port conflicts, and capable of handling multiple concurrent Minecraft instances.
- **Decision:**
  - Embed a lightweight WebSocket server in `:neoforge` (`Java-WebSocket`) bound strictly to `127.0.0.1:0` (ephemeral OS-assigned port).
  - Generate a secure random UUID token per session.
  - Write an instance discovery file (`<gameDir>/modlens-session.json`) containing the assigned port, auth token, and process PID. Delete on shutdown.
  - Require an authenticated `HANDSHAKE` message from the desktop client before any telemetry streaming begins.
- **Consequences:**
  - No fixed port collisions if multiple game instances run.
  - Desktop clients can auto-discover and authenticate with zero user configuration.
  - Network and deserialization are isolated from game threads.

---

## ADR 006: Non-Blocking Ring Buffer with Drop-Oldest Overflow Policy

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  Collecting metrics (frame timings, server tick times, memory usage) directly inside the Minecraft game loop must NEVER cause lag or block the game thread.
- **Decision:**
  Implement `TelemetryBuffer` in `:core` using a `ConcurrentLinkedDeque` with a fixed capacity (default 2048) and an atomic size counter.
  Calling `buffer.offer(sample)` is strictly non-blocking: if the queue is full, the oldest samples are polled and discarded, and dropped sample counts are tracked.
- **Consequences:**
  - Maximum memory consumption is strictly bounded.
  - The Minecraft main loop is completely insulated from any pauses in downstream telemetry processing or network broadcast.

---

## ADR 007: FlatLaf Desktop Dashboard for Instant Startup and Minimal Bloat

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  The desktop application prototype needs to display live metrics, connection status, and detected mod lists with minimal setup overhead and fast startup.
- **Decision:**
  Build `:desktop` using Java Swing with FlatLaf (`com.formdev:flatlaf:3.8`) modern dark theme.
- **Consequences:**
  - Zero heavy native runtime downloads (avoids downloading 200MB+ of Skiko binaries for early prototypes).
  - Boots in under 250 milliseconds.
  - Clean, responsive UI with metrics cards, real-time telemetry tables, and searchable mod tables.
  - Decoupled from the backend, allowing a future migration to Compose Multiplatform when visual charting needs expand.

---

## ADR 008: Native Java Flight Recorder (JFR) Profiling with Package-Based Mod Attribution

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  Profiling must accurately identify which methods, classes, and mods cause CPU or GC spikes without requiring JVM restart flags, native agent DLLs, or complex profiler setups.
- **Decision:**
  - Leverage standard Java 21 `jdk.jfr.Recording` for on-demand profiling sessions.
  - Parse recordings with standard `jdk.jfr.consumer.RecordingFile` in `:core`.
  - Implement heuristic package attribution via `ModAttributor` to categorize samples into `minecraft`, `neoforge`, `jvm`, or third-party mod IDs.
- **Consequences:**
  - Zero external native profiler dependencies.
  - Extremely low overhead (< 1-2% CPU overhead during profiling).
  - Profiling sessions can be started and stopped on-the-fly directly from the desktop UI.

---

## ADR 009: Deterministic Diagnostic Rules Engine & Evidence Attribution

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  Modpack players and server administrators need clear, defensible explanations for performance degradation. Simply presenting raw profiler trees or metric logs shifts the analysis burden to the user. An initial diagnostic engine must be deterministic, transparent, and grounded in concrete evidence rather than heuristic guesswork or hallucinated AI claims.
- **Decision:**
  - Build a deterministic diagnostic engine (`DiagnosticEngine`) in `:core` evaluating an extensible set of `DiagnosticRule` implementations.
  - Implement rules for Server Tick Lag (`ServerTickLagRule`), Client Frame Drops (`ClientFrametimeDropRule`), Memory Pressure & GC Pauses (`MemoryPressureAndGcRule`), and Mod CPU Dominance (`ModHotspotDominanceRule`).
  - Require every `DiagnosticFinding` to provide:
    1. A short title and plain-language explanation.
    2. Concrete measured evidence records (`DiagnosticEvidence`) comparing measured values against budgets/thresholds.
    3. Explicit confidence rating (`HIGH`, `MEDIUM`, `LOW`).
    4. Actionable recommendations with step-by-step verification steps and known limitations.
  - Automatically rank findings by severity descending, followed by confidence.
- **Consequences:**
  - The analysis logic is pure Java, isolated in `:core`, and 100% testable without Swing or Minecraft dependencies.
  - Recommendations are verifiable and safe, empowering users to test whether their changes actually helped.
  - Healthy sessions produce zero false-positive findings.

---

## ADR 010: Distinct Chunk Lifecycle Event Hooks & Worker Queue Monitoring

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  "Chunk lag" is one of the most ambiguous performance complaints in Minecraft modpacks. It conflates four distinct phenomena: 1) fresh terrain and structure generation, 2) disk loading of previously explored chunks, 3) NBT serialization and saving to storage, and 4) asynchronous worker thread pool saturation. Treating these as a single metric prevents users from fixing the actual bottleneck.
- **Decision:**
  - Hook into `ChunkEvent.Load` and evaluate `event.isNewChunk()` on the server to separate new world generation from disk reads.
  - Hook into `ChunkDataEvent.Save` to track disk write frequency.
  - Interrogate `ServerChunkCache.getPendingTasksCount()` on server tick to directly measure asynchronous worker queue backlog.
  - Implement `WorldGenAndChunkRule` in `:core` to diagnose whether bottlenecks stem from worker queue exhaustion or disk I/O flush latency.
- **Consequences:**
  - Users receive distinct, actionable advice (e.g. pre-generating with Chunky for new generation vs moving to an SSD or adjusting auto-save for disk writes).
  - Measurement is non-invasive and incurs near-zero overhead by tracking atomic event counters.

---

## ADR 011: Minecraft Startup and Loading Time Diagnostics & Attribution

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  Players with large modpacks often experience excessively long startup times (several minutes to reach the main menu). However, identifying which mod causes the delay is difficult because mod loaders execute initialization concurrently and sequentially across multiple lifecycle stages without an easy breakdown.
- **Decision:**
  - Capture the exact process spawn time from the OS/launcher via `RuntimeMXBean.getStartTime()`.
  - Record the lifecycle milestones: JVM Bootstrap, Mod Construction (`FMLConstructModEvent`), Common Setup (`FMLCommonSetupEvent`), Client Resource Reload (`RegisterClientReloadListenersEvent`), and Main Menu Ready (`TitleScreen`).
  - Run a lightweight Java Flight Recorder session (`boot-recording`) during startup to measure CPU time per mod and attribute top startup hotspot methods.
  - Cache the generated `StartupReport` on the mod side and transmit it immediately when the desktop app connects.
  - Add an auto-listener in `:desktop` to detect Minecraft launch immediately and display a live startup stopwatch.
  - Add `StartupDelayRule` in `:core` to flag startups exceeding 45 seconds and attribute the dominating mods.
- **Consequences:**
  - Works seamlessly whether the desktop app is opened before or after Minecraft starts.
  - Accurately attributes slow startup without requiring custom bytecode transformer agents.
  - Near-zero overhead during startup.

---

## ADR 012: Repeatable Benchmarking & A/B Statistical Comparison

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  Observational performance monitoring cannot reliably determine if a mod or configuration change improved performance, because player movement, viewing angles, and spontaneous game events vary wildly between sessions. True A/B performance verification requires automated, repeatable tests.
- **Decision:**
  - Implement automated scenario runners in `:neoforge`:
    - `FLIGHT_WAYPOINT`: Automatically navigates player/camera position smoothly along a fixed 3D vector, guaranteeing identical chunk mesh loading and GPU draw calls across repeated runs.
    - `IDLE_STATIONARY`: Locks camera position and rotation for stationary simulation testing.
    - Fixed Anchor & Deterministic Orientation: Standardizes start location and locks camera to North (yaw 0.0°) and level pitch (0.0°). Automatically saves and restores original player position upon completion or cancellation.
    - Pre-flight Corridor Generation Option: Allows pre-generating chunks along the flight corridor during warmup, guaranteeing that repeated runs test identical chunk loading rather than terrain generation.
    - Weather & Lighting Normalization: Sets noon time (`6000L`) and clears weather during tests.
  - Use a high-precision dual-clock timer (`System.nanoTime()` + tick counter) with an initial 5-second warm-up phase to eliminate JVM JIT compile hitches.
  - Compute percentiles including 1% Lows and 0.1% Lows (stutters) alongside average FPS and MSPT percentiles (p50/p95/p99).
  - Implement a pure domain comparison engine (`BenchmarkComparison`) in `:core` that calculates percentage deltas, checks scenario and seed comparability, and assigns objective improvement or regression verdicts.
- **Consequences:**
  - Users can objectively measure whether an optimization mod, shader pack, or config adjustment helped or hurt performance.
  - Automated flight eliminates human movement inconsistency.
  - Works safely in any world without altering blocks or saving corrupt state.

---

## ADR 013: Session History SQLite Storage and Standalone Report Export

- **Date:** 2026-11-16
- **Status:** Accepted
- **Context:**
  Modlens users test performance across multiple Minecraft restarts, modpack iterations, and config tweaks. Without local persistence, diagnostic history and benchmark results vanish when the desktop app is closed. Additionally, users need a way to share performance analyses with mod developers or community discords without requiring others to install Modlens.
- **Decision:**
  - Embed SQLite storage via `org.xerial:sqlite-jdbc` exclusively in the `:desktop` application, keeping the database at `~/.modlens/modlens.db`.
  - Maintain a zero-dependency footprint on the Minecraft mod side: `:neoforge` and `:core` do not depend on SQLite or JDBC, ensuring the mod JAR remains ultra-lightweight (< 250 KB) without native binaries.
  - Automatically persist session metadata, diagnostic findings, and completed benchmark runs.
  - Reload historical benchmark runs and recent sessions automatically upon desktop launch.
  - Implement `ReportExporter` to generate self-contained, standalone HTML reports (with modern dark-mode responsive styling) and Markdown documents capturing full environment details, telemetry summaries, startup waterfalls, diagnostic findings with evidence, and benchmark histories.
- **Consequences:**
  - Complete history is preserved across Minecraft and desktop application restarts.
  - Users can export and share diagnostic reports instantly with one click.
  - Zero performance impact or binary overhead on the Minecraft client/server process.

---

## ADR 014: Safe Mod File Management, Process Locking, and Persistent Disabled Tracking

- **Date:** 2026-11-17
- **Status:** Accepted
- **Context:**
  Users iteratively test different mods to isolate performance bottlenecks and resolve modpack issues. Manually managing files in the filesystem by toggling `.jar` extensions is error-prone. Crucially, on Windows and modern operating systems, modifying or renaming mod JAR files while Minecraft is running can lead to file lock exceptions, game crashes, and file corruption. Furthermore, users need an audit trail showing when each mod was last disabled.
- **Decision:**
  - Implement a dedicated Mod Management subsystem within `:desktop` (`com.modlens.desktop.mods`).
  - Scan for both enabled (`*.jar`) and disabled (`*.jar.disabled`) files, following the industry-standard naming format across Prism Launcher, CurseForge, and MultiMC.
  - Implement strict process safety checks (`ModFileManager.isMinecraftRunning`):
    - Verify active WebSocket IPC connection state and OS process PID liveness.
    - If Minecraft is active, disable all toggle buttons and display a prominent lock badge (`🔒 LOCKED: Minecraft is running (PID ...)`).
    - Hard-reject modification attempts in backend methods if Minecraft is running.
  - Persist mod state history and timestamps in SQLite (`mod_state_history` table with `instance_dir`, `base_name`, `is_enabled`, `last_disabled_at_ms`, and `last_enabled_at_ms`).
  - Maintain persistent "Last Disabled" timestamps across re-enabling cycles.
  - Prevent self-disabling of the Modlens mod JAR (`modlens-*.jar`) to ensure diagnostic connectivity is preserved.
  - Auto-discover popular launcher instance directories (Prism Launcher, CurseForge, Modrinth, and `.minecraft`) and remember user directory selections in SQLite `app_settings`.
- **Consequences:**
  - Users can enable and disable mods with a single click or double-click from within the desktop app.
  - Impossible to corrupt mod files while the game is running due to proactive UI locking and backend safety verification.
  - Full audit trail showing when mods were disabled and modified.




