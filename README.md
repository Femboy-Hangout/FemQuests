# FemQuests

FemQuests gives NPCs questlines: talk to an NPC, accept a quest, do the objectives, come back for the reward. It replaces BetonQuest for this server's quests with one small YAML file per NPC instead of seven files of tags and actions, and adds a quest book, progress bars, anti-farming, and an import of everyone's BetonQuest progress. It is a Kotlin plugin for Paper and Folia 26.3 on Java 25.

## Install

1. Copy `build/libs/FemQuests-1.0.0.jar` into the server's `plugins` folder and restart (PlugManX can't reliably reload Paper plugins).
2. The first start creates `plugins/FemQuests/` with `config.yml`, `messages.yml`, `betonquest-import.yml`, and `quests/`, which holds the nine ported questlines plus a disabled `examples.yml` reference.
3. Grant admins `femquests.admin` (`/lp group admins permission set femquests.admin true`); it defaults to false. Every player has `femquests.use` (the quest book) by default.
4. NPCs: with FancyNpcs installed, each quest file's `npc.fancynpcs` (the NPC's id or name) links it, and the ported files already carry your NPC ids. Without FancyNpcs, use `/femquests npc bind <questline>` while looking at any entity, or `/femquests npc spawn <questline>`.

### Moving over from BetonQuest

1. Install FemQuests next to BetonQuest and restart. Both can run at once, but then both react to NPC clicks, and both want `/journal` (remove `journal` from `quest-book.aliases` while both are installed).
2. Run `/femquests import betonquest dry-run`: it reads `plugins/BetonQuest/database.db` and reports how many players would get progress, without saving anything.
3. Run `/femquests import betonquest`. Finished quests and active quests (with their objective progress) are copied for every player. Players who already have FemQuests data are skipped unless you add `overwrite`. On the current database: 37 of 196 players, 20 finished quests, 62 active.
4. Remove BetonQuest and restart.

## Commands

| Command | What it does |
| --- | --- |
| `/quests` (also `/journal`, `/questbook`) | The quest book. One button per questline (progress, current quest and its objectives, where the NPC is), then a page per questline. Clicking an active quest tracks it in the boss bar. `/quests <questline>` opens one page directly. |
| `/femquests` | Help, version, counts, FancyNpcs status, any quest file problems. |
| `/femquests list` | Every questline, its quests and how its NPC is linked; file problems in red. |
| `/femquests info <player>` | A player's active quests (with progress) and finished ones. Works for offline players. |
| `/femquests start <player> <quest>` | Starts a quest for an online player. |
| `/femquests complete <player> <quest>` | Marks a quest finished without rewards (for fixing stuck players). |
| `/femquests reset <player> <quest\|questline\|all>` | Forgets progress, so the quest(s) can be done again. |
| `/femquests talk <player> <questline>` | Opens that NPC's conversation for a player, for command blocks, other NPC plugins, or FancyNpcs `console_command` actions. |
| `/femquests npc bind <questline>` / `unbind` | Makes the entity you look at (within 8 blocks) a quest NPC, or stops it being one. |
| `/femquests npc spawn <questline> [entity]` | Spawns a standing, silent, unhurtable NPC (villager by default) 2 blocks in front of you. |
| `/femquests import betonquest [dry-run\|overwrite]` | Copies progress from BetonQuest; see above. |
| `/femquests reload` | Reloads `config.yml`, `messages.yml` and every quest file. Player progress is kept. |

## How quests play

- **Talking**: right-clicking the NPC shows one conversation page: the NPC's line, details (objective progress, rewards), and answers. `conversation.style: chat` (default) prints it in chat with clickable `[ answers ]`; `dialog` opens a native dialog window instead. Only the newest page's answers work.
- **Order**: a questline's quests are offered in order; each unlocks when the previous one is done (plus any `requires:` and `permission:`). Finishing one immediately offers the next in the same conversation.
- **Progress**: each bit of progress shows in the action bar, and the quest's boss bar shows for a few seconds (permanently for the tracked quest). When everything is done the player is told to return to the NPC, with its location.
- **Turning in**: the NPC takes the hand-in items (`deliver` objectives), gives the rewards, and the server is told if `broadcast: true`. A full inventory drops the rest at the player's feet.
- **Abandoning**: when checking in, players can cancel the quest (with a confirmation); progress is lost.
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
  location: "-77, 64, 86"                         # shown in "Return to Jack (-77, 64, 86)"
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

Quest options: `name`, `description`, `icon`, `objectives`, `rewards`, `dialogue`, `turn-in` (default true; false finishes the moment the objectives are done), `repeatable` + `cooldown-seconds`, `requires` (quest ids from any file), `permission`, `broadcast`.

Dialogue keys (quest, then questline, then `messages.yml`): `offer`, `accept`, `decline`, `accepted`, `declined`, `progress`, `missing-items`, `keep-going`, `keep-going-reply`, `abandon`, `abandon-confirm`, `abandon-yes`, `abandon-no`, `abandoned`, `complete`, `finished`, `locked`, `cooldown`. Placeholders: `<quest>`, `<npc>`, `<player>`, plus `<requirement>` and `<time>`.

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
| `deliver` | Items handed to the NPC on turn-in | `items` (plain items only, see `deliver.plain-items-only`) |
| `interact` | Clicking a block at a spot | `location: { world, x, y, z }`, `radius` (1.5), `click` (right/left/any), `blocks` |
| `visit` | Walking to a spot | `location`, `radius` (5) |
| `talk` | Talking to an NPC | `npc` (questline id, or FancyNpcs id/name) |

Every objective has `amount` (default 1), `label` (default e.g. "Break Oak Log"), and `message` (sent when it's done).

## Settings (config.yml)

| Setting | Default | Meaning |
| --- | --- | --- |
| `conversation.style` | `chat` | `chat` or `dialog`. |
| `conversation.interact-cooldown-ms` | `500` | Ignores double clicks on an NPC. |
| `conversation.answer-timeout-seconds` | `300` | How long answer buttons work. |
| `progress.ignore-creative` | `true` | Creative players don't progress block/item/mob objectives. |
| `progress.action-bar` | `true` | Progress in the action bar. |
| `progress.boss-bar-seconds` | `5` | Boss bar after progress (0 = only the tracked quest). |
| `progress.count-player-drops` | `false` | Whether player-dropped items count for `pickup`. |
| `tracking.auto-track` | `true` | Track a quest in the boss bar when it's accepted. |
| `deliver.plain-items-only` | `true` | Only items without a custom name/model/plugin data are handed in. |
| `quest-book.aliases` | `[journal, questbook]` | Extra names for `/quests` (restart to change). |
| `autosave-seconds` | `120` | How often changed player data is written. |
| `sounds.*` | | Sound keys for accept, objective done, ready, complete and abandon. |

## Messages (messages.yml)

Everything players see: the `[FemQuests]` prefix, the conversation layout (NPC line, objective lines, buttons, dialog title), default NPC lines, notifications (started, objective done, ready, complete, abandoned, broadcast), the action bar and boss bar, objective verbs, and the quest book. MiniMessage or `&` codes. Anything removed falls back to the built-in text.

## Data

Player progress is stored in `plugins/FemQuests/playerdata/<uuid>.yml`: active quests with objective progress, completion counts and times, and the tracked quest. Files are read when a player logs in and written in the background (every `autosave-seconds`, on quit and on shutdown). Quests removed from the files leave their old entries alone, so renaming a quest id resets it for everyone.

## Build

- IntelliJ IDEA: the shared **Clean Build Plugin** Gradle configuration.
- Windows: `build-plugin.bat` (Gradle wrapper with the local Java 25 JDK, `clean build` including unit tests).
- The jar bundles Kotlin's runtime. FancyNpcs is a compile-only dependency; FemQuests runs without it.
