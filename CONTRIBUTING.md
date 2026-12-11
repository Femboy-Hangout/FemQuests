# Contributing to FemQuests

Start here if you're new to the code. Read these next:

- [docs/architecture.md](docs/architecture.md): where things are in the code.
- [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md): how FemQuests works with FemMobs NPCs, and how to deploy.

## Setup

1. Install a **Java 25** JDK (IntelliJ: *File → Project Structure → SDK → Download JDK*, version 25).
2. Clone the repo and open it in IntelliJ IDEA (a Gradle project).
3. Build:
   - IntelliJ: the shared **Clean Build Plugin** run configuration.
   - Terminal: `./gradlew clean build`. On Windows, set `JAVA_HOME` to the Java 25 JDK first, then `.\gradlew.bat clean build`.
   - `build-plugin.bat` does the same with the JDK path used on the main dev PC; edit the path if yours differs.

   The jar is `build/libs/FemQuests-<version>.jar`, with Kotlin and H2 bundled. `clean build` also runs the unit tests.

## Testing

- **Unit tests:** `./gradlew test` (`FemQuestsTest.kt`). Keep rules and parsing testable without a server.
- **In game:** the team's test server runs FemQuests with FemMobs, FancyNpcs and PlaceholderAPI, plus a copy of the old BetonQuest database for import tests. See [local testing](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md#local-testing). Give yourself `femquests.admin`, then `/femquests reload` after editing quest files, `/femquests reset <you> all` to start over, `/papi parse me %femquests_tracked%` for placeholders.
- **After a jar change,** restart the test server or reload FemQuests with PlugManX.

## Rules that matter most

- **Folia safety.** No `Bukkit.getScheduler()`. Use the global, region, entity or async scheduler; player things go through `player.scheduler`.
- **Never lose progress.** Database work stays off the main threads and under `PlayerStore`'s lock. Don't rename quest ids in shipped quest files (it resets everyone's progress).
- **Don't break FemMobs.** The `femMobs*` methods on `FemQuestsPlugin` are called by reflection; keep their names and parameters.
- **Bump the version** in `build.gradle.kts` on every change.
- **Docs.** New commands go in the README; new options in [docs/quests.md](docs/quests.md) or [docs/configuration.md](docs/configuration.md), and in `quests/examples.yml`.
- **Privacy.** No player names or UUIDs in commits, docs, release notes or test data.

## Workflow

1. Make the change, bump the version, add tests and docs.
2. `./gradlew clean build`, then try it on the test server.
3. Commit to `main` with a message like `FemQuests 1.6.2: ready-quest NPC glow for FemMobs`.
4. Push. CI builds the jar, and a new version publishes a GitHub Release.
5. Deploy as described in [Releasing and deploying](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md#releasing-and-deploying): `plm reload FemQuests` loads the new jar without a restart.
