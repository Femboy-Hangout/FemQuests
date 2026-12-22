# Quests and quest files

[Back to the README](../README.md)

How quests behave in game, and how to write quest files.

- [How quests play](#how-quests-play)
- [Quest files](#quest-files)
- [Daily quests](#daily-quests)
- [Quest options](#quest-options)
- [Objective types](#objective-types)

## How quests play

- **Talking**: right-clicking the NPC shows one conversation page: the NPC's line, details (objective progress, rewards), and answers. `conversation.style: chat` (default) prints it in chat with clickable `[ answers ]`; `dialog` opens a native dialog window instead. Only the newest page's answers work. Bedrock players (Geyser) can't click chat or use dialog windows, so with **Floodgate** on the server a page with answers opens for them as a Bedrock form: the NPC's line and details as its text and one button per answer (colours show as the nearest Minecraft colour). If a form can't be sent, they get a chest menu instead: the NPC's line on a book in the top row, one slot per answer. The log says at start-up whether Bedrock forms are on, and warns once if Floodgate can't be used. The `/quests` book opens for them as Bedrock forms too (`quest-book.bedrock-forms`, on by default): the questlines, then a questline's quests, then one quest with its objectives, rewards and Track / Start buttons, since Bedrock can't hover to read item lore. If a form can't be sent, they get the chest menu.
- **Order**: a questline's quests are offered in order; each unlocks when the previous one is done (plus any `requires:` and `permission:`). Finishing one immediately offers the next in the same conversation.
- **Progress**: whenever an objective moves (one more ore, one more kill), a boss bar shows it for a few seconds, e.g. *⚒ A Miner's Beginning · Iron Ore 9/48*, filled to match. When the quest you **track** has every objective done, a green bar stays up saying it's complete and to return to the NPC (with its location) until you turn it in or stop tracking it; untracked quests never get it. When everything is done the player is told to return to the NPC, with its location.
- **Turning in**: the NPC takes the hand-in items (`deliver` objectives), gives the rewards, and the server is told if `broadcast: true`. A full inventory drops the rest at the player's feet.
- **Abandoning**: when checking in, players can cancel the quest (with a confirmation); progress is lost.
- **Daily quests**: a questline with a `daily:` section (the SMP's `daily.yml` in [examples/quests](examples/quests)) offers a few quests a day from a pool, the same for everyone, each once per day, all reset at midnight. Players start them from the clock button at the bottom left of `/quests` and they finish by themselves, no NPC needed. See "Daily quests" below.
- **Anti-farming**: blocks a player placed never count for `break` objectives (they're remembered in the chunk, so this survives restarts); items a player dropped never count for `pickup`; creative mode doesn't progress block, item or mob objectives.

## Quest files

`plugins/FemQuests/quests/<questline>.yml`, one per NPC. The file name is the questline id. [examples/quests/examples.yml](examples/quests/examples.yml) documents every option; the short version:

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

## Daily quests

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
- The example `daily.yml` has 11 quests (wood, stone, crops, monsters, endermen, skeletons, fishing, breeding, ores, trades, smelting) with small, ore-free rewards about the size of one FemCore `/rewards` daily each (8 bread, 16 torches, 4 bottles o' enchanting, 2 ender pearls, ...) plus 1 XP level, and needs Kyle's Getting Started.

## Quest options

Quest options: `name`, `description`, `icon`, `objectives`, `rewards`, `dialogue`, `turn-in` (default true; false finishes the moment the objectives are done), `repeatable` + `cooldown-seconds`, `requires` (quest ids from any file), `permission`, `broadcast`.

Dialogue keys (quest, then questline, then `messages.yml`): `offer`, `accept`, `decline`, `accepted`, `declined`, `progress`, `missing-items`, `keep-going`, `keep-going-reply`, `abandon`, `abandon-confirm`, `abandon-yes`, `abandon-no`, `abandoned`, `complete`, `finished`, `locked`, `cooldown`. Placeholders: `<quest>`, `<npc>`, `<player>`, plus `<requirement>` and `<time>`.

## Objective types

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
