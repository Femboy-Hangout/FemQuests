# FemQuests

FemQuests gives NPCs questlines: talk to an NPC, accept a quest, do the objectives, come back for the reward. It replaces BetonQuest for this server's quests with one small YAML file per NPC instead of seven files of tags and actions, and adds a quest book, progress bars, anti-farming, PlaceholderAPI placeholders, and an import of everyone's BetonQuest progress. It is a Kotlin plugin for Paper and Folia 26.3 on Java 25.

## Contents

- [Install](#install)
- [Quick start: your first quest](#quick-start-your-first-quest)
- [For players](#for-players)
- [Commands](#commands)
- [Permissions](#permissions)
- [How quests play](#how-quests-play)
- [Quest files](#quest-files): [daily quests](#daily-quests), [objective types](#objective-types)
- [Settings](#settings-configyml), [messages](#messages-messagesyml), [placeholders](#placeholders-placeholderapi)
- [Data](#data)
- [Troubleshooting](#troubleshooting)
- [Build](#build)
- For developers: [Contributing](CONTRIBUTING.md), [Architecture](docs/architecture.md), [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md)

## Install

1. Download `FemQuests-<version>.jar` from the [latest release](../../releases/latest) (or [build it](#build)), put it in the `plugins` folder of a Paper or Folia 26.3 server on Java 25, and restart (or load it with PlugManX).
2. The first start creates `plugins/FemQuests/` with `config.yml`, `messages.yml`, `betonquest-import.yml`, and `quests/`, which holds the seventeen questlines, the daily quests (`daily.yml`) plus a disabled `examples.yml` reference.
3. Grant admins `femquests.admin` (`/lp group admins permission set femquests.admin true`); it defaults to false. Helpers who only need to look players up can get `femquests.info`. Every player has `femquests.use` (the quest book) by default. See [Permissions](#permissions).
4. NPCs are [FemMobs](https://github.com/Femboy-Hangout/FemMobs) NPCs. Each quest giver is in FemMobs' `npcs.yml` with `quest: <questline>` (FemMobs ships one for every questline: jack, farmer_joe, old_finn, kyle, jade, hilda, brom, silas, experius, arcane_brewer, zuri, thorne, seraph, willow, marlowe, ostrava, morwen), not placed yet. The link lives in that config, so it already holds: stand where an NPC should be and run `/femmobs npc movehere <id>`, and right-clicking it opens its questline, counts for `talk` objectives, and "Return to" messages use where it stands. `/femquests npc list` shows which are placed. Also possible: a FancyNpcs NPC named in a quest file's `npc.fancynpcs` (the ported files still carry the live server's FancyNpcs ids, for `/femmobs npc import quests`), `/femquests talk <player> <questline>` (command blocks), or an entity tagged `femquests.npc.<questline>`. Daily quests need no NPC.

**Updating.** Replace the jar, then `plm reload FemQuests` (or restart). Player progress is kept and your files are never overwritten. The bundled quest files are only copied on the very first start (when `quests/` doesn't exist yet), so a questline added in a newer version has to be copied from the jar's `quests/` folder by hand.

### Moving over from BetonQuest

1. Install FemQuests next to BetonQuest and restart. Both can run at once, but then both react to NPC clicks.
2. Run `/femquests import betonquest dry-run`: it reads `plugins/BetonQuest/database.db` and reports how many players would get progress, without saving anything.
3. Run `/femquests import betonquest`. Finished quests and active quests (with their objective progress) are copied for every player. Players who already have FemQuests data are skipped unless you add `overwrite`. On the current database: 37 of 196 players, 20 finished quests, 62 active.
4. Remove BetonQuest and restart.

## Quick start: your first quest

1. Create `plugins/FemQuests/quests/miner.yml`:

   ```yaml
   name: "<gray>⛏ Mining"
   icon: IRON_PICKAXE
   npc:
     name: "Bob"
   quests:
     miner1:
       name: "<gray>⛏ First Dig"
       dialogue:
         offer: "Could you bring me some iron?"
         accept: "Sure."
         complete: "Perfect, thanks!"
       objectives:
         ore: { type: break, blocks: [IRON_ORE, DEEPSLATE_IRON_ORE], amount: 16, label: "Iron Ore" }
       rewards:
         items: ["EMERALD 5"]
         xp-levels: 3
   ```

2. Run `/femquests reload`. `/femquests list` should show `miner` with no errors.
3. Give it an NPC (needs FemMobs): `/npc create bob <gray>Bob`, then `/npc set bob quest miner`.
4. Right-click Bob, accept, mine 16 iron ore, and come back. Add `miner2` under `quests:` for the next step; quests in a file are offered in order.

Every option, with comments, is in the bundled `quests/examples.yml`.

## For players

- **Get quests** by right-clicking a quest NPC and clicking the `[ answers ]` in chat.
- **`/quests`** opens your quest book: every questline with a progress bar, its current quest and where its NPC stands. Click an active quest to track it.
- **Progress** pops up as a boss bar whenever an objective moves. When the tracked quest is done, a bar tells you which NPC to return to and where. That NPC glows for you.
- **Daily quests**: click the clock at the bottom left of `/quests`. Three new ones every day; they finish by themselves.
- **Abandon** a quest by talking to its NPC and choosing to cancel it. Its progress is lost.
- Blocks you placed yourself, items you dropped yourself and anything done in creative don't count.

## Commands

| Command | What it does |
| --- | --- |
| `/quests` | The quest book: a framed page with your totals at the top and one row per difficulty tier, each questline showing a progress bar, its current quest and where the NPC is; then a page per questline with its quests as a path. Clicking an active quest tracks it (the `%femquests_tracked...%` placeholders and the "return to the NPC" bar). `/quests <questline>` opens one page directly. |
| `/femquests` | Help, version, counts, FancyNpcs status, any quest file problems. Needs `femquests.info` or `femquests.admin`. |
| `/femquests list` | Every questline, its quests and how its NPC is linked; file problems in red. |
| `/femquests info <player>` | A player's active quests (with progress) and finished ones. Works for offline players. Needs `femquests.info`. |
| `/femquests view <player> [questline]` | Opens that player's quest book for you, read only. Needs `femquests.info`. |
| `/femquests start <player> <quest>` | Starts a quest for an online player. |
| `/femquests complete <player> <quest>` | Marks a quest finished without rewards (for fixing stuck players). |
| `/femquests reset <player> <quest\|questline\|all>` | Forgets progress, so the quest(s) can be done again. |
| `/femquests talk <player> <questline>` | Opens that NPC's conversation for a player, for command blocks, other NPC plugins, or FancyNpcs `console_command` actions. |
| `/femquests npc list` | Where each questline's NPC stands (the placed FemMobs NPC with `quest: <questline>`), or that it isn't placed yet. |
| `/femquests import betonquest [dry-run\|overwrite]` | Copies progress from BetonQuest; see above. |
| `/femquests reload` | Reloads `config.yml`, `messages.yml` and every quest file. Player progress is kept. |

Every other `/femquests` command needs `femquests.admin`. The console can run all of them.

## Permissions

| Permission | Default | Allows |
| --- | --- | --- |
| `femquests.use` | everyone | `/quests` (the quest book) |
| `femquests.info` | nobody | `/femquests`, `info` and `view`: looking players' quests up |
| `femquests.admin` | nobody | Every `/femquests` command |
| quest `permission:` | | Only players with it are offered that quest (set per quest) |

## How quests play

- **Talking**: right-clicking the NPC shows one conversation page: the NPC's line, details (objective progress, rewards), and answers. `conversation.style: chat` (default) prints it in chat with clickable `[ answers ]`; `dialog` opens a native dialog window instead. Only the newest page's answers work.
- **Order**: a questline's quests are offered in order; each unlocks when the previous one is done (plus any `requires:` and `permission:`). Finishing one immediately offers the next in the same conversation.
- **Progress**: whenever an objective moves (one more ore, one more kill), a boss bar shows it for a few seconds, e.g. *⚒ A Miner's Beginning · Iron Ore 9/48*, filled to match. When the quest you **track** has every objective done, a green bar stays up saying it's complete and to return to the NPC (with its location) until you turn it in or stop tracking it; untracked quests never get it. When everything is done the player is told to return to the NPC, with its location.
- **Turning in**: the NPC takes the hand-in items (`deliver` objectives), gives the rewards, and the server is told if `broadcast: true`. A full inventory drops the rest at the player's feet.
- **Abandoning**: when checking in, players can cancel the quest (with a confirmation); progress is lost.
- **Daily quests**: a questline with a `daily:` section (the bundled `daily.yml`) offers a few quests a day from a pool, the same for everyone, each once per day, all reset at midnight. Players start them from the clock button at the bottom left of `/quests` and they finish by themselves, no NPC needed. See "Daily quests" below.
- **Anti-farming**: blocks a player placed never count for `break` objectives (they're remembered in the chunk, so this survives restarts); items a player dropped never count for `pickup`; creative mode doesn't progress block, item or mob objectives.

## Quest files

`plugins/FemQuests/quests/<questline>.yml`, one per NPC. The file name is the questline id. `examples.yml` documents every option; the short version:

```yaml
name: "<dark_green>♣ Timber"          # quest book name (MiniMessage or &-codes)
icon: OAK_LOG
description: ["Help Jack gather wood."]
npc:
  name: "Jack"
  fancynpcs: 73dac582-0f14-4c28-89a6-7dc1e2011fe4   # FancyNpcs id or name (optional)
  location: "-77, 64, 86"                         # fallback for "Return to Jack (...)" if the NPC isn't found
dialogue:                                         # shared lines; each quest can override any
  finished: "Thanks for your help!"
quests:
  timber1:                                        # quest id, unique across all files
    name: "<dark_green>♣ Apprentice Lumberjack"
    dialogue:
      offer: "I need help gathering wood. Interested?"
      accept: "I'll get the logs."
      accepted: "Collect 40 oak, 20 birch and 20 spruce logs."
      complete: "Nice work! Here's your reward."
    objectives:
      oak: { type: break, blocks: [OAK_LOG], amount: 40, label: "Oak Logs" }
    rewards:
      items: ["EMERALD 3", { material: IRON_AXE, enchantments: { efficiency: 2 } }]
      xp-levels: 5
      commands: ["femenchants give <player> femenchants:timber 1"]
      display: ["<light_purple>Timber enchanted book"]   # shown for command rewards
```

"Return to Jack (x, y, z)" messages, the boss bar and the book use where the NPC actually stands: the placed FemMobs NPC with `quest: <questline>`, else the FancyNpcs NPC, else `npc.location`. Questline option `order:` sorts the quest book (lower first). With FemMobs 2.1.7 or newer, the NPC of a quest that's ready to turn in glows for that player, so it's easy to find again.

Every offer lists the quest's objectives and rewards under the NPC's line, so offer text doesn't need to repeat the numbers.

### Daily quests

A questline file with a `daily:` section is a daily pool instead of a story:

```yaml
name: "<#fde047>☀ Daily Quests"
icon: CLOCK
daily:
  pick: 3                 # quests offered each day, picked from the pool below (the same ones for everyone)
  timezone: ""            # which midnight they reset at (Europe/Amsterdam, UTC, ...); blank = server clock
  requires: [starter1]    # unlocks after this quest (players get a "Daily quests unlocked" message)
quests:
  daily_firewood:
    name: "<#fde047>☀ Firewood"
    objectives:
      logs: { type: break, blocks: ["#logs"], amount: 32, label: "Logs (any)" }
    rewards:
      items: ["SCAFFOLDING 16"]
      xp-levels: 1
```

- Each of today's quests can be done once per day; at midnight a new set is picked and everything is available again. A quest started yesterday and not finished stays active until it's done or abandoned.
- Players open the clock button at the bottom left of `/quests`, click a quest to start it, and it finishes by itself (rewards and all) when its objectives are done. `turn-in` defaults to `false` here; `deliver` objectives need `turn-in: true` and an NPC.
- Daily questlines don't get a tier row and don't count towards the book's "quests finished" totals. Up to two show on the main page.
- The bundled `daily.yml` has 11 quests (wood, stone, crops, monsters, endermen, skeletons, fishing, breeding, ores, trades, smelting) with small, ore-free rewards about the size of one FemCore `/rewards` daily each (8 bread, 16 torches, 4 bottles o' enchanting, 2 ender pearls, ...) plus 1 XP level, and needs Kyle's Getting Started.

### Quest options

Quest options: `name`, `description`, `icon`, `objectives`, `rewards`, `dialogue`, `turn-in` (default true; false finishes the moment the objectives are done), `repeatable` + `cooldown-seconds`, `requires` (quest ids from any file), `permission`, `broadcast`.

Dialogue keys (quest, then questline, then `messages.yml`): `offer`, `accept`, `decline`, `accepted`, `declined`, `progress`, `missing-items`, `keep-going`, `keep-going-reply`, `abandon`, `abandon-confirm`, `abandon-yes`, `abandon-no`, `abandoned`, `complete`, `finished`, `locked`, `cooldown`. Placeholders: `<quest>`, `<npc>`, `<player>`, plus `<requirement>` and `<time>`.

### Objective types

| Objective type | Counts | Options |
| --- | --- | --- |
| `break` | Blocks broken | `blocks` (names or tags like `#logs`), `fully-grown` (crops), `count-placed` (default false) |
| `place` | Blocks placed | `blocks` |
| `kill` | Mobs killed | `entities`, `tags` (scoreboard tags, e.g. FemMobs' `forsaken.frost_jarl`) |
| `breed`, `tame` | Animals bred or tamed | `entities` |
| `fish` | Items caught | `items` |
| `craft` | Items crafted (shift-click counts what actually arrived) | `items` |
| `smelt` | Items taken out of a furnace | `items` |
| `brew` | Potions brewed by the player who last used that stand | `potions` (`healing` also counts strong/long), `items` |
| `enchant` | Items enchanted at a table | `items`, `enchantments` (any of; empty = any) |
| `pickup` | Items picked up (not player-dropped) | `items` |
| `consume` | Items eaten or drunk | `items` |
| `deliver` | Items handed to the NPC on turn-in | `items` (plain items only, see `deliver.plain-items-only`); `keep: true` only checks the player carries them and lets them keep the items |
| `interact` | Clicking a block at a spot | `location: { world, x, y, z }`, `radius` (1.5), `click` (right/left/any), `blocks` |
| `visit` | Walking to a spot | `location`, `radius` (5) |
| `talk` | Talking to an NPC | `npc` (questline id, or FancyNpcs id/name) |
| `biome` | Walking into a biome | `biomes` (e.g. `[cherry_grove]`; any of them counts) |
| `trade` | Trades with villagers or wandering traders (each trade counts) | `professions` (e.g. `[librarian]`), `entities` (`[WANDERING_TRADER]`), `items` (the result) |

Every objective has `amount` (default 1), `label` (default e.g. "Break Oak Log"), and `message` (sent when it's done).

## Settings (config.yml)

| Setting | Default | Meaning |
| --- | --- | --- |
| `conversation.style` | `chat` | `chat` or `dialog`. |
| `conversation.interact-cooldown-ms` | `500` | Ignores double clicks on an NPC. |
| `conversation.answer-timeout-seconds` | `300` | How long answer buttons work. |
| `progress.ignore-creative` | `true` | Creative players don't progress block/item/mob objectives. |
| `progress.boss-bar-seconds` | `5` | How long the progress boss bar stays after an objective moves (0 = never). |
| `progress.action-bar` | `false` | Also show progress in the action bar. |
| `progress.count-player-drops` | `false` | Whether player-dropped items count for `pickup`. |
| `tracking.auto-track` | `true` | Track a quest when it's accepted (placeholders, book highlight, the "return to the NPC" bar). Set false so only quests chosen in `/quests` are tracked. |
| `deliver.plain-items-only` | `true` | Only items without a custom name/model/plugin data are handed in. |
| `quest-book.aliases` | `[]` | Extra names for `/quests`, e.g. `[journal, questbook]` (restart to change). |
| `autosave-seconds` | `120` | How often changed player data is written. |
| `sounds.*` | | Sound keys for accept, objective done, ready, complete and abandon. |

## Messages (messages.yml)

Everything players see: the `[FemQuests]` prefix, the conversation layout (NPC line, objective lines, buttons, dialog title), default NPC lines, notifications (started, objective done, ready, complete, abandoned, broadcast), the action bar and boss bar, objective verbs, and the quest book. MiniMessage or `&` codes. Anything removed falls back to the built-in text.

## Placeholders (PlaceholderAPI)

With PlaceholderAPI installed, FemQuests registers `%femquests_...%` itself (no eCloud download). Names come with colours; add `_plain` for plain text. Values are only filled for online players.

| Placeholder | Value |
| --- | --- |
| `tracked`, `tracked_plain` | The tracked quest's name (or the first active quest) |
| `tracked_id` | Its id |
| `tracked_objective`, `tracked_objective_plain` | The next unfinished objective, e.g. `Oak Logs 12/40` |
| `tracked_objectives` | Objectives done, e.g. `2/3` |
| `tracked_percent` | Overall progress, 0 to 100 |
| `tracked_ready` | `true` once everything is done and it's time to return |
| `tracked_npc`, `tracked_npc_plain`, `tracked_npc_location` | Who to return to, and where |
| `tracked_questline`, `tracked_questline_plain` | The questline's name |
| `active_count`, `completed_count`, `completions_total` | Active quests, distinct quests finished, all completions (repeats included) |
| `total_quests`, `total_questlines` | How many exist |
| `quest_<id>_status` | `active`, `ready`, `done`, `available`, `locked` or `cooldown` |
| `quest_<id>_done`, `quest_<id>_active` | `true` / `false` |
| `quest_<id>_completions`, `quest_<id>_cooldown` | Times finished; time until a repeatable is available again |
| `quest_<id>_progress_<objective>`, `quest_<id>_amount_<objective>` | Progress and target of one objective |
| `quest_<id>_name`, `quest_<id>_name_plain` | The quest's name |
| `questline_<id>_done`, `questline_<id>_total`, `questline_<id>_finished` | Quests done, quests in it, all done |
| `questline_<id>_current`, `questline_<id>_name` (+ `_plain`) | The quest its NPC offers now; the questline's name |

Example scoreboard line: `%femquests_tracked% &7%femquests_tracked_objective_plain%`.

## Data

Player progress is stored in an embedded H2 database, `plugins/FemQuests/database.mv.db` (H2 is bundled; nothing to set up): active quests with objective progress, completion counts and times, and the tracked quest. A player's rows are read when they log in and written in the background (every `autosave-seconds`, on quit and on shutdown). Back the file up while the server is stopped. Version 1.0.0's `playerdata/*.yml` files are moved into the database automatically on the first start, and the folder is renamed to `playerdata-old`. Quests removed from the quest files keep their old rows, so renaming a quest id resets it for everyone.

## Troubleshooting

| Problem | Fix |
| --- | --- |
| A questline is missing or red in `/femquests list` | A mistake in its file. `/femquests list` and the console name it; fix it and `/femquests reload`. |
| Right-clicking the NPC does nothing | Check the FemMobs NPC has `quest: <questline>` (the file name without `.yml`), and `/femquests npc list` shows it placed. |
| A player is stuck on a quest | `/femquests info <player>` shows their progress. `/femquests complete <player> <quest>` finishes it without rewards, `/femquests reset <player> <quest>` lets them redo it. |
| Broken blocks don't count | Blocks the player placed never count for `break`, and creative mode doesn't progress. |
| Hand-in items aren't taken | With `deliver.plain-items-only: true`, renamed or custom items aren't accepted. |

## Build

- IntelliJ IDEA: the shared **Clean Build Plugin** Gradle configuration.
- Windows: `build-plugin.bat` (Gradle wrapper with the local Java 25 JDK, `clean build` including unit tests).
- Anywhere: `./gradlew clean build` with Java 25. The jar is `build/libs/FemQuests-<version>.jar`.
- Every push builds the jar on GitHub; bumping `version` in `build.gradle.kts` and pushing to `main` publishes a release.
- The jar bundles Kotlin's runtime and H2. FancyNpcs and PlaceholderAPI are compile-only dependencies; FemQuests runs without them.
