# Modlens Architecture

This document describes the architectural foundation, module boundaries, and design decisions for **Modlens**.

---

## 1. System Overview

Modlens is designed from day one as a decoupled, multi-module system. It separates pure diagnostic domain models and analysis logic from game-engine and mod-loader specifics.

```
                    +---------------------------+
                    |    Desktop Application    | (Compose Desktop / UI)
                    |     (Future Phase 1+)     |
                    +-------------+-------------+
                                  |
                                  | Localhost IPC (WebSocket / JSON)
                                  v
+---------------------------------------------------------------+
|                       Minecraft Process                       |
|                                                               |
|   +-------------------------------------------------------+   |
|   |                  :neoforge Module                     |   |
|   |  - Mod Entry Point (@Mod("modlens"))                  |   |
|   |  - NeoForge 1.21.1 Event Listeners                    |   |
|   |  - Engine Telemetry Collectors                        |   |
|   +---------------------------+---------------------------+   |
|                               |                               |
|                               v depends on                    |
|   +-------------------------------------------------------+   |
|   |                    :core Module                       |   |
|   |  - Metric Models (MetricSample, MetricType)           |   |
|   |  - Environment Metadata (EnvironmentInfo)             |   |
|   |  - Telemetry Batching (TelemetryBatch)                |   |
|   |  - Diagnostic Models (Finding, Severity, Confidence)  |   |
|   |  - Zero Minecraft or Loader Dependencies              |   |
|   +-------------------------------------------------------+   |
+---------------------------------------------------------------+
```

---

## 2. Module Responsibilities

### `:core`
- **Language & Runtime:** Pure Java 21 library (`java-library`).
- **Dependencies:** Strictly standard library and JUnit 5 for tests. **Zero Minecraft, Forge, NeoForge, or Fabric dependencies.**
- **Purpose:** 
  - Provides canonical data transfer objects (DTOs) for metric samples, runtime environment descriptors, and diagnostic findings.
  - Serves as the shared language between the game mod and future desktop / reporting tools.
  - Houses deterministic diagnostic rules and analysis calculations in subsequent phases.

### `:neoforge`
- **Language & Runtime:** Java 21, compiled against Minecraft 1.21.1 and NeoForge 21.1.266 using ModDevGradle 2.0.148.
- **Dependencies:** `:core` (via `implementation` and `jarJar`), official Mojang mappings via Parchment (2024.11.17).
- **Purpose:**
  - Implements the NeoForge mod lifecycle (`@Mod("modlens")`, `FMLCommonSetupEvent`).
  - Adapts Minecraft game-loop hooks, server ticks, client render frames, and chunk generation events into `:core` metric samples.
  - Bundles `:core` into the mod JAR using NeoForge's Jar-in-Jar (`jarJar`) specification.

---

## 3. Classloading and Packaging Strategy

One common pitfall in multi-module Minecraft modding is the difference between production JARs and IDE/Gradle development runs:

1. **Production Distribution (`jarJar`):**
   - ModDevGradle packages `:core` inside `META-INF/jarjar/com.modlens.core-<version>.jar` inside the main mod artifact.
   - NeoForge's Jar-in-Jar dependency locator discovers and loads the bundled library in isolated module layers at game startup.

2. **Development Runs (`sourceSet` binding):**
   - In development runs (`runClient`, `runServer`), ModLauncher executes against un-packaged class files.
   - We explicitly register both `:neoforge`'s main source set and `:core`'s main source set into ModDevGradle's `mods` container:
     ```kotlin
     mods {
         create(modId) {
             sourceSet(sourceSets.main.get())
             sourceSet(project(":core").extensions.getByType<SourceSetContainer>()["main"])
         }
     }
     ```
   - This ensures seamless development execution without requiring manual JAR assembly between edits.

---

## 4. Telemetry Data Model

All telemetry collected by Modlens adheres to strict structural integrity:
- **Immutability:** Data transfer objects are implemented as Java 21 records (`MetricSample`, `EnvironmentInfo`, `TelemetryBatch`).
- **Input Validation:** Non-finite values (`Double.NaN`, `Infinity`), null references, and negative timestamps are rejected at instantiation time.
- **Metric Definitions:** Every metric has an explicit `MetricType` with a documented unit (e.g. `FPS`, `FRAME_TIME_NS`, `TICK_TIME_MS`, `HEAP_USED_BYTES`).
- **Batching:** Metrics are queued and batched into `TelemetryBatch` objects containing session IDs and environment metadata before being dispatched over localhost IPC.

---

## 5. Coding and Package Conventions

- Base Group ID: `com.modlens`
- Core Package: `com.modlens.core.*`
  - `com.modlens.core.model`: Data records and enums
- NeoForge Package: `com.modlens.neoforge.*`
  - `com.modlens.neoforge`: Mod entry point and lifecycle
