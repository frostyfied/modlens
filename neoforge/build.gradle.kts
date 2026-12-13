plugins {
    `java-library`
    id("net.neoforged.moddev") version "2.0.148"
}

val modId = property("mod_id") as String
val neoVersion = property("neo_version") as String
val parchmentMinecraftVersion = property("parchment_minecraft_version") as String
val parchmentMappingsVersion = property("parchment_mappings_version") as String

base {
    archivesName.set(modId)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

neoForge {
    version = neoVersion

    parchment {
        minecraftVersion = parchmentMinecraftVersion
        mappingsVersion = parchmentMappingsVersion
    }

    runs {
        create("client") {
            client()
            systemProperty("neoforge.enabledGameTestNamespaces", modId)
        }
        create("server") {
            server()
            programArgument("--nogui")
            systemProperty("neoforge.enabledGameTestNamespaces", modId)
        }
        create("gameTestServer") {
            type = "gameTestServer"
            systemProperty("neoforge.enabledGameTestNamespaces", modId)
        }
    }

    mods {
        create(modId) {
            sourceSet(sourceSets.main.get())
            sourceSet(project(":core").extensions.getByType<SourceSetContainer>()["main"])
        }
    }
}

dependencies {
    implementation(project(":core"))
    jarJar(project(":core"))

    implementation("org.java-websocket:Java-WebSocket:1.5.7")
    jarJar("org.java-websocket:Java-WebSocket:1.5.7")
    "additionalRuntimeClasspath"("org.java-websocket:Java-WebSocket:1.5.7")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val replaceProperties = mapOf(
    "minecraft_version" to property("minecraft_version"),
    "minecraft_version_range" to property("minecraft_version_range"),
    "neo_version" to property("neo_version"),
    "loader_version_range" to property("loader_version_range"),
    "mod_id" to property("mod_id"),
    "mod_name" to property("mod_name"),
    "mod_license" to property("mod_license"),
    "mod_version" to property("mod_version"),
    "mod_description" to property("mod_description"),
    "mod_authors" to property("mod_authors")
)

tasks.processResources {
    inputs.properties(replaceProperties)

    filesMatching("META-INF/neoforge.mods.toml") {
        expand(replaceProperties)
    }
}

tasks.test {
    useJUnitPlatform()
}
sourceSets.main { java.srcDir("../shared/src/main/java") }
