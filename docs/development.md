# Development

[Back to the README](../README.md)

## Build

See also [CONTRIBUTING.md](../CONTRIBUTING.md) and [Architecture](architecture.md).


- IntelliJ IDEA: the shared **Clean Build Plugin** Gradle configuration.
- Windows: `build-plugin.bat` (Gradle wrapper with the local Java 25 JDK, `clean build` including unit tests).
- Anywhere: `./gradlew clean build` with Java 25. The jar is `build/libs/FemQuests-<version>.jar`.
- Paper versions: built against Paper 26.3 (the oldest supported) and the same jar runs on 26.4. Check a newer Paper with `-PpaperBuild=26.4.1.build.83-alpha`: it must compile, and the Paper methods the jar uses must keep the same signatures.
- Every push builds the jar on GitHub; bumping `version` in `build.gradle.kts` and pushing to `main` publishes a release.
- The jar bundles Kotlin's runtime and H2. FancyNpcs and PlaceholderAPI are compile-only dependencies; FemQuests runs without them.
