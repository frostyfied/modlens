plugins {
    application
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

application {
    mainClass.set("com.modlens.desktop.ModlensDesktopApp")
}

dependencies {
    implementation(project(":core"))
    implementation("org.java-websocket:Java-WebSocket:1.5.7")
    implementation("com.formdev:flatlaf:3.8")
    implementation("org.xerial:sqlite-jdbc:3.47.2.0")

    testImplementation(project(":neoforge"))
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    from(rootProject.file("tools/experiments.py"))
    from(rootProject.file("tools/server_pack.py"))
}
