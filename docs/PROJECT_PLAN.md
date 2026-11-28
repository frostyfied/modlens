# Modlens — Project Plan

**Initial target:** NeoForge  
**Minecraft version:** 1.21.1  
**Initial development platform:** Windows-friendly, with a cross-platform architecture  
**Long-term goal:** A desktop application and Minecraft integration mod that diagnose modpack performance problems and help users understand and fix them.

---

## 1. Product vision

Modlens helps players and modpack creators find out *why* a modpack performs poorly.

It should investigate issues such as:

- Low FPS, poor frame times, and stuttering
- Low TPS / high MSPT on integrated or dedicated servers
- Slow chunk generation, loading, and saving
- High CPU usage and expensive Java methods
- Excessive memory use, allocations, and garbage-collection pauses
- Slow startup and mod initialization
- Entity, block-entity, rendering, and world-generation hotspots
- Mod compatibility problems and suspicious interactions

The product must do more than display metrics. It should explain likely causes, show the evidence behind each finding, state how confident it is, and suggest safe next steps.

**Important:** A mod appearing in a slow stack trace does not automatically prove that the mod is the root cause. Attribute findings carefully and distinguish direct evidence, correlation, and hypotheses.

## 2. Initial scope and decisions

### Loader and Minecraft version

- Implement **NeoForge first**.
- Target **Minecraft 1.21.1** for the first working prototype.
- Keep loader-specific code behind interfaces so Fabric and other loaders can be added later.
- Do not build multi-loader support into the first milestone.
- Use the Java version required by Minecraft 1.21.1 (Java 21).
- Before choosing NeoForge, Gradle, or mapping/plugin versions, verify the current official documentation and the supported versions for Minecraft 1.21.1. Do not invent or blindly copy version numbers.

### Product shape

The long-term product has two main parts:

1. **Desktop application**
   - Detect Minecraft instances and running game processes.
   - Display live metrics and diagnostic findings.
   - Start and stop profiling sessions.
   - Run controlled benchmarks.
   - Compare sessions and export reports.

2. **Minecraft integration mod (NeoForge)**
   - Collect Minecraft-specific metrics and events.
   - Identify the Minecraft version, loader, and installed mods.
   - Send telemetry to the desktop application over a local connection.
   - Keep collection lightweight and avoid blocking the game thread.

A shared core/analysis layer should sit between the UI and data sources.

### Users and experience

Support two levels of experience:

- **Beginner mode:** plain-language explanations, clear severity, practical suggestions, and minimal jargon.
- **Advanced mode:** detailed metrics, profiling data, method/class attribution, configuration details, and raw evidence.

### Operating principles

- Local-first: performance data stays on the user's machine unless the user explicitly exports or shares it.
- No automatic mod/config changes. Ask for permission before changing anything.
- Profiling and heavier diagnostics are opt-in.
- Show monitoring overhead where possible.
- Every important finding should include evidence, confidence, and limitations.
- Do not promise that one benchmark represents every world or play style.
- Never silently delete, overwrite, or modify a user's world or modpack.

## 3. Proposed architecture

Keep the initial implementation small, but establish boundaries that will allow it to grow.

```text
Modlens
|
+-- Desktop application
|   +-- Instance/process detection
|   +-- Live dashboard
|   +-- Profiling controls
|   +-- Benchmark controls
|   +-- Findings and recommendations
|   +-- Session history and reports
|
+-- Local communication layer
|   +-- Localhost-only WebSocket server/client
|   +-- Session authentication token
|   +-- Versioned message protocol
|
+-- Core
|   +-- Shared data models
|   +-- Session management
|   +-- Telemetry ingestion
|   +-- Mod/class metadata
|
+-- Minecraft integration
|   +-- Common loader-independent API
|   +-- NeoForge 1.21.1 implementation
|   +-- Minecraft event and metric collectors
|
+-- Profiler adapters
|   +-- Java Flight Recorder (JFR)
|   +-- Optional Spark integration
|   +-- Future async-profiler integration
|
+-- Analysis engine
|   +-- FPS/frame-time analysis
|   +-- Tick/MSPT analysis
|   +-- Chunk generation/loading/saving analysis
|   +-- Memory and GC analysis
|   +-- Startup and compatibility analysis
|
+-- Benchmark engine
+-- Recommendation engine
+-- Local database and report export
```

### Suggested initial technology choices

Treat these as starting recommendations, not immutable requirements. Check compatibility before adding dependencies.

- Minecraft integration: Java, NeoForge, Minecraft 1.21.1
- Desktop application: Kotlin + Compose Desktop, or another well-justified desktop UI framework
- Build: Gradle, preferably Kotlin DSL
- Communication: WebSocket over loopback/local host
- Initial message format: JSON with an explicit protocol version
- Profiling foundation: Java Flight Recorder (JFR)
- Optional Minecraft profiler source: Spark, if compatible and useful
- Local storage: SQLite, but it can wait until session history is implemented
- Tests: JUnit 5 and focused integration tests

Do not introduce every proposed technology immediately. Prefer the smallest set that can deliver the first end-to-end prototype.

## 4. Telemetry and performance safety

### Lightweight collection

The first collector should aim to capture:

- Minecraft version, NeoForge version, Java version, and installed mod IDs/versions
- Client frame rate and frame-time measurements, where a reliable hook is available
- Server tick duration / MSPT and TPS, where available
- Heap usage and maximum heap
- Garbage-collection activity and pause durations
- Basic CPU and process information when available
- Relevant entity, block-entity, and loaded-chunk counts where safe to collect

Be precise about what each metric means. Do not label a metric as GPU usage, chunk-generation time, or server TPS unless the measurement actually supports that claim.

### Collection design

- Never perform disk I/O, network I/O, expensive stack processing, or report generation on the Minecraft main thread.
- Use a bounded queue and a background worker for telemetry.
- Define what happens when the queue is full: aggregate or drop low-priority samples rather than allowing unbounded memory growth.
- Keep timestamps and durations in a consistent unit.
- Include session IDs and protocol versions in messages.
- Make collection configurable and measure its overhead.

### Local communication security

- Bind communication to loopback only; do not expose an unauthenticated public server.
- Generate a per-session random token and require it for connections.
- Validate incoming message types, sizes, and protocol versions.
- Handle disconnects and reconnects safely.
- Do not accept commands that modify the modpack or world in the initial prototype.

## 5. Attribution and diagnostic quality

The analysis engine should eventually map profiled classes and methods to the mod that owns them.

Consider:

- Mod metadata and declared mod IDs
- Class/package ownership
- Stack traces and sampled execution time
- Self time versus inclusive time
- Calls that cross mod boundaries
- Shared libraries and loader code
- Asynchronous worker threads

A single stack frame is not always enough to assign blame. A mod may call another mod or a shared library, and work may run on background threads.

Each finding should contain:

- A short title and plain-language explanation
- The affected metric and measured value
- Time window and test/session context
- Supporting evidence (for example, sampled methods or event timings)
- Suspected mod(s), if attribution is defensible
- Confidence level: high, medium, or low
- Alternative explanations and limitations
- Suggested next action
- A way to verify whether the suggested change helped

Start with deterministic, explainable rules. AI may later help explain findings, but must not invent evidence or replace the measurement/analysis layer.

## 6. Important diagnostic categories

Keep these categories separate in both the data model and user interface.

### Client performance
- Frame-time distribution, not just average FPS
- Stutters and frame-time spikes
- CPU-side rendering work
- GPU bottlenecks, only when reliable platform-specific telemetry is available
- Resource loading and shader compilation, where measurable

### Server performance
- Tick duration and MSPT percentiles
- Entity and block-entity ticking
- Scheduled ticks and block updates
- Modded server tasks and background work

### World generation and chunk performance
Do not treat all chunk delays as the same problem. Separate:
- Terrain generation
- Biome and feature placement
- Structure generation
- Chunk loading and deserialization
- Chunk saving and disk I/O
- Task scheduling, worker saturation, and generation queues

### Memory
- Heap occupancy and growth
- Allocation rate, when available
- Garbage-collection frequency and pause time
- Memory pressure and possible leaks
- Native memory only when a suitable measurement source exists

### Startup and compatibility
- Mod initialization timing
- Slow resource/data loading
- Missing dependencies and version mismatches
- Known incompatibilities, with source/version information

## 7. Benchmark strategy

Automated benchmarks should be repeatable and should not damage a user's real world.

Potential scenarios:

1. Startup and initial load
2. Idle client
3. Fixed movement/exploration route
4. Rendering-heavy scene
5. Entity-heavy scene
6. Redstone/block-entity-heavy scene
7. Controlled world-generation test
8. Memory and longer-duration stability test

Benchmark requirements:

- Use a disposable test world or a clearly isolated test area.
- Record Minecraft/NeoForge versions, mod list, configs where practical, JVM arguments, hardware, world seed, and test settings.
- Control warm-up and test duration.
- Repeat runs when practical and show variance.
- Report useful percentiles, not only averages.

Potential results include:
- Average FPS and 1% low
- Frame-time p50/p95/p99
- Average MSPT and MSPT p95/p99
- Chunk-generation time percentiles
- Peak heap usage
- GC pause totals and percentiles

Clearly label workload-specific results and avoid presenting them as universal performance guarantees.

## 8. Development roadmap

Build one complete, small vertical slice before expanding into every diagnostic category.

### Phase 0 — Project foundation [COMPLETED]

- [x] Create a Gradle multi-module repository with Kotlin DSL.
- [x] Add a concise README, architecture specification, ADRs, and this project plan.
- [x] Establish Java 21 toolchain configuration.
- [x] Add a NeoForge 1.21.1 development environment using verified official setup instructions (ModDevGradle 2.0.148, NeoForge 21.1.266).
- [x] Create shared core interfaces and data models in an isolated `:core` module.
- [x] Add basic automated tests with JUnit 5.
- [x] Configure Jar-in-Jar bundling and dev sourceSet resolution for `:core`.
- [x] Ensure a clean build and verify in-engine mod loading via development runs.

**Exit condition:** A minimal NeoForge 1.21.1 mod builds and launches in a development client. *(Achieved: Mod initialized and verified on 2026-11-16)*

### Phase 1 — End-to-end telemetry prototype [COMPLETED]

- [x] Detect Minecraft version, NeoForge version, and installed mods via `ModList.get().getMods()`.
- [x] Collect a small set of reliable metrics (Server MSPT & TPS, Client FPS, JVM Heap Used/Max, Loaded Chunks, Entity count).
- [x] Implement the local authenticated communication channel (`ModlensLocalServer` with ephemeral port, UUID auth token, and `modlens-session.json` discovery file).
- [x] Build non-blocking ring buffer (`TelemetryBuffer`) with drop-oldest overflow policy to insulate the game loop.
- [x] Create a minimal desktop dashboard (`:desktop`) using modern dark FlatLaf UI.
- [x] Display incoming telemetry, connection status, metrics cards, and searchable mod list.
- [x] Add auto-discovery, connect/disconnect controls, and automated end-to-end integration tests.

**Exit condition:** The desktop application displays live data from a running NeoForge 1.21.1 instance without noticeable gameplay impact. *(Achieved: End-to-end verified on 2026-11-16)*

### Phase 2 — JFR profiling [COMPLETED]

- [x] Add controlled JFR recording start/stop via `JfrController` in `:neoforge`.
- [x] Store `.jfr` recording dumps in `<gameDir>/modlens-profiles/` with session metadata.
- [x] Parse CPU execution samples (`jdk.ExecutionSample`) and GC pause events (`jdk.GarbageCollection`) using Java 21's native `jdk.jfr.consumer` in `:core`.
- [x] Implement `ModAttributor` to map executed classes and methods to owning mod IDs (`minecraft`, `neoforge`, `jvm`, or third-party mods).
- [x] Build interactive "CPU Profiler & Hotspots" tab in `:desktop` with recording controls, top-hotspot method table, mod CPU breakdown, and GC impact summaries.
- [x] Add automated unit and integration tests verifying JFR recording, parsing, attribution, and IPC control end-to-end.

**Exit condition:** A user can record a session and inspect a useful first profiling report. *(Achieved: Verified end-to-end on 2026-11-16)*

### Phase 3 — First diagnostic findings

- [x] Implement deterministic server tick analysis (`ServerTickLagRule`) detecting MSPT > 50ms and correlating with mod hotspots.
- [x] Implement client frame-time analysis (`ClientFrametimeDropRule`) evaluating FPS, 5th percentile lows, and render stutters.
- [x] Implement memory pressure and GC diagnostics (`MemoryPressureAndGcRule`) evaluating heap saturation (>85%) and pause durations (>100ms).
- [x] Implement mod CPU dominance diagnostics (`ModHotspotDominanceRule`) detecting third-party mods monopolizing >18% of CPU time.
- [x] Map profiled classes to mod ownership with explicit confidence levels (`HIGH`, `MEDIUM`, `LOW`).
- [x] Provide concrete supporting evidence cards (measured value vs target budget).
- [x] Add actionable, explainable recommendations with step-by-step verification instructions and caveats.
- [x] Build interactive "Diagnostic Findings" tab in `:desktop` with card renderer, category filters, and detail inspector.
- [x] Add automated unit and integration tests covering rules, statistical summaries, ranking, and zero false positives on clean runs.

**Exit condition:** The app can produce at least one defensible finding from a real test session. *(Achieved: Verified end-to-end on 2026-11-16)*

### Phase 4 — Chunk and world-generation diagnostics

- [x] Investigate official NeoForge 1.21.1 chunk lifecycle hooks (`ChunkEvent.Load`, `ChunkDataEvent.Save`, `ChunkEvent.Unload`, `ServerChunkCache`).
- [x] Measure distinct generation stages: newly generated chunks (`isNewChunk()`) vs storage loading (`!isNewChunk()`).
- [x] Measure disk serialization and save overhead via `ChunkDataEvent.Save`.
- [x] Measure chunk worker thread queue backlog via `ServerChunkCache.getPendingTasksCount()`.
- [x] Implement deterministic world generation rule (`WorldGenAndChunkRule`) in `:core` diagnosing queue saturation and disk I/O bottlenecks.
- [x] Surface pending chunk task metrics in Live Telemetry Stream and desktop top metrics cards.
- [x] Add automated unit and integration tests verifying chunk metric aggregation and diagnostic rule triggers.

**Exit condition:** The app can distinguish at least some different causes of slow chunk availability, rather than reporting one ambiguous “chunk lag” metric. *(Achieved: Verified on 2026-11-16)*

### Phase 4.5 — Minecraft Startup & Loading Time Diagnostics [COMPLETED]

- [x] Track exact JVM process spawn timestamp via `ManagementFactory.getRuntimeMXBean().getStartTime()`.
- [x] Automatically capture startup lifecycle phase durations: JVM Bootstrap, Mod Construction (`FMLConstructModEvent`), Common Setup (`FMLCommonSetupEvent`), Client Resource Reload (`RegisterClientReloadListenersEvent`), and Main Menu Ready (`TitleScreen`).
- [x] Launch low-overhead boot JFR CPU sampling during initialization to attribute CPU execution to specific mods.
- [x] Cache startup report in `:neoforge` so late-connecting desktop clients receive complete boot metrics upon handshake.
- [x] Implement desktop auto-listener polling loop to detect Minecraft process spawn and show live boot elapsed time.
- [x] Build dedicated "Startup & Loading" tab in `:desktop` with waterfall phase breakdown and slowest startup mods table.
- [x] Add deterministic `StartupDelayRule` in `:core` diagnosing startups exceeding 45s and attributing dominating mods.
- [x] Add automated unit and integration tests verifying startup metrics, IPC delivery, and diagnostic rule evaluation.

**Exit condition:** A user can launch the desktop app first, launch Minecraft, observe live boot timing, and inspect an attributed phase and mod breakdown once the main menu appears. *(Achieved: Verified on 2026-11-16)*

### Phase 5 — Repeatable benchmarks [COMPLETED]

- [x] Standardize benchmark scenarios: Stationary Simulation Baseline, Automated Waypoint Flight, World-Gen Stress, and Manual Custom Gameplay.
- [x] Implement in-engine `BenchmarkRunner` with warm-up (JIT settling) and measured duration phases.
- [x] Implement automated camera/player navigation for reproducible 3D waypoint flights.
- [x] Record comprehensive statistical metrics: Average FPS, 1% Lows, 0.1% Lows, MSPT percentiles (p50, p95, p99), peak heap, and world seed/location metadata.
- [x] Build A/B Comparison engine (`BenchmarkComparison`) in `:core` computing deltas, statistical percentages, verdict outcomes, and compatibility caveats.
- [x] Build interactive "Repeatable Benchmarks" tab in `:desktop` with scenario controls, live progress countdown, history log, and side-by-side A/B comparison studio.
- [x] Add automated unit and integration tests verifying percentile calculations, A/B verdicts, and IPC benchmark messaging.

**Exit condition:** Users can run a documented benchmark twice and understand how comparable the results are. *(Achieved: Verified on 2026-11-16)*

### Phase 6 — Product expansion [PARTIAL]

- [ ] Beginner and advanced views
- [x] Session history and SQLite storage (`DatabaseManager` in `:desktop` persisting sessions, diagnostic findings, and benchmark runs into `~/.modlens/modlens.db`)
- [x] Report export (`ReportExporter` generating self-contained HTML and Markdown performance diagnostics reports)
- [x] Safe Mod Management & File Toggling (Listing `.jar` and `.jar.disabled`, auto-detecting Prism/CurseForge/Modrinth/`.minecraft` instances, process safety locks when Minecraft is running, persistent "Last Disabled" timestamps in SQLite)
- [ ] More analysis categories
- [ ] Optional Spark integration
- [ ] Additional Minecraft versions
- [ ] Fabric and other loader support
- [ ] Platform-specific GPU/native profiling where justified
- [ ] Packaging, update strategy, documentation, and release testing

## 9. First milestone: what to build now

Do not attempt to implement the entire roadmap in the first coding session.

The first milestone is deliberately small:

1. A clean Gradle project that targets NeoForge and Minecraft 1.21.1.
2. A minimal mod that launches and logs its identity/version.
3. A loader-independent core module.
4. A small, documented telemetry message model.
5. A basic local communication proof of concept, if it can be added without destabilizing the initial mod.
6. Automated tests for core models and protocol serialization.

The desktop app can initially be a tiny shell or be deferred until the mod and core build reliably. Prefer a working vertical slice over a large amount of generated placeholder code.

## 10. Repository structure proposal

Adapt this to the actual Gradle setup and avoid creating empty modules without a purpose.

```text
modlens/
├── desktop/                    # Desktop UI (later/early prototype)
├── core/                       # Loader-independent models and APIs
├── minecraft-agent/
│   ├── common/                 # Loader-independent integration contracts
│   └── neoforge/                # NeoForge 1.21.1 implementation
├── profiler-adapters/
│   └── jfr/
├── analysis-engine/
├── benchmark-engine/
├── recommendation-engine/
├── database/                   # Add when persistence is needed
├── docs/
│   ├── PROJECT_PLAN.md
│   ├── ARCHITECTURE.md
│   └── DECISIONS.md
├── settings.gradle.kts
├── build.gradle.kts
└── README.md
```

## 11. Definition of done for every feature

A feature is not complete merely because it compiles.

For each feature:

- Explain what it measures or does.
- Document its limitations.
- Add tests for core logic.
- Verify it against a real NeoForge 1.21.1 instance when applicable.
- Check that it does not block the game thread.
- Check failure/disconnection behavior.
- Record any profiling overhead.
- Update documentation and the project plan.

## 12. Guidance for AI-assisted development

- Work in small, reviewable steps.
- Inspect the existing repository before changing it.
- Do not overwrite user files or make destructive changes.
- Do not invent library versions, APIs, event names, or configuration options. Verify them in official documentation or source code.
- Prefer official NeoForge documentation and the Minecraft 1.21.1-compatible MDK as the source of truth.
- Explain important architectural choices before making broad changes.
- Keep loader-specific implementation out of the core module.
- Do not add speculative abstractions or unnecessary dependencies.
- Run the relevant Gradle tasks and tests after each meaningful change.
- Report exactly what was created, changed, tested, and what remains unverified.
- If a requirement is unclear, ask one focused question rather than making a risky assumption.

---

## Initial success criteria

The first meaningful success is not a giant dashboard. It is this:

**A clean NeoForge 1.21.1 mod runs, sends a small amount of reliable telemetry to a local desktop process, and the desktop process displays it.**

Once that works reliably and with low overhead, add profiling, attribution, diagnostics, and benchmarks incrementally.
