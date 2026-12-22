plugins {
    kotlin("jvm") version "2.3.20"
}

group = "dev.femquests"
version = "1.6.9"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    // FancyNpcs API, for the optional NPC hook (the server's FancyNpcs provides it at runtime).
    maven("https://repo.fancyinnovations.com/releases")
    // PlaceholderAPI, for the optional %femquests_...% placeholders.
    maven("https://repo.extendedclip.com/releases/")
    // Geyser, Floodgate, and Cumulus APIs, for Bedrock detection and forms (BedrockForms.kt).
    maven("https://repo.opencollab.dev/main/")
    // ViaVersion API, for Java client protocol detection and feature degradation (ViaSupport.kt).
    maven("https://repo.viaversion.com")
}

dependencies {
    implementation(kotlin("stdlib"))
    // Embedded database for player progress (plugins/FemQuests/database.mv.db), bundled in the jar.
    implementation("com.h2database:h2:2.3.232")
    // Built against the oldest supported Paper (26.3), like FemMobs; check a newer one with
    // -PpaperBuild=26.4.1.build.83-alpha (the jar must keep working on both).
    val paperBuild = providers.gradleProperty("paperBuild").getOrElse("26.3.build.230-stable")
    compileOnly("io.papermc.paper:paper-api:$paperBuild")
    compileOnly("de.oliver:FancyNpcs:2.11.0") { isTransitive = false }
    compileOnly("me.clip:placeholderapi:2.11.6") { isTransitive = false }
    // Optional at runtime: Bedrock players get forms via Geyser or Floodgate; ViaVersion degrades 1.21.6+ Dialogs for older Java clients.
    compileOnly("org.geysermc.geyser:api:2.12.2-SNAPSHOT")
    compileOnly("org.geysermc.floodgate:api:2.2.5-SNAPSHOT")
    compileOnly("com.viaversion:viaversion-api:5.13.2")
    testImplementation(kotlin("test"))
    testImplementation("io.papermc.paper:paper-api:$paperBuild")
}

kotlin { jvmToolchain(25) }

tasks.test { useJUnitPlatform() }

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("paper-plugin.yml") { expand("version" to project.version) }
}

tasks.jar {
    from(configurations.runtimeClasspath.map { files -> files.map { if (it.isDirectory) it else zipTree(it) } })
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
