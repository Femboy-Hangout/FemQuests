# FemQuests project handoff

## Goal

FemQuests replaces BetonQuest for the server's NPC quests. BetonQuest needed seven files per NPC and dozens of `tag`/`folder`/`objective add` actions for a simple "collect X, return to the NPC" chain; FemQuests describes the same chain in one file (NPC, quests in order, objectives, rewards, dialogue) and handles the state itself. It also adds what BetonQuest setups here lacked: a quest book GUI, progress in the action bar and boss bar, anti-farming, abandoning every quest, chained offers, and an importer for existing BetonQuest progress.

Rewards that are custom enchanted books still come from FemEnchants via console commands (`femenchants give <player> femenchants:<book>`); FemMobs mobs can be quest targets through their `forsaken.<profile>` scoreboard tags (`kill` objective `tags:`).

## Project and runtime

- Kotlin JVM plugin, built against Paper API `26.3.build.230-stable` (pinned like FemMobs; bump only after the server updates). Java toolchain 25, Gradle 9.8 wrapper, Kotlin 2.3.20. `paper-plugin.yml` with `api-version: '26.3'`, `folia-supported: true`, and an optional FancyNpcs dependency (`join-classpath`).
- FancyNpcs is `compileOnly` (`de.oliver:FancyNpcs:2.11.0`, API matches the 2.12.1 plugin that supports 26.3). `FancyNpcsHook` is only loaded when FancyNpcs is enabled.
- Folia-safe: player work on the player's scheduler, NPC entities on their own scheduler, console reward commands on the global region scheduler, file I/O on the async scheduler. Player data is guarded by `synchronized(data)` because objective events for one player can come from different region threads.
- Install updates with a full restart. GitHub Actions (`.github/workflows/build.yml`, same as FemMobs) builds every push and releases `v<version>` when `version` in `build.gradle.kts` changes on `main`.

## Files

- `build.gradle.kts`, `build-plugin.bat` (output `build/libs/FemQuests-1.0.0.jar`), `.github/workflows/build.yml`, `.run/Clean Build Plugin.run.xml`.
- `Quests.kt`: the model (`Questline`, `Quest`, `Objective`, `Rewards`, `QuestRegistry`) and `QuestLoader`, which reads `quests/*.yml`. A broken file is skipped with its errors listed; duplicate quest ids and unknown `requires` are reported.
- `QuestService.kt`: quest states (active, ready, done, available, locked, cooldown), start/abandon/complete, hand-ins, rewards, progress counting with feedback, and the progress/tracking boss bar.
- `Objectives.kt`: one listener per objective type, plus `PlacedBlocks` (player-placed blocks stored as packed ints in the chunk's PDC, max 4096 per chunk) so placed blocks never count for `break`.
- `Conversations.kt`: the NPC conversation flow (offer → accept/decline, check-in with progress and abandon-with-confirmation, turn-in that chains into the next offer, finished/locked/cooldown) and drawing it in chat (Adventure click callbacks) or as a Paper dialog. A session id makes old buttons stop working.
- `Npcs.kt`: entity NPCs (scoreboard tag `femquests.npc.<questline>`; bind/unbind/spawn; cancels trades and damage), click debounce, and `talk` objectives. `FancyNpcsHook.kt`: FancyNpcs clicks (right-click only).
- `QuestBook.kt`: `/quests` menus. `Menu.kt`, `Msg.kt`: shared FemItems/FemMobs styling (`[FemQuests]` prefix).
- `PlayerData.kt`: `playerdata/<uuid>.yml` per player; loaded on async pre-login, autosaved when changed, written on quit; offline edits (admin commands, import) go through `PlayerStore.edit` under a file lock.
- `BetonQuestImport.kt` + `src/main/resources/betonquest-import.yml`: reads BetonQuest's SQLite database (the server ships the xerial driver) and maps tags/objectives to quests. Counting objectives are stored as `target/amountLeft/direction/lastChange` (checked against BetonQuest 3.2.0's `CountingObjective$CountingData`), so progress = |target − amountLeft|, capped at the new amount. Per questline, the furthest quest reached decides: earlier quests count as done (old chains deleted `*_done` tags), that quest is done or active.
- `Settings.kt` (`config.yml` snapshot and `messages.yml` lookups with bundled fallback), `Text.kt` (MiniMessage + `&` codes, placeholders).
- `src/main/resources/quests/`: the nine ported questlines (timber, autosmelt, replenish, fishing, laststand, alchemist, experiencesiphon, frostbite, lifesteal) and `examples.yml` (disabled; every option, including the Ice King hand-in quest from `ice_king_quest.txt`).
- `src/test/kotlin/dev/femquests/FemQuestsTest.kt`: unit tests for the import (progress parsing, chain inference, caps), text helpers, and player data round trips.
- `README.md`: admin guide and full config reference.

## Differences from the BetonQuest packages

- Placed blocks never count for `break` objectives (BetonQuest's `noSafety` let players place and re-break logs and ores). Frostbite already behaved this way.
- `pickup` ignores items a player dropped (BetonQuest counted dropping and picking up the same rotten flesh).
- Every quest can be abandoned (Frostbite couldn't), and progress is shown in the conversation and the book instead of a journal book item.
- Fixed text that disagreed with the objectives: Jade's Quest 1 reminder said Iron 48 / Coal 8 (objectives: Iron 8 / Coal 48); Experius' Part II said "Iron Pickaxes" (objective: diamond pickaxe); fishing journal typo "Oatch".
- The enchant objectives used to list every applicable enchantment; now any enchantment counts (same effect).
- The `wayfinder` package is in the BetonQuest database but wasn't in the exported files, so it isn't ported (it looked like "talk to each NPC", which `talk` objectives can do).

## Testing done

- Unit tests pass (`gradlew build`).
- Boot on Paper 26.3 (build 264): all nine questlines (23 quests) load without problems; the import against the real `database.db` gives 37/196 players, 20 finished quests, 62 active; a second run skips them; reload works. Spot-checked imported files against the database rows.
- Live fake-player test (MCProtocolLib client adapted from FemItems' `FakePlayerClient`, kept outside this repo) on **Paper 26.3-264 and Folia 26.3-28, 17/17 each**: chat-style offer and clickable answers; dialog-style accept; a placed-and-rebroken log not counting; world logs counting and the "return to" message; missing hand-in items listed; turn-in taking exactly 3 of 5 dirt, item, command and XP rewards, chained offer; decline and stale buttons ignored; accept then abandon with confirmation; zombie kill credited; `/quests` and a questline page; admin commands hidden from players; reset; data saved on quit; clean shutdown with no FemQuests errors or thread violations.
- With FancyNpcs 2.12.1 installed: the hook attaches (`/femquests` shows "FancyNpcs hooked"). A villager tagged `femquests.npc.<questline>` opens its questline, doesn't open trades, and can't be hurt.

## Follow-up

- Confirm in-game that right-clicking a real FancyNpcs NPC opens its conversation. The headless test client couldn't trigger FancyNpcs clicks at all (not even FancyNpcs' own `message` action), so that last step is only verified up to the shared click path.
- Not yet seen by a real player: the chat buttons being clicked (Paper's callback mechanism; the fake client can't replay their payload, so clicks were tested through dialogs, which share the flow), the action bar/boss bar look, sounds, and the `brew`, `enchant`, `fish`, `smelt`, `craft` (shift-click), `interact` and `visit` objectives.
- Moving over: dry-run the import on the live server, import, then remove BetonQuest (both react to NPC clicks and both want `/journal`).
- Ideas: PlaceholderAPI placeholders (active quest, progress) for the scoreboard; daily/weekly repeatable quests (`repeatable` + `cooldown-seconds` already work); a quest-book item for players used to BetonQuest's journal; FemItems custom items in `deliver`/rewards by id.
