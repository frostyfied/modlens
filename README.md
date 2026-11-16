# Modlens

**Modlens** is a performance diagnostic tool and mod for Minecraft that identifies why modpacks experience low FPS, high tick times (MSPT), memory pressure, or world generation lag, and provides actionable, evidence-based recommendations.

---

## Prerequisites

- **Java Development Kit (JDK):** Java 21 LTS (e.g. Eclipse Adoptium Temurin 21)
- **Operating System:** Windows, macOS, or Linux

---

## Project Structure

This repository uses a Gradle multi-module layout configured with Kotlin DSL (`.gradle.kts`):

```text
modlens/
├── core/                       # Loader-independent domain models and diagnostic interfaces
│   └── src/
│       ├── main/java/          # MetricSample, TelemetryBatch, EnvironmentInfo, etc.
│       └── test/java/          # JUnit 5 unit tests
├── neoforge/                   # Minecraft 1.21.1 NeoForge mod integration
│   └── src/
│       └── main/
│           ├── java/           # ModlensMod (@Mod("modlens")) entry point
│           └── resources/      # neoforge.mods.toml mod metadata
├── docs/                       # Architecture notes and specifications
│   ├── ARCHITECTURE.md         # Detailed module and classloading architecture
│   ├── DECISIONS.md            # Architecture Decision Records (ADRs)
│   └── PROJECT_PLAN.md         # Product roadmap and phase specifications
├── build.gradle.kts            # Root build script
├── settings.gradle.kts         # Multi-module settings and plugin repositories
├── gradle.properties           # Centralized dependency and mod versions
└── README.md                   # Project documentation
```

---

## Building and Testing

### 1. Build Entire Project
Compiles the core library, decompiles and patches Minecraft 1.21.1 with NeoForge, runs unit tests, and packages the mod JAR:
```bash
# Windows
.\gradlew.bat build

# Linux / macOS
./gradlew build
```
The output JAR is generated at `neoforge/build/libs/modlens-<version>.jar` with the `:core` dependency bundled inside (`jarJar`).

### 2. Run Automated Tests
Runs unit tests for the core domain models and validation rules:
```bash
.\gradlew.bat test
```

### 3. Launch the Minecraft Development Client
Launches the Minecraft 1.21.1 development client with Modlens loaded:
```bash
.\gradlew.bat :neoforge:runClient
```

### 4. Launch the Minecraft Development Server
Launches a dedicated headless test server:
```bash
.\gradlew.bat :neoforge:runServer
```

---

## Roadmap

- **Phase 0 (Completed):** Project Foundation — Multi-module Gradle build, verified NeoForge 1.21.1 setup, pure core domain models, minimal mod entry point, automated unit tests.
- **Phase 1 (Next):** Telemetry & Local Communication — Game-loop metrics collection (FPS, frame times, MSPT, heap usage) and local authenticated WebSocket communication with desktop application.
- **Phase 2:** Profiling Foundation — Java Flight Recorder (JFR) capture and hotspot analysis.
- **Phase 3:** Diagnostic Engine — Root-cause attribution, confidence scoring, and recommendations.

For full specifications, refer to [ARCHITECTURE.md](file:///D:/Projects/modlens/docs/ARCHITECTURE.md) and [PROJECT_PLAN.md](file:///D:/Projects/modlens/docs/PROJECT_PLAN.md).
