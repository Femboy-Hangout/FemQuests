plugins {
    kotlin("jvm") version "2.3.20"
}

group = "dev.femquests"
version = "1.6.3"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    // Floodgate's API, for Bedrock forms (BedrockForms.kt).
    maven("https://repo.opencollab.dev/main/")
    // FancyNpcs API, for the optional NPC hook (the server's FancyNpcs provides it at runtime).
    maven("https://repo.fancyinnovations.com/releases")
    // PlaceholderAPI, for the optional %femquests_...% placeholders.
    maven("https://repo.extendedclip.com/releases/")
}

dependencies {
    implementation(kotlin("stdlib"))
    // Embedded database for player progress (plugins/FemQuests/database.mv.db), bundled in the jar.
    implementation("com.h2database:h2:2.3.232")
    // Pinned to the server's Paper build, like FemMobs: newer API methods crash on 230 with NoSuchMethodError.
    compileOnly("io.papermc.paper:paper-api:26.3.build.230-stable")
    // Optional at runtime: Bedrock players get conversations as Bedrock forms when Floodgate is installed.
    compileOnly("org.geysermc.floodgate:api:2.2.4-SNAPSHOT")
    compileOnly("de.oliver:FancyNpcs:2.11.0") { isTransitive = false }
    compileOnly("me.clip:placeholderapi:2.11.6") { isTransitive = false }
    testImplementation(kotlin("test"))
    testImplementation("io.papermc.paper:paper-api:26.3.build.230-stable")
}

kotlin { jvmToolchain(25) }

tasks.test { useJUnitPlatform() }

tasks.processResources {
    filesMatching("paper-plugin.yml") { expand("version" to project.version) }
}

tasks.jar {
    from(configurations.runtimeClasspath.map { files -> files.map { if (it.isDirectory) it else zipTree(it) } })
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
