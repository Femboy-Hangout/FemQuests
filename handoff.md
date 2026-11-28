# FemQuests project handoff

## Goal

FemQuests replaces BetonQuest for the server's NPC quests. BetonQuest needed seven files per NPC and dozens of `tag`/`folder`/`objective add` actions for a simple "collect X, return to the NPC" chain; FemQuests describes the same chain in one file (NPC, quests in order, objectives, rewards, dialogue) and handles the state itself. It also adds what BetonQuest setups here lacked: a quest book GUI, a progress boss bar, anti-farming, abandoning every quest, chained offers, PlaceholderAPI placeholders, an H2 database for progress, and an importer for existing BetonQuest progress.

Rewards that are custom enchanted books still come from FemEnchants via console commands (`femenchants give <player> femenchants:<book>`); FemMobs mobs can be quest targets through their `forsaken.<profile>` scoreboard tags (`kill` objective `tags:`).

## Project and runtime

- Kotlin JVM plugin, built against Paper API `26.3.build.230-stable` (pinned like FemMobs; bump only after the server updates). Java toolchain 25, Gradle 9.8 wrapper, Kotlin 2.3.20. `paper-plugin.yml` with `api-version: '26.3'`, `folia-supported: true`, and optional FancyNpcs and PlaceholderAPI dependencies (`join-classpath`).
- Player data: embedded H2 2.3.232 (bundled), `plugins/FemQuests/database.mv.db`. PlaceholderAPI is `compileOnly` (`me.clip:placeholderapi:2.11.6`, tested with the 2.12.3 plugin); `FemQuestsExpansion` is only loaded when PlaceholderAPI is enabled.
- FancyNpcs is `compileOnly` (`de.oliver:FancyNpcs:2.11.0`, API matches the 2.12.1 plugin that supports 26.3). `FancyNpcsHook` is only loaded when FancyNpcs is enabled.
- Folia-safe: player work on the player's scheduler, NPC entities on their own scheduler, console reward commands on the global region scheduler, database reads and writes on the async scheduler (or the async pre-login thread). Player data is guarded by `synchronized(data)` because objective events for one player can come from different region threads.
- Install updates with a full restart. GitHub Actions (`.github/workflows/build.yml`, same as FemMobs) builds every push (any branch) and releases `v<version>` only when `version` in `build.gradle.kts` changes on `main`.

## Branches and versions

- **`main`**: what the live server runs, **1.1.0**. Untouched until the move from BetonQuest; every version change pushed here makes the workflow publish a GitHub release.
- **`test-server`**: all new work, tested on the local test server (`Documents\github\test-server`, Paper 26.3 build 230 like live). Branched from `main` at 1.1.0. Pushes here are built by the workflow but never released. Each change set bumps the version (1.2.0, 1.3.0, ...).
- When the test-server work is ready for live, `test-server` gets merged into `main` (which releases it); until the owner asks for that, nothing goes to `main`.
- Quest-content edits go to `src/main/resources/quests/` **and** the test server's `paper\plugins\FemQuests\quests\` (the plugin only copies its bundled quests on a server's first start). A jar change needs a test-server restart; a quest file change only `/femquests reload`.

| Version | Branch | Commit | What's in it |
| --- | --- | --- | --- |
| 1.0.0 | `main` | `4d47dd1` | Questlines, conversations, quest book, objectives, FancyNpcs hook, BetonQuest import, YAML player files. |
| 1.1.0 | `main` (live) | `fa433dc` | H2 database instead of YAML files (old files migrate automatically), PlaceholderAPI placeholders, reworked boss bar (see Usage). Released as `v1.1.0`. |
| 1.2.0 | `test-server` | `7243038` | Quest rework and unlock tiers (see "Quest design"), NPC locations taken from the real NPC, `npc spawn all` / `npc list`, objectives listed under offers, locked quests naming what to finish, Glacius removed. |

## Usage

1. Put the jar in `plugins/` and restart. Grant staff `femquests.admin` (`/lp group admins permission set femquests.admin true`; defaults to false, ops included). Every player has `femquests.use`, which is the `/quests` book (their own progress only).
2. NPCs: the ported quest files carry the FancyNpcs NPC ids from the BetonQuest packages. On a test server without those NPCs, `/femquests npc spawn all` places them all around you (and "Return to" messages use those spots); `/femquests npc list` shows where each is. Without FancyNpcs: `/femquests npc bind <questline>` (look at an entity) or `/femquests npc spawn <questline>`.
3. Moving over: `/femquests import betonquest dry-run`, then `/femquests import betonquest`, then remove BetonQuest (both react to NPC clicks and both want `/journal`).
4. Edit `plugins/FemQuests/quests/*.yml` (see `examples.yml`) and `messages.yml`, then `/femquests reload`.
5. Boss bar: when an objective moves (one more ore, one more kill) it shows that objective for `progress.boss-bar-seconds` (5), e.g. *⚒ A Miner's Beginning · Iron Ore 9/48*, filled to match. When the **tracked** quest has every objective done, a green bar stays up ("complete! · Return to Jade (-19, 68, -6)") until it's turned in or untracked; untracked quests never get it, and hand-in-only quests are left out. The action bar line is off by default (`progress.action-bar`).
6. Tracking: accepting a quest tracks it (`tracking.auto-track: true`); players can change it by clicking an active quest in `/quests`. The tracked quest drives the lasting bar, the `%femquests_tracked...%` placeholders and the glow in the book.
7. Placeholders (with PlaceholderAPI): see the README table, e.g. `%femquests_tracked% &7%femquests_tracked_objective_plain%` for a scoreboard line.

## Quest design (1.2.0)

- Difficulty tiers via `requires:` on each chain's first quest, and `order:` for the book. Tier 1, open: Timber (Jack), Replenish (Farmer Joe), Fishing (Old Finn). Tier 2: Autosmelt (Jade) needs `timber1`; Last Stand (Hilda) needs `replenish1`. Tier 3: Experience Siphon (Experius) needs `mining_q1`; Alchemist needs `ls2`. Lifesteal (Kyle) is unchanged and open. Locked NPCs say which quest to finish and for whom.
- Reward pattern: stage 1 small and useful (emeralds, food, a basic tool), stage 2 a good enchanted tool plus emeralds, stage 3 the enchanted book plus one extra. No more refunds of what was just gathered; enchanted golden apples only on a few finals (1 each).
- Changes: Timber III adds dark oak and cherry logs. Jade I is 32 coal / 16 copper / 16 iron; II gives a diamond pickaxe and 3 diamonds; III is lighter (96 iron, 12 diamond ore) and its labels say where emeralds and debris are. Replenish II adds melons and pumpkins, III sugar cane. Fishing has three stages now (`fishing`, `fishing2`, `fishing3`: tropical fish, then treasure). Hilda's drops are handed in (`deliver`) as her lines say, and rewards are toned down (shield, enchanted sword, totem). Alchemist needs 6/9/9 potions (one brew makes 3), the last stage splash potions. Experius mostly unchanged, smaller final.
- Import: amounts are capped at the new numbers; new objectives (Timber III dark oak/cherry, Replenish II/III extras) start at 0 for imported players; Hilda's hand-ins and Glacius aren't imported.

## Files

- `build.gradle.kts`, `build-plugin.bat` (output `build/libs/FemQuests-1.3.0.jar`), `.github/workflows/build.yml`, `.run/Clean Build Plugin.run.xml`.
- `Quests.kt`: the model (`Questline`, `Quest`, `Objective`, `Rewards`, `QuestRegistry`) and `QuestLoader`, which reads `quests/*.yml`. A broken file is skipped with its errors listed; duplicate quest ids and unknown `requires` are reported.
- `QuestService.kt`: quest states (active, ready, done, available, locked, cooldown), start/abandon/complete, hand-ins, rewards, progress counting with feedback, and the progress boss bar (a few seconds after an objective moves, for that objective; and a lasting green "complete, return to <npc>" bar only for the tracked quest once its objectives are done).
- `Objectives.kt`: one listener per objective type, plus `PlacedBlocks` (player-placed blocks stored as packed ints in the chunk's PDC, max 4096 per chunk) so placed blocks never count for `break`.
- `Conversations.kt`: the NPC conversation flow (offer → accept/decline, check-in with progress and abandon-with-confirmation, turn-in that chains into the next offer, finished/locked/cooldown) and drawing it in chat (Adventure click callbacks) or as a Paper dialog. A session id makes old buttons stop working.
- `Npcs.kt`: entity NPCs (scoreboard tag `femquests.npc.<questline>`; bind/unbind/spawn; cancels trades and damage), click debounce, and `talk` objectives. `FancyNpcsHook.kt`: FancyNpcs clicks (right-click only).
- `QuestBook.kt`: `/quests` menus. `Menu.kt`, `Msg.kt`: shared FemItems/FemMobs styling (`[FemQuests]` prefix).
- `PlayerData.kt`: `QuestRecord` / `PlayerQuests`, plus 1.0.0's YAML format (kept to migrate old files).
- `PlayerStore.kt`: H2 storage. Tables `fq_players` (tracked quest), `fq_quests` (state per quest), `fq_progress` (objective amounts). One connection, every statement under one lock; a player's rows are replaced in one transaction. Loaded on async pre-login, autosaved when changed, written on quit; offline edits (admin commands, import) go through `PlayerStore.edit`. On first start, 1.0.0's `playerdata/*.yml` are moved in and the folder renamed to `playerdata-old`. The driver is called directly (`org.h2.Driver().connect`), not through `DriverManager`, so another plugin's H2 can't be picked instead.
- `FemQuestsExpansion.kt`: PlaceholderAPI `%femquests_...%` (tracked quest, counts, per-quest and per-questline values). Reads cached data only, so it's safe from scoreboard threads; offline players get empty values.
- `BetonQuestImport.kt` + `src/main/resources/betonquest-import.yml`: reads BetonQuest's SQLite database (the server ships the xerial driver) and maps tags/objectives to quests. Counting objectives are stored as `target/amountLeft/direction/lastChange` (checked against BetonQuest 3.2.0's `CountingObjective$CountingData`), so progress = |target − amountLeft|, capped at the new amount. Per questline, the furthest quest reached decides: earlier quests count as done (old chains deleted `*_done` tags), that quest is done or active.
- `Settings.kt` (`config.yml` snapshot and `messages.yml` lookups with bundled fallback), `Text.kt` (MiniMessage + `&` codes, placeholders).
- `src/main/resources/quests/`: the eight questlines (timber, replenish, fishing, autosmelt, laststand, experiencesiphon, alchemist, lifesteal; Glacius/frostbite was removed in 1.2.0) and `examples.yml` (disabled; every option, including the Ice King hand-in quest from `ice_king_quest.txt`).
- `src/test/kotlin/dev/femquests/FemQuestsTest.kt`: unit tests for the import (progress parsing, chain inference, caps), text helpers, player data, and the H2 store (reopen, offline edit, YAML migration).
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
- 1.2.0 on Paper 26.3-230: the eight questlines (22 quests) load in tier order with no problems; import dry run still 37/196 players. A fake-player scenario passed `npc spawn all` + `npc list`, Jade and Hilda locked with the right requirement named, Jack's offer listing objectives and rewards, the "return to" message using the spawned NPC's real position, and Jade unlocking after `timber1`. The full 19-step suite still passes.
- 1.0.0 boot on Paper 26.3 (build 264): all nine questlines (23 quests) load without problems; the import against the real `database.db` gives 37/196 players, 20 finished quests, 62 active; a second run skips them; reload works. Spot-checked imported files against the database rows.
- Live fake-player test (MCProtocolLib client adapted from FemItems' `FakePlayerClient`, kept outside this repo) on **Paper 26.3-264 and Folia 26.3-28, 19/19 each** (1.1.0, with PlaceholderAPI 2.12.3): `papi parse` of the tracked quest, next objective, quest statuses and questline counts; progress read back from H2 while offline and after a full restart; the boss bar appearing half full at "TestLogs 1/2" and disappearing ~5 s later; the tracked quest's lasting "complete! · Return to Tester (1, 2, 3)" bar staying past 6 s and disappearing on turn-in; an untracked quest (untracked by clicking it in `/quests`) getting only the short bar; chat-style offer and clickable answers; dialog-style accept; a placed-and-rebroken log not counting; world logs counting and the "return to" message; missing hand-in items listed; turn-in taking exactly 3 of 5 dirt, item, command and XP rewards, chained offer; decline and stale buttons ignored; accept then abandon with confirmation; zombie kill credited; `/quests` and a questline page; admin commands hidden from players; reset; data saved on quit; clean shutdown with no FemQuests errors or thread violations.
- With FancyNpcs 2.12.1 installed: the hook attaches (`/femquests` shows "FancyNpcs hooked"). A villager tagged `femquests.npc.<questline>` opens its questline, doesn't open trades, and can't be hurt.

## Follow-up

- Confirm in-game that right-clicking a real FancyNpcs NPC opens its conversation. The headless test client couldn't trigger FancyNpcs clicks at all (not even FancyNpcs' own `message` action), so that last step is only verified up to the shared click path.
- Not yet seen by a real player: the chat buttons being clicked (Paper's callback mechanism; the fake client can't replay their payload, so clicks were tested through dialogs, which share the flow), how the boss bar looks in a real client, sounds, and the `brew`, `enchant`, `fish`, `smelt`, `craft` (shift-click), `interact` and `visit` objectives.
- Decide on `tracking.auto-track`: with `true` (default) the lasting "return to the NPC" bar shows for the most recently accepted quest; `false` limits it to quests players pick in `/quests`.
- Moving over: dry-run the import on the live server, import, then remove BetonQuest.
- Ideas: daily/weekly repeatable quests (`repeatable` + `cooldown-seconds` already work); a quest-book item for players used to BetonQuest's journal; FemItems custom items in `deliver`/rewards by id.
