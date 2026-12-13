plugins {
    id("net.neoforged.moddev.legacyforge") version "2.0.148"
}

base.archivesName.set("modlens-forge-1.20.1")
java.toolchain.languageVersion.set(JavaLanguageVersion.of(17))

legacyForge {
    enable {
        forgeVersion = "1.20.1-47.3.0"
        setDisableRecompilation(true)
    }
    runs {
        create("client") { client() }
        create("server") {
            server()
            programArgument("nogui")
        }
    }
    mods { create("modlens") { sourceSet(sourceSets.main.get()) } }
}

sourceSets.main {
    java.srcDir("../core/src/main/java")
    java.srcDir("../shared/src/main/java")
}

dependencies {
    implementation("org.java-websocket:Java-WebSocket:1.5.7")
    "additionalRuntimeClasspath"("org.java-websocket:Java-WebSocket:1.5.7")
    jarJar("org.java-websocket:Java-WebSocket:1.5.7")
}
tasks.jar { manifest.attributes("Implementation-Version" to project.version) }

val replaceProperties = listOf("mod_id", "mod_name", "mod_license", "mod_version", "mod_description", "mod_authors")
    .associateWith { property(it) as String }

tasks.processResources {
    inputs.properties(replaceProperties)
    filesMatching("META-INF/mods.toml") { expand(replaceProperties) }
}
