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
  - Register `:core`'s main source set into ModDevGradle's `mods` block (`sourceSet(project(":core").extensions.getByType<SourceSetContainer>()["main"])`) to make classes immediately available in dev runs.
- **Consequences:**
  - Production JAR is completely self-contained.
  - Developer experience during coding and debugging in IDE/Gradle runs is instant.
