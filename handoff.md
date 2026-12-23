# FemQuests project handoff

## Goal

FemQuests runs the server's NPC quests. It replaced BetonQuest, which needed seven files per NPC and dozens of `tag`/`folder`/`objective add` actions for a simple "collect X, return to the NPC" chain; FemQuests describes the same chain in one file (NPC, quests in order, objectives, rewards, dialogue) and handles the state itself. It also adds what the BetonQuest setup lacked: a quest book GUI, a progress boss bar, anti-farming, abandoning every quest, chained offers, PlaceholderAPI placeholders and an H2 database for progress.

The move is done: BetonQuest's progress was imported and BetonQuest is no longer on the server. The importer (`/femquests import betonquest`, `BetonQuestImport.kt`) is still in the plugin but isn't needed any more.

Rewards that are custom enchanted books still come from FemEnchants via console commands (`femenchants give <player> femenchants:<book>`); FemMobs mobs can be quest targets through their `forsaken.<profile>` scoreboard tags (`kill` objective `tags:`).

## Project and runtime

- Kotlin JVM plugin, built against Paper API `26.3.build.230-stable` (pinned like FemMobs; bump only after the server updates). Java toolchain 25, Gradle 9.8 wrapper, Kotlin 2.3.20. `paper-plugin.yml` with `api-version: '26.3'`, `folia-supported: true`, and optional FancyNpcs and PlaceholderAPI dependencies (`join-classpath`).
- Player data: embedded H2 2.3.232 (bundled), `plugins/FemQuests/database.mv.db`. PlaceholderAPI is `compileOnly` (`me.clip:placeholderapi:2.11.6`, tested with the 2.12.3 plugin); `FemQuestsExpansion` is only loaded when PlaceholderAPI is enabled.
- FancyNpcs is `compileOnly` (`de.oliver:FancyNpcs:2.11.0`, API matches the 2.12.1 plugin that supports 26.3). `FancyNpcsHook` is only loaded when FancyNpcs is enabled.
- Folia-safe: player work on the player's scheduler, NPC entities on their own scheduler, console reward commands on the global region scheduler, database reads and writes on the async scheduler (or the async pre-login thread). Player data is guarded by `synchronized(data)` because objective events for one player can come from different region threads.
- Install updates with a restart or a PlugManX reload (PlugManX reloads have worked several times without problems). GitHub Actions (`.github/workflows/build.yml`, same as FemMobs) builds every push (any branch) and releases `v<version>` only when `version` in `build.gradle.kts` changes on `main`.

## Branches and versions

- **`main`**: what the live server runs, **1.6.6**. Every version change pushed here makes the workflow publish a GitHub release (`v<version>`); a push that doesn't change the version (docs, this file) releases nothing.
- **`test-server`** and **`skyblock-config`**: were used for work before it went live; both are now the same as `main`. New work can go on a branch and be tried on the local test server (Paper 26.3 build 230) before it's merged into `main`.
- Every change bumps `version` in `build.gradle.kts`.
- Quest-content edits go to `src/main/resources/quests/` **and** the test server's `paper\plugins\FemQuests\quests\` (the plugin only copies its bundled quests on a server's first start). A jar change needs a test-server restart or PlugManX reload; a quest file change only `/femquests reload`.

| Version | Branch | Commit | What's in it |
| --- | --- | --- | --- |
| 1.0.0 | `main` | `4d47dd1` | Questlines, conversations, quest book, objectives, FancyNpcs hook, BetonQuest import, YAML player files. |
| 1.1.0 | `main` (live) | `fa433dc` | H2 database instead of YAML files (old files migrate automatically), PlaceholderAPI placeholders, reworked boss bar (see Usage). Released as `v1.1.0`. |
| 1.2.0 | `test-server` | `7243038` | Quest rework and unlock tiers (see "Quest design"), NPC locations taken from the real NPC, `npc spawn all` / `npc list`, objectives listed under offers, locked quests naming what to finish, Glacius removed. |
| 1.3.0 | `test-server` | `980464f` | "Quest unlocked" notification, one message style for everything. |
| 1.3.1 | `test-server` | `0bf5a25` | New questline: The Forge (Brom). |
| 1.4.0 | `test-server` | `f5752d3` | New objectives `biome` and `trade`; questlines Nether Trader (Zuri) and The Merchant (Silas). |
| 1.4.1 | `test-server` | `99c5da9` | The Void (Seraph, the End); no server announcements; Zuri's first stage shorter. |
| 1.4.2 | `test-server` | `3f7bf2e` | Fixes found by the full playthrough test of the new questlines. |
| 1.4.3 | `test-server` | `d8de5c5` | Reward rebalance across all questlines; potion rewards (see "Current rewards"). |
| 1.4.4 | `test-server` | `bc106b7` | New questline: The Pillager Threat (Captain Thorne). |
| 1.5.0 | `test-server` | `ad054b2` | Quest book redesign. |
| 1.5.1 | `test-server` | `8c5757e` | Kyle's Lifesteal quest replaced by First Steps (Kyle, a starter questline). Four new tier 4 questlines: The Lush Caves (Willow), The Sunken Temple (Captain Marlowe), The Trial Chambers (Ostrava), The Wither (Morwen). |
| 1.6.0 | `main` | (see git log) | Daily quests (`daily:` questlines, `daily.yml`); NPC creation commands removed (NPCs are FemMobs NPCs). |
| 1.6.1 | `main` | (see git log) | A player whose database rows can't be read is never saved over them (was: an empty copy replaced their progress). |
| 1.6.2 | `main` | (see git log) | `femMobsReadyQuestlines(Player)` for FemMobs 2.1.7: quest NPCs glow for a player with a quest ready to turn in. The End City's shells: `deliver` with new `keep: true` (carried at turn-in, kept) instead of `pickup`, so shells from before the quest count (End City shulkers don't respawn). |
| 1.6.3 | `main` | `e095f45` | Conversations for Bedrock players: with Floodgate, a conversation page with answers opens as a Bedrock form. |
| 1.6.4 | `main` | `08d1f90` | Bedrock forms that actually open (Floodgate reached through its own class loader); chest-menu fallback. |
| 1.6.5 | `main` | `677b617` | The quest book as Bedrock forms. |
| 1.6.6 | `main` | `84b89d2` | Staff replies and time words in `messages.yml`, `main-world`. |
| 1.6.7 | `main` | `8b8bc47` | Season wipe (`/femquests wipedata`, owner-only confirm menus). |
| 1.6.8 | `main` | `afd128d` | Clean first start (empty `quests/`, examples in `docs/examples/quests/`), Paper 26.4 support. |
| 1.6.9 | `main` | `95d6a50` | Native Geyser + Floodgate + Cumulus (`SimpleForm`/`ModalForm`) API bridges + ViaVersion protocol support (`ViaSupport.kt`, Dialog `< 1.21.6` chat fallback, Bedrock FancyNpcs tap support). |

### Changelog

Reward details in the entries before 1.4.3 are out of date; "Current rewards" below is what the quest files give now.

**1.6.9** (native crossplay: Geyser + Floodgate + Cumulus + ViaVersion)
- Upgraded `BedrockForms.kt` from reflection-only Floodgate to native `compileOnly` Floodgate (`2.2.5-SNAPSHOT`), Geyser (`2.12.2-SNAPSHOT`), and Cumulus (`SimpleForm` + `ModalForm`) bridges with `Geyser-Spigot`, `floodgate`, and `ViaVersion` optional soft dependencies (`join-classpath: true`) in `paper-plugin.yml`. Supports Floodgate-only, Geyser-only, both, or neither with zero `NoClassDefFoundError`.
- Added `ViaSupport.kt` (`compileOnly("com.viaversion:viaversion-api:5.13.2")`) so `conversation.style: dialog` gracefully degrades to chat for ViaVersion Java clients older than MC 1.21.6 (protocol `< 771`), and fixed Bedrock no-button pages so `player.showDialog(...)` is never sent to Bedrock players.
- Added Cumulus `ModalForm` for quest abandon confirmation, Bedrock left-click/tap support in `FancyNpcsHook.kt`, and `CrossplaySupportTest.kt`.
- Live (2026-12-23): 1.6.9 in `plugins/` (1.6.8 kept as `FemQuests-1.6.8.jar.old`), one `plm reload FemQuests`: 18 questlines, 62 quests, Bedrock forms on through Floodgate (the joined classpath survives a plm reload), no warnings or errors. ViaVersion isn't installed there.

**1.6.8** (clean first start, Paper 26.4)
- A new server gets an empty `quests/` folder: no questlines are bundled (`BUNDLED_QUESTS` is empty). The SMP's 17 questlines, `daily.yml` and the `examples.yml` reference moved to `docs/examples/quests/` to copy by hand. `betonquest-import.yml` is only written when the import runs. Bundled `tracking.auto-track: false` (the code default for a config without the line stays `true`, so live is unchanged).
- Why: FemQuests is reused on the skyblock, which should start clean; anything from the SMP is copied over by hand.
- Paper 26.4: built against 26.3 (the oldest supported), the same jar runs on 26.4. `-PpaperBuild=26.4.1.build.83-alpha` compiles, and the Paper method references of both builds are identical. Boot-tested on Paper 26.3 build 277 and 26.4.1 build 83, fresh and with the 18 example questlines (loaded, no errors).

**1.6.6** (skyblock-ready configs)
- FemItems and FemMobs are also used on a skyblock server, so FemQuests' wording and world had to be configurable too.
- Every `/femquests` reply is in `messages.yml` under `admin:` (`Msg.text`/`reply`/`tellText`/`Msg.plain`); a reply's colour follows the bundled wording, so rewording keeps the tone.
- `units:` for how times are written (`Text.duration`), `conversation.requirement-permission`, the book's page arrows and "unlocking it" are in `messages.yml` too.
- `main-world`: the world a quest location without one is in (default: the server's first world; it used to be "world"). `QuestLoader` uses it.
- `MessageKeysTest` checks that every key the code uses exists in the bundled `messages.yml`.

**1.6.3 – 1.6.5** (Bedrock players)
- Bedrock players (Geyser + Floodgate) can't click chat answers or use Java dialog windows. A conversation page with answers opens for them as a Bedrock form (the NPC's line at the top, one button per answer); if a form can't be sent, a chest menu with one slot per answer opens instead. Java players see no change, and without Floodgate nothing changes.
- 1.6.4 fixed the Floodgate hook, which had failed quietly (Bedrock players were treated as Java players): FemQuests now reaches Floodgate through its own class loader. The log says at start-up whether Bedrock forms are on and warns once when something goes wrong.
- 1.6.5: `/quests` as forms too: the questlines, then a questline's quests, then one quest with its objectives, rewards and Track / Start buttons (Bedrock can't read item lore in chest menus). Staff viewing someone's book get the same forms, read-only. `quest-book.bedrock-forms: false` turns it off. New `book.form-*` messages.

**1.6.0** (daily quests; NPCs are FemMobs NPCs)
- FemQuests no longer creates NPCs: `/femquests npc bind`, `unbind`, `spawn` and `spawn all` are gone, and so is `npcs.yml` (the spots they saved; an old file is ignored). Quest NPCs are FemMobs NPCs: FemMobs' bundled `npcs.yml` has one per questline with `quest: <questline>` (jack, farmer_joe, old_finn, kyle, jade, hilda, brom, silas, experius, arcane_brewer, zuri, thorne, seraph, willow, marlowe, ostrava, morwen), not placed. The link lives in that config, so it holds before an NPC is placed: at launch, `/femmobs npc import quests` places the 7 with a quest-file `npc.location` (jack, farmer_joe, old_finn, jade, hilda, experius, arcane_brewer), and `/femmobs npc movehere <id>` places the rest (kyle and the nine newer ones). Since 2026-12-01 the nine newer NPCs have their own skins (FemMobs `skins/<id>.png`). `/femquests talk <player> <questline>`, entities tagged `femquests.npc.<questline>` and FancyNpcs NPCs named in `npc.fancynpcs` still work too. The newer questlines no longer name a FancyNpcs NPC; the ported ones keep the live FancyNpcs UUIDs, which `/femmobs npc import quests` copies spots and looks from. `npc list` says which FemMobs NPCs aren't placed yet. The FancyNpcs-missing warning only shows when FemMobs isn't installed either.
- FemMobs, verified live (Paper 26.3-230, FemMobs built from its working tree, 8/8): FemMobs writes its bundled NPCs on first start and every questline but the daily one has exactly one (17 for 17); unplaced NPCs are already linked (`npc list`: "no placed FemMobs NPC with quest: forge"); placing Brom (adding a location to npcs.yml + `/femmobs reload`, as `movehere` does) spawns one mannequin, clicking it says what to finish while The Forge is locked and offers it once `mining_q1` is done, and FemQuests uses his spot. An earlier run (7/7) also covered a FemMobs NPC with `quest: daily` and accepting through a FemMobs NPC.
- FancyNpcs, also verified live (FancyNpcs 2.12.1, 10/10), for the live server until it moves over: right-click opens the questline in chat and dialog style, left-click doesn't, NPCs linked by name or UUID both work, `talk` objectives count them, positions are used. FancyNpcs API failures are logged once. FancyNpcs drops NPCs created in the first seconds after startup (it loads its saved NPCs then).
- The FemMobs bridge: FemMobs calls `femMobsOpenQuestline(Player, String)`, `femMobsNpcTalk(Player, Set<String>)`, `femMobsQuestlines()`, `femMobsQuestNpcs()` and `femMobsReadyQuestlines(Player)` (questlines with a quest ready to turn in, for FemMobs' glow; never blocks) on the FemQuests plugin by reflection; FemQuests calls `femQuestsNpcLocation(String)` on FemMobs (checked before FancyNpcs). Keep those names and signatures. Both sides switch to the player's thread (Folia-safe).
- New questline option `daily:` (`pick`, `timezone`, `requires`). Its quests are a pool: each day `pick` of them are offered, the same for everyone (seeded by the date and questline id), each once per day; at midnight (in `timezone`, blank = server clock, like FemCore's rewards) everything resets. A quest started on an earlier day stays active until finished or abandoned. Quests in a daily questline are repeatable, finish by themselves (`turn-in` defaults to false), and get `daily.requires` added to their `requires`.
- Quest book: daily questlines sit on the bottom row of the main page (slots 46 and 52, up to two), not in a tier row, and are left out of the header totals. Their page shows today's quests (no connectors), today's progress and the time to the reset; clicking an available one starts it. Status "★ Done for today · new quests in <time>". New `messages.yml` keys: `notify.unlocked-daily`, `book.status-daily-done`, `book.click-start`, `book.daily-*`, `daily.not-today`, two help lines.
- Reward fixes (2026-12-01): no beacon (Morwen's finale holds a Nether Star's worth; now a Looting II book); Brom's finale (24 diamonds of armor + 4 scrap) gives an anvil, a Protection II book and the rib trim instead of two trims; Zuri's Bastion Raid adds a Soul Speed II book and 2 golden apples; The End City's shulker shells are picked up and kept (`pickup`), so the shulker box is a gain; The Lush Caves doubled (32 glow berries, 64 moss; 8 glow squid, 8 ink, 8 frames; 6 axolotls, 2 spore blossoms, 8 azaleas, plus 8 amethyst clusters). Jade's and Willow's diamond pickaxes stay (Jade's next quest needs ancient debris; Willow is tier 4). `ENCHANTED_BOOK` item rewards now store their `enchantments:` (usable in an anvil; they used to be applied to the book itself) and show as "Enchanted Book (Looting II)". Live-tested 5/5: every file loads, the Bastion Raid offer lists the book, finishing gives a stored Soul Speed II book with the other items, Morwen offers Looting II.
- Dialog style: accepting or declining a quest closes the window after `conversation.clear-after-seconds` (default 4, 0 = off), unless the player opened another page in the meantime. Chat style keeps the messages (a blank-line "clear" was tried and dropped: chat can't delete single lines, so it pushed away other chat too). Live-tested (accept closes it 2-6 s later, see staff lookups).
- Staff lookups: new permission `femquests.info` (default false; `femquests.admin` includes it) allows `/femquests info <player>` and the new `/femquests view <player> [questline]`; every other `/femquests` subcommand still needs `femquests.admin`, and `/femquests help` only lists what the sender can use. `info` now lists finished quests by name, grouped by questline in book order with a count ("Timber (Jack) 2/3: ..."; daily quests with ×n), plus ids no longer in the quest files. `view` opens the player's quest book (works offline) read-only: same pages, titled "<player>'s Quests", clicks don't track or start anything, locked quests show their objectives too, finished quests show "Last finished » <date>". Another player's book never reads their inventory, so deliver objectives show saved progress. New `messages.yml` keys: `book.title-other`, `book.questline-title-other`, `book.header-read-only`, `book.finished-at`. Tested 2026-12-01 with two fake players (Target, Staff) on Paper 26.3-230 with FemMobs and LuckPerms, 13/13: info by name and questline; help showing a `femquests.info` holder only info/view; reset/complete refused for them; view of an online and an offline player titled "Target's Quests" with "Viewing only"; "Last finished" on finished quests; clicking an active quest in someone else's book changes no tracking; the staff member's own `/quests` unchanged; gray book corners; FemMobs `npc import quests` placing 7 and a second run none; placed Jack spawning and, clicked, giving his intro and the Timber offer in a dialog that closes 2-6 s after accepting; no errors.
- Finishing the required quest sends "🔓 Daily quests unlocked » ☀ Daily Quests · open /quests" (once, not once per quest).
- `daily.yml`: ☀ Daily Quests, 3 a day from 11, unlocks after `starter1` (Kyle's Getting Started): Firewood (32 logs → 16 scaffolding), Quarry (64 stone → 16 torches), Harvest (32 grown crops → 16 bone meal), Night Patrol (10 monsters → 4 bottles o' enchanting), Enderman Hunt (3 endermen → 2 ender pearls), Bone Collector (8 skeletons → 16 arrows), Catch of the Day (6 fish → 8 cooked salmon), Ranching (breed 4 animals → 8 steak), Mining Trip (12 coal, 6 iron ore → 4 golden carrots), Market Day (3 trades → 4 bottles o' enchanting), Smeltery (smelt 16 → 8 bread). Every one also gives 1 XP level. Rewards are sized like one FemCore `/rewards` daily each (that file's dailies: 8 bread, 16 torches, 4 bottles, 16 bone meal, 2 pearls): ore-free, no emeralds.
- Tested: unit tests for the daily pick (stable within a day, file order, pool ≤ pick, reset time); live on Paper 26.3-230, 9/9: the real `daily.yml` loads and its page shows 3 quests, both daily buttons on the main page, locked dailies can't be started, the unlock message, starting from the book and auto-finishing with rewards, no second run the same day, the other quests still startable, no errors. The midnight rollover itself is only unit-tested.

**1.5.1** (more tier 4 questlines)
- `lushcaves.yml`: Willow the cave keeper (FancyNpcs name `willow`), after `siphon3`. Glowing Caves (find a lush cave, pick up 16 glow berries, break 24 moss blocks), Glow Squid (4 glow squid, pick up 4 glow ink sacs, craft 4 glow item frames), The Axolotls (breed 3 axolotls, pick up a spore blossom, plant 4 flowering azaleas). Replaced a Deep Dark questline (Mira) that leaned on one-time Ancient City loot.
- `ocean.yml`: Captain Marlowe (FancyNpcs name `marlowe`), after `alchemist3`. Under the Waves (any deep ocean biome, 12 drowned, brew 3 water breathing), The Monument (10 guardians, pick up 8 prismarine crystals, break 32 monument prismarine), The Elder Guardians (3 elder guardians, pick up 3 wet sponges and 16 prismarine shards). Nothing depends on one-time structure blocks: guardians respawn, and the elder guardians come back with FemMobs' structure reset (any `ELDER_GUARDIAN` counts).
- `trials.yml`: Ostrava (FancyNpcs name `ostrava`), after `pillager3`. The Trials Begin (pick up 3 trial keys, 6 bogged), Winds of the Breeze (4 breezes, pick up 4 breeze rods, craft 8 wind charges), The Ominous Trials (pick up 2 ominous trial keys, 6 breezes).
- `wither.yml`: Morwen the bone witch (FancyNpcs name `morwen`), after `nether3`. The Fortress (20 wither skeletons, 6 blazes, break 16 soul sand/soil), Fire and Tears (4 ghasts, pick up 2 ghast tears and 8 blaze rods), Sealing the Skulls (20 more wither skeletons, bring 3 wither skeleton skulls). The Wither is never fought, on purpose: the skulls are handed in so fewer Withers get summoned.
- `starter.yml` replaces `lifesteal.yml`: Kyle's blood slide quest (and with it the Lifesteal book as a quest reward) is gone, and Kyle (FancyNpcs name now `kyle`, was `lifesteal_quest`) is a guide with First Steps, a starter questline (tier 1, open, first in the book): Getting Started (16 dirt, 8 logs, craft a crafting table and a wooden pickaxe), A Little Farm (craft a hoe, plant 8 wheat, harvest 8 grown wheat, bake 3 bread), The Village (one trade with a villager, craft a bed and 16 torches). The `lifesteal` import mapping is removed, so BetonQuest Lifesteal progress isn't imported. On live, the FancyNpcs NPC `lifesteal_quest` has to be renamed or recreated as `kyle`, or Kyle won't open anything.
- `/quests` is the only command for the book now (`quest-book.aliases` defaults to `[]`; it was `[journal, questbook]`), and the main page's title is "✦ Quests" (`book.title`).
- All four are tier 4 (Master row in the book, now 5 questlines). Added to `BUNDLED_QUESTS`, so a fresh server gets them; existing servers need the files copied into `plugins/FemQuests/quests/`.
- Checked on a scratch Paper 26.3-230: 17 questlines, 49 quests, no file problems. Not yet played through.

**1.5.0** (quest book redesign)
- Main page (6 rows): gray glass frame (pink corners until 1.6.0) (panes have no tooltip); the player's head as a header (quests finished with a progress bar, questlines finished, active quests, tracked quest); one row per difficulty tier with coloured label panes at both ends (Beginner, Skilled, Veteran, Master, Legend; the tier is worked out from each questline's first quest's `requires:`); questlines spaced out when a row has 4 or fewer; tracked quest (compass), close, and a "How quests work" book along the bottom. Falls back to a plain grid if there are more than 4 tiers or 7 questlines in a tier.
- Questline page (5 rows): same frame, the questline as header, its quests as a path with connector panes between them (green once the quest before is done), Back and Close.
- Progress bars (`▰▰▰▱▱▱▱▱`) on questlines, objectives and the header; questlines with an active quest glow; finished questlines say so; locked quests are gray dye with a gray name and what unlocks them.
- Coloured window titles, a click sound (`sounds.book-click`), and every text in `messages.yml` under `book:` (new: header lines, tier names and lore, help lore, book objective lines with `<bar>`).
- Tested on Paper and Folia: the questline page's frame, header, path and connector are drawn and tracking by click works; with all 13 questlines the main page puts each tier in its own row exactly as designed.

**1.4.4**
- `pillager.yml`: Captain Thorne (FancyNpcs name `thorne`), tier 3 after `ls2`. Scouting the Outpost (12 pillagers, pick up 2 pillager crossbows), The Raid (2 ravagers, 4 vindicators, 2 witches, 8 pillagers), The Evoker (an evoker, 3 vexes, pick up its totem). The pickups only count mob drops, so a crafted crossbow or Hilda's totem doesn't count (an ominous banner can't be told apart from a crafted white banner, so it isn't asked for).
- Live-tested on Paper 26.3-230 and Folia 26.3-28 (7/7 each): locked before `ls2`, all three stages played through, a player-dropped crossbow not counting, rewards received.

**1.4.3** (reward rebalance)
- Every questline follows one reward pattern. Stage 1: plain (unenchanted) gear or basics, 2 emeralds, 3 XP levels. Stage 2: one lightly enchanted item (one low enchant, e.g. Efficiency I, Protection I, Multishot), a consumable, 3 emeralds, 5 XP levels. Stage 3: the enchanted book or a signature item, 4-5 emeralds, 8 XP levels (tiers 1-2) or 10-12 (tiers 3-4). The Merchant pays slightly more emeralds (3/4/6). Kyle's Lifesteal is unchanged.
- Removed: diamonds as rewards, enchanted golden apples except The Void's finale, the netherite upgrade template and ingot (Brom now gives rib and snout armor trim templates), netherite scrap (Zuri now gives the Pigstep disc), multi-piece enchanted armor sets.
- Item rewards can be potions: `{ material: POTION, potion: long_fire_resistance, amount: 2 }` (also splash/lingering potions and tipped arrows).
- NPC lines that named a reward were updated to match.

**1.4.2** (fixes from a full playthrough test)
- Visit and biome objectives also count after `/tp`, `/home` or a portal, and while standing still: checked on teleport/world change and every 2 seconds for online players (Folia doesn't report every teleport).
- Furnace pickups count once even if the furnace remembers several recipes (Paper fires `FurnaceExtractEvent` once per remembered recipe).
- The Void, The Outer Islands: "collect 16 chorus fruit" (pickup) instead of "break 32 chorus plants". Breaking the bottom of a chorus tree drops the whole tree, but only the one block hit would have counted.
- Tested: a fake player played all 12 stages of The Forge, The Merchant, the Nether Trader and The Void with real actions (furnace pickups, crafting-table clicks incl. a shift-click craft of 12 eyes of ender, mob kills, block breaking, villager and wandering-trader trades incl. shift-click, biomes), accepting and turning in through the NPC dialogs: 15/15 on Paper 26.3-230 and Folia 26.3-28. The 19-step regression suite passes on both.

**1.4.1**
- `theend.yml`: Seraph the wanderer (FancyNpcs name `seraph`), tier 4 after `nether3`. Eyes of Ender (16 endermen, craft 12 eyes, bring 8 pearls → Feather Falling IV diamond boots, 16 pearls), The Outer Islands (visit the End Highlands, collect 16 chorus fruit, smelt 8 popped chorus fruit → ender chest), The End City (4 shulkers, bring 2 shulker shells, 16 End City purpur → shulker box, 1 enchanted golden apple). No dragon fight.
- No quest broadcasts any more (`broadcast:` removed everywhere; the option still exists, see `examples.yml`).
- Zuri's Into the Nether visits only the crimson and warped forests (was all five Nether biomes).

**1.4.0**
- New objective `biome` (walk into any of `biomes:`, checked on every block moved and when the quest starts) and `trade` (Paper's `PlayerTradeEvent`: each trade with a villager or wandering trader; filter by `professions:`, `entities: [WANDERING_TRADER]`, `items:` for the result). Both are in `examples.yml` and the README table.
- `nether.yml`: Zuri the Nether trader (FancyNpcs name `zuri`), tier 3 after `mining_q2`. Into the Nether (visit all five Nether biomes, 16 crimson and 16 warped stems → gold helmet and boots with Fire Protection II), Gold Rush (8 hoglins, 10 zombified piglins, bring 32 gold nuggets and 8 ingots → Multishot/Quick Charge crossbow), Bastion Raid (2 piglin brutes, bring 4 gold blocks and 1 gilded blackstone → 2 netherite scrap, 8 blaze rods, piglin head, broadcast). The Wither was dropped as too hard for this tier.
- `merchant.yml`: Silas the merchant (FancyNpcs name `silas`), tier 2 after `replenish1`. Making Deals (3 farmer trades, 5 any), Trade Routes (visit desert, savanna, snowy plains, taiga; 3 librarian and 2 cleric trades → spyglass, compass), Master Merchant (5 smith trades, 3 wandering trader trades, 20 any → bell, 16 emeralds, broadcast).
- Live-tested: a biome objective completes in that biome; two real farmer trades count while a librarian objective stays at 0.

**1.3.1**
- New questline `forge.yml`: Brom the blacksmith (FancyNpcs name `brom`), tier 2 after `mining_q1`; the last stage also needs `mining_q2`. Apprentice Smith (smelt 32 iron, 16 copper, craft an anvil → Protection II iron chestplate), Journeyman (smelt 16 gold, craft a full iron set and 4 lanterns → Unbreaking shield and iron pieces), Master of the Forge (craft a full diamond set, smelt 4 netherite scrap → netherite upgrade template, 1 netherite ingot, broadcast). Finishing Jade's first quest now unlocks both Experius and Brom.

**1.3.0**
- Finishing a quest that another NPC's quest `requires` sends *🔓 Quest unlocked » ✧ Apprentice Enchanter · talk to Experius (46, 67, 1)* plus a chime (`sounds.unlock`). Only for quests that just became available; the same NPC's next quest isn't announced (that NPC offers it on the spot).
- Every player-facing message in `messages.yml` follows one style (see "Message style"). Wording: objectives done is now **Quest complete** (return to the NPC), turning in is **Rewards claimed**; before, both said "complete".
- Sounds missing from an older `config.yml` use their defaults instead of being silent.

**1.2.0**
- Unlock tiers: Jack, Farmer Joe, Old Finn open; Jade after `timber1`; Hilda after `replenish1`; Experius after `mining_q1`; Alchemist after `ls2`; Kyle unchanged. Locked NPCs and the book say what to finish ("Finish ♣ Apprentice Lumberjack for Jack"). Questlines sorted by `order:`.
- Offers list each objective (*▪ Oak Logs ×40*) and the rewards under the NPC's line.
- Rewards rebalanced and quest content reworked (see "Quest design"). Glacius removed.
- "Return to <npc>" messages, boss bar, book and `%femquests_tracked_npc_location%` use the NPC's real position (FancyNpcs NPC, else the entity from `npc spawn`/`npc bind`, else the file's `npc.location`). Entity NPC spots are saved in `plugins/FemQuests/npcs.yml`.
- New `/femquests npc spawn all` (every questline's NPC in a circle around you; spawning again moves them) and `/femquests npc list`.

### Message style

All messages share the FemItems/FemMobs palette, so they read as one plugin:
- Icon by meaning: pink ✦ (neutral: started, tracking), green ✔ (good: objective done, quest complete), red ✖ (bad: abandoned, inventory full), gold ★ (rewards claimed, broadcasts), aqua 🔓 (unlocked).
- Then a lavender (`#c084fc`) label, `»`, the quest name, and `·` details in gray (`#a1a1aa`), with names, numbers and places in white.
- Sub-lines: `  ↳` for rewards, `  ▪` for objectives. NPC names in pink (`#ff7eb6`), answer buttons in lavender (red for "abandon").
- Quest files' own story lines (e.g. the old Lifesteal slide messages) keep their own colours.
- Boss bars from other plugins (FemMobs events, etc.) don't clash: the client stacks every bar as its own row at the top of the screen.

## Usage

1. Put the jar in `plugins/` and restart. Grant staff `femquests.admin` (`/lp group admins permission set femquests.admin true`; defaults to false, ops included). Every player has `femquests.use`, which is the `/quests` book (their own progress only). Helpers who should only look players up get `femquests.info` (`/femquests info` and `view`, nothing that changes progress; also false by default).
2. NPCs: FemQuests doesn't create them (since 1.6.0). They're FemMobs NPCs with `quest: <questline>`; FemMobs ships one per questline, unplaced, so at launch place each with `/femmobs npc movehere <id>`. `/femquests npc list` shows which are placed.
3. Edit `plugins/FemQuests/quests/*.yml` (see `examples.yml`) and `messages.yml`, then `/femquests reload`.
4. Boss bar: when an objective moves (one more ore, one more kill) it shows that objective for `progress.boss-bar-seconds` (5), e.g. *⚒ A Miner's Beginning · Iron Ore 9/48*, filled to match. When the **tracked** quest has every objective done, a green bar stays up ("complete! · Return to Jade (-19, 68, -6)") until it's turned in or untracked; untracked quests never get it, and hand-in-only quests are left out. The action bar line is off by default (`progress.action-bar`).
5. Tracking: accepting a quest tracks it (`tracking.auto-track: true`); players can change it by clicking an active quest in `/quests`. The tracked quest drives the lasting bar, the `%femquests_tracked...%` placeholders and the glow in the book.
6. Placeholders (with PlaceholderAPI): see the README table, e.g. `%femquests_tracked% &7%femquests_tracked_objective_plain%` for a scoreboard line.

## Quest design (1.2.0)

- Difficulty tiers via `requires:` on each chain's first quest, and `order:` for the book. Tier 1, open: Timber (Jack), Replenish (Farmer Joe), Fishing (Old Finn), First Steps (Kyle; since 1.5.1, in place of his Lifesteal quest). Tier 2: Autosmelt (Jade) needs `timber1`; Last Stand (Hilda) needs `replenish1`; The Forge (Brom) needs `mining_q1` (its last stage `mining_q2`); The Merchant (Silas) needs `replenish1`. Tier 3 also has the Nether Trader (Zuri), after `mining_q2`, and The Pillager Threat (Captain Thorne), after `ls2`. Tier 4: The Void (Seraph) and The Wither (Morwen), after `nether3`; The Lush Caves (Willow), after `siphon3`; The Sunken Temple (Captain Marlowe), after `alchemist3`; The Trial Chambers (Ostrava), after `pillager3`. A tier 4 questline must require a tier 3 quest: requiring a tier 4 quest would make a fifth tier, and the book's main page only fits four rows. Tier 3: Experience Siphon (Experius) needs `mining_q1`; Alchemist needs `ls2`. Locked NPCs say which quest to finish and for whom.
- Reward pattern (since 1.4.3, see "Current rewards"): stage 1 plain gear or basics, stage 2 one lightly enchanted item, stage 3 the enchanted book or a signature item; small emerald amounts and XP levels on every stage. No refunds of what was just gathered.
- Changes: Timber III adds dark oak and cherry logs. Jade I is 32 coal / 16 copper / 16 iron; II gives a diamond pickaxe and 3 diamonds; III is lighter (96 iron, 12 diamond ore) and its labels say where emeralds and debris are. Replenish II adds melons and pumpkins, III sugar cane. Fishing has three stages now (`fishing`, `fishing2`, `fishing3`: tropical fish, then treasure). Hilda's drops are handed in (`deliver`) as her lines say, and rewards are toned down (shield, enchanted sword, totem). Alchemist needs 6/9/9 potions (one brew makes 3), the last stage splash potions. Experius mostly unchanged, smaller final.
- Import: amounts are capped at the new numbers; new objectives (Timber III dark oak/cherry, Replenish II/III extras) start at 0 for imported players; Hilda's hand-ins and Glacius aren't imported.

## Current rewards (1.4.3)

The rule every questline follows, so new quests stay in line:

| | Stage 1 | Stage 2 | Stage 3 |
| --- | --- | --- | --- |
| Gear | Plain, unenchanted | One item with one low enchant (Efficiency I, Protection I, Sharpness I, Multishot, Feather Falling III) | The FemEnchants book, or a signature item (Old Finn's Rod, armor trims, Pigstep, potions) |
| Emeralds | 2 | 3 | 4-5 (Silas: 3 / 4 / 6) |
| XP levels | 3 (5 in tiers 3-4) | 5 (8 in tiers 3-4) | 8 (tiers 1-2), 10-12 (tiers 3-4) |

Not given anywhere: diamonds, netherite (template, ingot or scrap), enchanted armor sets or multi-enchant armor, enchanted golden apples (except one in The Void's finale), server broadcasts.

| NPC | Stage 1 | Stage 2 | Stage 3 |
| --- | --- | --- | --- |
| Jack | 8 bread, 16 torches, 2 em, 3 XP | Iron axe (Eff I), 8 beef, 3 em, 5 XP | Timber book, 2 golden apples, 4 em, 8 XP |
| Farmer Joe | 16 bone meal, 8 bread, 2 em, 3 XP | Iron hoe (Eff I), 8 golden carrots, 3 em, 5 XP | Replenish book, 2 golden apples, 4 em, 8 XP |
| Old Finn | Rod, boat, 8 salmon, 2 em, 3 XP | Rod (Lure II, Unb I), 2 water breathing potions, 3 em, 5 XP | Old Finn's Rod (Luck III, Lure III, Unb III), name tag, 4 em, 8 XP |
| Jade | Iron pickaxe, 32 torches, 2 em, 3 XP | Diamond pickaxe (Eff I), 8 beef, 3 em, 5 XP | Autosmelt book, 2 golden apples, 5 em, 10 XP |
| Hilda | Shield, 12 beef, 2 em, 3 XP | Iron sword (Sharp I), 2 golden apples, 3 em, 5 XP | Last Stand book, totem, 5 em, 10 XP |
| Brom | Iron helmet, 8 bread, 2 em, 3 XP | Iron chestplate (Prot I), 4 lanterns, 3 em, 5 XP | Anvil, Protection II book, rib armor trim, 5 em, 10 XP |
| Silas | 4 golden carrots, 3 em, 3 XP | Spyglass, compass, 4 em, 5 XP | Bell, 2 golden apples, 6 em, 8 XP |
| Experius | 6 bookshelves, 16 lapis, 2 em, 5 XP | Iron pickaxe (Eff II), 24 lapis, 3 em, 8 XP | Experience Siphon book, 2 golden apples, 5 em, 12 XP |
| Arcane Brewer | 16 nether wart, 2 blaze rods, 2 em, 3 XP | 2 ghast tears, 16 glowstone, 16 redstone, 3 em, 5 XP | 3 Healing II, 2 long Fire Resistance, 4 dragon's breath, 5 em, 10 XP |
| Zuri | Gold helmet, 2 Fire Resistance potions, 2 em, 3 XP | Crossbow (Multishot), 8 golden carrots, 3 em, 5 XP | Soul Speed II book, Pigstep disc, piglin head, 2 golden apples, 5 em, 10 XP |
| Captain Thorne | Crossbow, 32 arrows, 2 em, 5 XP | Shield (Unb I), 8 golden carrots, 3 em, 8 XP | *Thorne's Banner*, Vex armor trim, 2 golden apples, 5 em, 10 XP |
| Kyle | Stone pickaxe and sword, 8 cooked chicken, 2 em, 3 XP | Iron shovel (Eff I), 8 potatoes, 3 em, 5 XP | Bundle, 2 golden apples, 4 em, 8 XP |
| Seraph | 3 Slow Falling potions, 8 ender pearls, 2 em, 5 XP | Diamond boots (Feather Falling III), ender chest, 3 em, 8 XP | Shulker box, 1 enchanted golden apple, 5 em, 12 XP (the shells are now picked up and kept, not handed in) |
| Willow | 3 long Night Vision, 8 baked potatoes, 2 em, 5 XP | Diamond pickaxe (Fortune I), 8 golden carrots, 3 em, 8 XP | Wild armor trim, 2 golden apples, 5 em, 12 XP |
| Captain Marlowe | Turtle helmet, 8 salmon, 2 em, 5 XP | Iron boots (Depth Strider I), 2 long Water Breathing, 3 em, 8 XP | Conduit, 2 golden apples, 5 em, 12 XP |
| Ostrava | Iron sword, 8 beef, 2 em, 5 XP | Bow (Power I), 2 long Swiftness, 3 em, 8 XP | Flow armor trim, 2 golden apples, 5 em, 12 XP |
| Morwen | 3 long Strength, 8 porkchops, 2 em, 5 XP | Diamond sword (Smite I), 2 Regeneration II, 3 em, 8 XP | Looting II book, 2 golden apples, 5 em, 12 XP |

## Files

- `build.gradle.kts`, `build-plugin.bat` (output `build/libs/FemQuests-<version>.jar`), `.github/workflows/build.yml`, `.run/Clean Build Plugin.run.xml`.
- `Quests.kt`: the model (`Questline`, `Quest`, `Objective`, `Rewards`, `QuestRegistry`, `DailySpec` and `Questline.todays()` for daily questlines) and `QuestLoader`, which reads `quests/*.yml`. A broken file is skipped with its errors listed; duplicate quest ids and unknown `requires` are reported.
- `QuestService.kt`: quest states (active, ready, done, available, locked, cooldown), start/abandon/complete, hand-ins, rewards, progress counting with feedback, and the progress boss bar (a few seconds after an objective moves, for that objective; and a lasting green "complete, return to <npc>" bar only for the tracked quest once its objectives are done).
- `Objectives.kt`: one listener per objective type, plus `PlacedBlocks` (player-placed blocks stored as packed ints in the chunk's PDC, max 4096 per chunk) so placed blocks never count for `break`.
- `Conversations.kt`: the NPC conversation flow (offer → accept/decline, check-in with progress and abandon-with-confirmation, turn-in that chains into the next offer, finished/locked/cooldown) and drawing it in chat (Adventure click callbacks) or as a Paper dialog. A session id makes old buttons stop working.
- `Npcs.kt`: NPC clicks from any source (entities tagged `femquests.npc.<questline>`: opens the questline, cancels trades and damage), click debounce, `talk` objectives, and where each NPC stands. `FancyNpcsHook.kt`: FancyNpcs clicks (right-click only), NPC positions, and `describe` for `/femmobs npc import quests`. FemMobs NPCs (`/femmobs npc`, `quest: <questline>`): FemMobs calls `FemQuestsPlugin.femMobsNpcTalk`, `femMobsOpenQuestline` and `femMobsQuestlines` by reflection, and `Npcs.locationText`/`describe` ask FemMobs' `femQuestsNpcLocation` (before FancyNpcs and `npc.location`). Keep those names and signatures.
- `QuestBook.kt`: `/quests` menus (framed main page with tier rows and a header, questline pages drawn as a path). `Menu.kt`, `Msg.kt`: shared FemItems/FemMobs styling (`[FemQuests]` prefix).
- `PlayerData.kt`: `QuestRecord` / `PlayerQuests`, plus 1.0.0's YAML format (kept to migrate old files).
- `PlayerStore.kt`: H2 storage. Tables `fq_players` (tracked quest), `fq_quests` (state per quest), `fq_progress` (objective amounts). One connection, every statement under one lock; a player's rows are replaced in one transaction. Loaded on async pre-login, autosaved when changed, written on quit; offline edits (admin commands, import) go through `PlayerStore.edit`. On first start, 1.0.0's `playerdata/*.yml` are moved in and the folder renamed to `playerdata-old`. The driver is called directly (`org.h2.Driver().connect`), not through `DriverManager`, so another plugin's H2 can't be picked instead.
- `FemQuestsExpansion.kt`: PlaceholderAPI `%femquests_...%` (tracked quest, counts, per-quest and per-questline values). Reads cached data only, so it's safe from scoreboard threads; offline players get empty values.
- `BetonQuestImport.kt` + `src/main/resources/betonquest-import.yml` (used once for the move; BetonQuest is gone from the server): reads BetonQuest's SQLite database (the server ships the xerial driver) and maps tags/objectives to quests. Counting objectives are stored as `target/amountLeft/direction/lastChange` (checked against BetonQuest 3.2.0's `CountingObjective$CountingData`), so progress = |target − amountLeft|, capped at the new amount. Per questline, the furthest quest reached decides: earlier quests count as done (old chains deleted `*_done` tags), that quest is done or active.
- `Settings.kt` (`config.yml` snapshot and `messages.yml` lookups with bundled fallback), `Text.kt` (MiniMessage + `&` codes, placeholders).
- `src/main/resources/quests/`: the seventeen questlines plus `daily.yml` (starter, timber, replenish, fishing; autosmelt, laststand, forge, merchant; experiencesiphon, alchemist, nether, pillager; theend, lushcaves, ocean, trials, wither; Glacius/frostbite was removed in 1.2.0) and `examples.yml` (disabled; every option, including the Ice King hand-in quest from `ice_king_quest.txt`).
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
- 1.3.0 on Paper 26.3-230: the full 19-step fake-player suite passes with the new wording; finishing a quest that another questline requires gets "Quest unlocked » … · talk to <npc> (<real NPC position>)".
- 1.2.0 on Paper 26.3-230: the eight questlines (22 quests) load in tier order with no problems; import dry run still 37/196 players. A fake-player scenario passed `npc spawn all` + `npc list`, Jade and Hilda locked with the right requirement named, Jack's offer listing objectives and rewards, the "return to" message using the spawned NPC's real position, and Jade unlocking after `timber1`. The full 19-step suite still passes.
- 1.0.0 boot on Paper 26.3 (build 264): all nine questlines (23 quests) load without problems; the import against the real `database.db` gives 37/196 players, 20 finished quests, 62 active; a second run skips them; reload works. Spot-checked imported files against the database rows.
- Live fake-player test (MCProtocolLib client adapted from FemItems' `FakePlayerClient`, kept outside this repo) on **Paper 26.3-264 and Folia 26.3-28, 19/19 each** (1.1.0, with PlaceholderAPI 2.12.3): `papi parse` of the tracked quest, next objective, quest statuses and questline counts; progress read back from H2 while offline and after a full restart; the boss bar appearing half full at "TestLogs 1/2" and disappearing ~5 s later; the tracked quest's lasting "complete! · Return to Tester (1, 2, 3)" bar staying past 6 s and disappearing on turn-in; an untracked quest (untracked by clicking it in `/quests`) getting only the short bar; chat-style offer and clickable answers; dialog-style accept; a placed-and-rebroken log not counting; world logs counting and the "return to" message; missing hand-in items listed; turn-in taking exactly 3 of 5 dirt, item, command and XP rewards, chained offer; decline and stale buttons ignored; accept then abandon with confirmation; zombie kill credited; `/quests` and a questline page; admin commands hidden from players; reset; data saved on quit; clean shutdown with no FemQuests errors or thread violations.
- With FancyNpcs 2.12.1 installed: the hook attaches (`/femquests` shows "FancyNpcs hooked"). A villager tagged `femquests.npc.<questline>` opens its questline, doesn't open trades, and can't be hurt.

## Follow-up

- FancyNpcs right-clicks are verified with a real FancyNpcs 2.12.1 (see 1.6.0); the earlier headless test that couldn't trigger them clicked the wrong entity.
- Not yet seen by a real player: the chat buttons being clicked (Paper's callback mechanism; the fake client can't replay their payload, so clicks were tested through dialogs, which share the flow), how the boss bar looks in a real client, sounds, and the `brew`, `enchant`, `fish`, `smelt`, `craft` (shift-click), `interact` and `visit` objectives.
- Decide on `tracking.auto-track`: with `true` (default) the lasting "return to the NPC" bar shows for the most recently accepted quest; `false` limits it to quests players pick in `/quests`.
- Ideas: daily/weekly repeatable quests (`repeatable` + `cooldown-seconds` already work); a quest-book item for players used to BetonQuest's journal; FemItems custom items in `deliver`/rewards by id.

- The BetonQuest importer could be removed now that the move is done (it also needs the server's SQLite driver).

## Keeping this file current

This file is the project's running notes for developers. Update it in the same commit as every change: the version table, the changelog, and any section the change makes wrong. No player names, UUIDs, IPs or secrets.

## Season wipe (2026-12-21, 1.6.7, `/femquests wipedata`)
Owner-only `wipedata` with two confirm menus (Leeroy's UUID only); at the next start `database.mv.db` is moved to
`wipe-backups/` right before `PlayerStore` opens it. `wipe/DataWipe.java` (+ test) in `src/main/java`, the same file as in
FemCore; details in FemCore's handoff ("Season wipe"). Built on top of 1.6.6 (9e489ef). Live since 14:30; wiped at the 19:27 start.
Full day log (wipes, new worlds, other plugins, LuckPerms): FemSkills' docs/HANDOFF.md, "Session log (2026-12-21: season reset day ...)".

## Paper 26.4 / 26.4.1 (2026-12-21)
Paper 26.4 / 26.4.1 test (2026-12-21): builds and passes its tests against both, its jar uses nothing missing there, and it enabled without errors on real Paper 26.4 (build 71) and 26.4.1 (build 81) servers. Full results: FemSkills' docs/HANDOFF.md, "Session log (2026-12-21, late: Paper 26.4 / 26.4.1 support ...)".
- Live (2026-12-22): FemQuests-1.6.8.jar (1.6.7 kept as `FemQuests-1.6.7.jar.old`), one `plm reload FemQuests`: 18 questlines, 62 quests, no errors.
