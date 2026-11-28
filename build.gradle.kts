plugins {
    kotlin("jvm") version "2.3.20"
}

group = "dev.femquests"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    // FancyNpcs API, for the optional NPC hook (the server's FancyNpcs provides it at runtime).
    maven("https://repo.fancyinnovations.com/releases")
}

dependencies {
    implementation(kotlin("stdlib"))
    // Pinned to the server's Paper build, like FemMobs: newer API methods crash on 230 with NoSuchMethodError.
    compileOnly("io.papermc.paper:paper-api:26.3.build.230-stable")
    compileOnly("de.oliver:FancyNpcs:2.11.0") { isTransitive = false }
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
