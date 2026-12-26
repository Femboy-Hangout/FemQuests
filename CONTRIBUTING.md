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
- **Scoreboards & tablist (bTAB / TAB only).** Never create custom Bukkit/Paper player sidebar scoreboards (`newScoreboard`, `setScoreboard`, `DisplaySlot`), custom tablist headers/footers (`sendPlayerListHeaderAndFooter`), custom tablist names (`playerListName`), or custom player nametag teams. FemboyMC uses **bTAB** (NEZNAMY's `TAB` + `VelocityScoreboardAPI` on Velocity with `TAB-Bridge` + `PlaceholderAPI` on backend servers) for all player scoreboards and tablist rendering; expose tracked quest/objective data via `%femquests_*%` PlaceholderAPI placeholders (or optional `TabAPI`) so bTAB renders it centrally.
- **Bump the version** in `build.gradle.kts` on every change.
- **Docs.** Every change updates the docs in the same commit. See [Keeping the docs up to date](#keeping-the-docs-up-to-date).
- **Privacy.** No player names or UUIDs in commits, docs, release notes or test data.

## Keeping the docs up to date

**Every change that players or admins can notice updates the docs in the same commit.** A feature isn't done until it's documented, and a pull request or commit that adds or changes a command, permission, setting, message, file or behaviour without touching the docs is incomplete. CI adds a warning to the run when code changed and no documentation did.

| You changed | Update |
| --- | --- |
| A command or subcommand | README: Commands |
| A permission | README: Permissions and Commands |
| A quest file option, objective type, reward or daily quest option | [docs/quests.md](docs/quests.md) and `quests/examples.yml` |
| A `config.yml` setting, `messages.yml` key or player data | [docs/configuration.md](docs/configuration.md) |
| A placeholder | [docs/placeholders.md](docs/placeholders.md) |
| The BetonQuest import | [docs/betonquest-import.md](docs/betonquest-import.md) |
| Something players see or do | README: For players |
| A new file or folder in `plugins/FemQuests/` | README: Files |
| A common mistake or confusing error | README: Troubleshooting |
| Build or code structure | [docs/development.md](docs/development.md), [docs/architecture.md](docs/architecture.md) |
| The methods FemMobs calls | [docs/architecture.md](docs/architecture.md) and FemItems' [plugin-ecosystem.md](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md) |

Also:

- Fix every place that mentions the old behaviour; search the docs for the command or setting name.
- Keep examples working: copy them from a real, loaded config where possible.
- Developer-facing changes (new classes, hooks between plugins, build or release steps) go in `docs/architecture.md`, this file, or [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md).
- The player changelog in the release notes comes from the commit messages, so say what changed for players there too.
- No player names or UUIDs anywhere in the docs.

## Workflow

1. Make the change, bump the version, add tests and docs.
2. `./gradlew clean build`, then try it on the test server.
3. Commit to `main` with a message like `FemQuests 1.6.2: ready-quest NPC glow for FemMobs`.
4. Push. CI builds the jar, and a new version publishes a GitHub Release.
5. Deploy as described in [Releasing and deploying](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md#releasing-and-deploying): `plm reload FemQuests` loads the new jar without a restart.
