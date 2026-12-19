# FemQuests

FemQuests is a Paper and Folia 26.3 plugin (Kotlin, Java 25) for NPC quests. It covers:

- **Questlines**: talk to an NPC, accept a quest, do the objectives, come back for the reward. One small YAML file per NPC.
- **18 objective types**: breaking, killing, fishing, crafting, brewing, trading, visiting places, delivering items and more.
- **A quest book** (`/quests`) with progress bars, tracking and where each NPC stands.
- **Daily quests** that change every day and finish by themselves.
- **Progress bars and anti-farming**: placed blocks, dropped items and creative mode never count.
- **PlaceholderAPI placeholders** for scoreboards and tab lists.
- **Bedrock players** (Geyser + Floodgate) get conversations and the quest book as Bedrock forms.
- **BetonQuest import**: copies everyone's progress from BetonQuest.

NPCs come from [FemMobs](https://github.com/Femboy-Hangout/FemMobs). FemQuests works without it through FancyNpcs, command blocks or tagged entities.

## Contents

- [Install](#install)
- [Quick start: your first quest](#quick-start-your-first-quest)
- [For players](#for-players)
- [Commands](#commands)
- [Permissions](#permissions)
- [Files](#files)
- [Troubleshooting](#troubleshooting)
- Detailed guides:
  - [Quests and quest files](docs/quests.md): how quests play, quest file options, daily quests, objective types
  - [Settings, messages and data](docs/configuration.md): `config.yml`, `messages.yml`, the player database
  - [Placeholders](docs/placeholders.md): every `%femquests_...%` placeholder
  - [Moving over from BetonQuest](docs/betonquest-import.md)
  - [Development](docs/development.md): building
- For developers:
  - [Contributing](CONTRIBUTING.md): setup, testing, rules and workflow
  - [Architecture](docs/architecture.md): where things are in the code
  - [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md): hooks, deploying

## Install

1. Get the jar: download `FemQuests-<version>.jar` from the [latest release](../../releases/latest), or build it (see [Development](docs/development.md)).
2. Put it in the `plugins` folder of a **Paper 26.3** or **Folia 26.3** server running **Java 25**, and restart (or load it with `plm load FemQuests`).
3. FemQuests creates `plugins/FemQuests/` with `config.yml`, `messages.yml`, `betonquest-import.yml` and `quests/`: the seventeen bundled questlines, the daily quests (`daily.yml`) and a disabled `examples.yml` reference.
4. Give staff the admin permission. It's off for everyone, ops included, until you grant it:

   ```text
   /lp group admins permission set femquests.admin true
   ```

   Helpers who only look players up can get `femquests.info`. Every player has `femquests.use` (the quest book).
5. Place the quest NPCs. FemMobs' `npcs.yml` already has one for every bundled questline (jack, farmer_joe, old_finn, kyle, jade, hilda, brom, silas, experius, arcane_brewer, zuri, thorne, seraph, willow, marlowe, ostrava, morwen) with `quest: <questline>`, but no location. Stand where one should be and run `/npc movehere <id>`. `/femquests npc list` shows which are placed. Daily quests need no NPC.

   Other ways to give a questline an NPC: a FancyNpcs NPC named in the quest file's `npc.fancynpcs`, `/femquests talk <player> <questline>` (command blocks), or an entity tagged `femquests.npc.<questline>`.

After editing a quest file or config, run `/femquests reload`. A quest file with a mistake is skipped and listed; the others still load.

**Updating.** Replace the jar, then `plm reload FemQuests` (or restart). Player progress is kept and your files are never overwritten. The bundled quest files are only copied on the very first start (when `quests/` doesn't exist yet), so a questline added in a newer version has to be copied from the jar's `quests/` folder by hand.

**Coming from BetonQuest?** See [Moving over from BetonQuest](docs/betonquest-import.md).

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

Every option, with comments, is in the bundled `quests/examples.yml`, and explained in [Quests and quest files](docs/quests.md).

## For players

| What | How |
| --- | --- |
| Get a quest | Right-click a quest NPC and click the `[ answers ]` in chat. |
| Quest book | `/quests`: every questline with a progress bar, its current quest and where its NPC stands. Click an active quest to track it. On Bedrock (with Floodgate) the book is a set of forms: tap a questline, then a quest to see its objectives and rewards and to track or start it. |
| Progress | A boss bar pops up whenever an objective moves. When the tracked quest is done, a bar tells you which NPC to return to and where, and that NPC glows for you. |
| Daily quests | Click the clock at the bottom left of `/quests`. Three new ones every day; they finish by themselves. |
| Abandon a quest | Talk to its NPC and choose to cancel it. Its progress is lost. |
| What doesn't count | Blocks you placed yourself, items you dropped yourself, and anything done in creative mode. |

## Commands

| Command | Permission | What it does |
| --- | --- | --- |
| `/quests [questline]` | `femquests.use` | The quest book, or one questline's page. |
| `/femquests` | `femquests.info` | Help, version, counts, FancyNpcs status, any quest file problems. |
| `/femquests info <player>` | `femquests.info` | A player's active quests (with progress) and finished ones. Works for offline players. |
| `/femquests view <player> [questline]` | `femquests.info` | Opens that player's quest book for you, read only. |
| `/femquests list` | `femquests.admin` | Every questline, its quests and how its NPC is linked; file problems in red. |
| `/femquests start <player> <quest>` | `femquests.admin` | Starts a quest for an online player. |
| `/femquests complete <player> <quest>` | `femquests.admin` | Marks a quest finished without rewards (for fixing stuck players). |
| `/femquests reset <player> <quest\|questline\|all>` | `femquests.admin` | Forgets progress, so the quest(s) can be done again. |
| `/femquests talk <player> <questline>` | `femquests.admin` | Opens that NPC's conversation for a player: for command blocks, other NPC plugins, or FancyNpcs `console_command` actions. |
| `/femquests npc list` | `femquests.admin` | Where each questline's NPC stands, or that it isn't placed yet. |
| `/femquests import betonquest [dry-run\|overwrite]` | `femquests.admin` | Copies progress from BetonQuest. See [Moving over from BetonQuest](docs/betonquest-import.md). |
| `/femquests reload` | `femquests.admin` | Reloads `config.yml`, `messages.yml` and every quest file. Player progress is kept. |

The console can run every command. `femquests.admin` also allows everything `femquests.info` does.

## Permissions

| Permission | Default | Allows |
| --- | --- | --- |
| `femquests.use` | everyone | `/quests` (the quest book) |
| `femquests.info` | nobody (grant it) | `/femquests`, `info` and `view`: looking players' quests up |
| `femquests.admin` | nobody (grant it) | Every `/femquests` command |
| quest `permission:` | | Only players with it are offered that quest (set per quest) |

## Files

| Path | What's in it |
| --- | --- |
| `config.yml` | Conversation style, progress display, tracking, hand-in rules, autosave. See [Settings](docs/configuration.md). |
| `messages.yml` | Every text players and staff see, in MiniMessage (staff replies under `admin:`). A deleted message falls back to the default. |
| `quests/*.yml` | One questline per file; the file name is its id. `examples.yml` documents every option. |
| `betonquest-import.yml` | How BetonQuest tags and objectives map to these quests, for the import |
| `database.mv.db` | Player progress (H2). Back it up only while the server is stopped. |

## Troubleshooting

| Problem | Fix |
| --- | --- |
| A questline is missing or red in `/femquests list` | A mistake in its file. `/femquests list` and the console name it; fix it and `/femquests reload`. |
| Right-clicking the NPC does nothing | Check the FemMobs NPC has `quest: <questline>` (the file name without `.yml`), and `/femquests npc list` shows it placed. |
| A player is stuck on a quest | `/femquests info <player>` shows their progress. `/femquests complete <player> <quest>` finishes it without rewards, `/femquests reset <player> <quest>` lets them redo it. |
| Broken blocks don't count | Blocks the player placed never count for `break`, and creative mode doesn't progress. |
| Hand-in items aren't taken | With `deliver.plain-items-only: true`, renamed or custom items aren't accepted. |
