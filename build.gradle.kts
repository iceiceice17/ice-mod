import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    // Minecraft 26.1 больше не обфусцирован, поэтому используется Loom без ремапа (как в SkyHanni)
    id("net.fabricmc.fabric-loom") version "1.19.3"
    kotlin("jvm") version "2.4.21"
}

// beta: "ICE Beta 26.3", ice-beta-26.3-v<beta_version>.jar, updates from <site>/beta
// release: "ICE 26.3", ice-26.3-v<release_version>.jar, updates from <site>/release
val iceChannel = (findProperty("ice_channel") as String? ?: "release").lowercase()
require(iceChannel == "beta" || iceChannel == "release") { "ice_channel must be beta or release" }
val iceName = if (iceChannel == "beta") "ICE Beta 26.3" else "ICE 26.3"
// -Pice_pv=true: personal build with the profile viewer (/pv), never published
val icePv = (findProperty("ice_pv") as String? ?: "false").toBoolean()

version = (property("${iceChannel}_version") as String) + (if (icePv) "-pv" + (findProperty("pv_build") as String? ?: "1") else "")
group = property("maven_group") as String

base {
    archivesName.set(if (icePv) "ice-pv-26.3" else if (iceChannel == "beta") "ice-beta-26.3" else "ice-26.3")
}

repositories {
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    implementation("net.fabricmc:fabric-language-kotlin:${property("fabric_kotlin_version")}")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget("25"))
    }
}

tasks.processResources {
    inputs.property("version", project.version)
    inputs.property("channel", iceChannel)
    inputs.property("pv", icePv)
    filesMatching(listOf("fabric.mod.json", "ice-build.properties")) {
        expand("version" to project.version, "name" to iceName, "channel" to iceChannel, "pv" to icePv.toString())
    }
}

tasks.jar {
    from("LICENSE")
}

// Jar name: ice-beta-26.3-v1.0.0.jar / ice-26.3-v1.0.0.jar (same name as on the ICE site, for the updater)
tasks.withType<AbstractArchiveTask>().configureEach {
    archiveVersion.set("v${project.version}")
}
