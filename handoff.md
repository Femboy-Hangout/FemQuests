# FemQuests handoff

Running notes for whoever works on FemQuests next. Newest state first, history at the bottom.

## What it is

FemQuests runs the NPC quests on the SMP. One YAML file per questline holds the NPC, its quests in order, objectives, rewards and the dialogue, and the plugin keeps track of everyone's progress. Players get a quest book (`/quests`), a progress boss bar, chained offers and a "quest unlocked" ping, and every quest can be abandoned.

It replaced BetonQuest, which needed seven files per NPC and a pile of tags for a simple "collect X, bring it back" chain. That move is done: progress was imported once and BetonQuest is gone from the server. The importer (`/femquests import betonquest`) is still in the plugin but nothing needs it now.

The same plugin also runs on the skyblock server, which is why it starts clean (see 1.6.8) and why every text is in `messages.yml`.

## Where things stand (2026-12-23)

- Live runs **1.6.9** (put in `plugins/`, old jar kept as `FemQuests-1.6.8.jar.old`, one `plm reload FemQuests`): 18 questlines, 62 quests, Bedrock forms on through Floodgate, no warnings. ViaVersion isn't installed there.
- `main` is 1.6.9 too. The old `test-server` and `skyblock-config` branches aren't used any more.
- A season wipe happened on 2026-12-21 (`/femquests wipedata`, see 1.6.7). Everyone's quest progress started over.

## Build and release

- Kotlin 2.3.20, Java 25 toolchain, Gradle 9.8 wrapper. Build with `gradlew.bat -p <repo> clean build` (`JAVA_HOME` = the Java 25 JDK). Output: `build/libs/FemQuests-<version>.jar`.
- Built against Paper API `26.3.build.230-stable`, the oldest version we support. The same jar runs on 26.4 / 26.4.1. To check a newer Paper: `-PpaperBuild=26.4.1.build.83-alpha`.
- Bump `version` in `build.gradle.kts` with every change. CI (`.github/workflows/build.yml`) builds every push and makes a GitHub release `v<version>` only when the version changes on `main`. A push that only touches docs or this file doesn't release anything.
- Installing: a restart or `plm reload FemQuests` both work. PlugManX reloads have been fine every time, Bedrock forms included.
- Test server: local Paper 26.3 build 230 under `test-server`. Quest files go in its `plugins/FemQuests/quests/`; quest edits only need `/femquests reload`.

## Dependencies (all optional except H2)

- **H2 2.3.232**, bundled: player progress in `plugins/FemQuests/database.mv.db`.
- **FemMobs**: quest NPCs are FemMobs NPCs (see "NPCs"). No compile dependency either way, they call each other by reflection.
- **FancyNpcs 2.12.x** (`compileOnly` 2.11.0 API): still works as an NPC source. Right-click opens the questline; Bedrock taps count too since 1.6.9.
- **PlaceholderAPI** (`compileOnly` 2.11.6, tested with the 2.12.3 plugin): `%femquests_...%`.
- **Floodgate / Geyser** (`compileOnly` floodgate-api 2.2.5, geyser-api 2.12.2, Cumulus forms): Bedrock players get forms instead of chat buttons and chest menus. Works with Floodgate only, Geyser only, both or neither.
- **ViaVersion** (`compileOnly` 5.13.2): Java clients older than 1.21.6 can't show dialog windows, so they get the chat style instead.
- **FemEnchants**: custom enchanted book rewards are console commands (`femenchants give <player> femenchants:<book>`).
- All of these are `required: false` with `join-classpath: true` in `paper-plugin.yml`.

## Folia and threads

- Player work runs on the player's scheduler, NPC entities on their own, console reward commands on the global region scheduler, database work on the async scheduler (or the async pre-login thread). Never `Bukkit.getScheduler()`.
- A player's data is guarded by `synchronized(data)`, since objective events for one player can come from different region threads. The database has one connection and every statement runs under `PlayerStore`'s lock.

## How the code is laid out

`src/main/kotlin/dev/femquests/`:

- `FemQuestsPlugin.kt`: startup, `/femquests` commands, the FemMobs bridge methods. `BUNDLED_QUESTS` is empty since 1.6.8.
- `Quests.kt`: the model (`Questline`, `Quest`, `Objective`, `Rewards`, `QuestRegistry`, `DailySpec`) and `QuestLoader`, which reads `quests/*.yml`. A broken file is skipped and its errors listed; duplicate ids and unknown `requires` are reported.
- `QuestService.kt`: quest states (active, ready, done, available, locked, cooldown), start, abandon, turn-in, rewards, progress feedback and the boss bar.
- `Objectives.kt`: one listener per objective type. `PlacedBlocks` remembers player-placed blocks in the chunk's PDC (max 4096 per chunk) so they never count for `break`.
- `Conversations.kt`: the NPC conversation (offer, accept/decline, check-in with abandon, turn-in that chains into the next offer, locked/finished/cooldown), drawn as chat buttons or a Paper dialog. A session id makes old buttons stop working.
- `BedrockForms.kt`: the same conversations and the quest book as Bedrock forms (`SimpleForm`, `ModalForm` for abandon). Falls back to a chest menu if a form can't be sent.
- `ViaSupport.kt`: works out a player's real protocol through ViaVersion, so older clients get chat instead of a dialog.
- `Npcs.kt`, `FancyNpcsHook.kt`: NPC clicks from any source, click debounce, `talk` objectives, and where each NPC stands.
- `QuestBook.kt`, `Menu.kt`, `Msg.kt`: the `/quests` menus and the shared Fem plugin styling.
- `PlayerData.kt`, `PlayerStore.kt`: progress records and H2 storage. Tables `fq_players` (tracked quest), `fq_quests` (state per quest), `fq_progress` (objective counts). Loaded on async pre-login, saved when changed and on quit; offline edits go through `PlayerStore.edit`. The H2 driver is called directly (`org.h2.Driver().connect`) so another plugin's H2 can't be picked by mistake. A player whose rows can't be read is never saved over (1.6.1).
- `FemQuestsExpansion.kt`: PlaceholderAPI. Reads cached data only, so it's safe from scoreboard threads.
- `Settings.kt`, `Text.kt`: `config.yml` snapshot, `messages.yml` lookups with the bundled text as fallback, MiniMessage and `&` codes.
- `BetonQuestImport.kt`: the one-time importer (only writes `betonquest-import.yml` when it runs).

`src/main/java/dev/femquests/wipe/DataWipe.java`: the season wipe, the same file as in FemCore.

Tests: `FemQuestsTest` (import, text helpers, player data, the H2 store), `MessageKeysTest` (every message key the code uses exists in `messages.yml`), `CrossplaySupportTest`, `DataWipeTest`.

Docs for admins: `README.md` and `docs/` (configuration, quests, placeholders, architecture, development, the BetonQuest import).

## NPCs

- FemQuests doesn't spawn NPCs itself any more (since 1.6.0). Quest NPCs are FemMobs NPCs with `quest: <questline>` in FemMobs' `npcs.yml`. FemMobs ships one per SMP questline, unplaced: `/femmobs npc import quests` places the ones with a known spot, `/femmobs npc movehere <id>` the rest. `/femquests npc list` shows what's placed.
- Also still work: FancyNpcs NPCs named in a questline's `npc.fancynpcs`, entities tagged `femquests.npc.<questline>`, and `/femquests talk <player> <questline>`.
- The FemMobs bridge, by reflection. FemMobs calls `femMobsOpenQuestline(Player, String)`, `femMobsNpcTalk(Player, Set<String>)`, `femMobsQuestlines()`, `femMobsQuestNpcs()` and `femMobsReadyQuestlines(Player)` (for the gold glow on NPCs with a quest ready to hand in). FemQuests calls `femQuestsNpcLocation(String)` on FemMobs for "return to" positions. **Don't rename these or change their signatures.**

## Quest content

- A fresh server gets an empty `quests/` folder (1.6.8). The SMP's 17 questlines, `daily.yml` and `examples.yml` (every option, disabled) live in `docs/examples/quests/` and get copied over by hand.
- Never rename a quest id in a file a server already uses: it resets everyone's progress on that quest.
- Tiers come from `requires:` on each questline's first quest, and `order:` sorts the book. The book's main page fits four tier rows, so a tier 4 questline has to require a tier 3 quest.
  - Tier 1, open: Timber (Jack), Replenish (Farmer Joe), Fishing (Old Finn), First Steps (Kyle).
  - Tier 2: Autosmelt (Jade, after `timber1`), Last Stand (Hilda, after `replenish1`), The Forge (Brom, after `mining_q1`), The Merchant (Silas, after `replenish1`).
  - Tier 3: Experience Siphon (Experius, after `mining_q1`), Alchemist (after `ls2`), Nether Trader (Zuri, after `mining_q2`), The Pillager Threat (Captain Thorne, after `ls2`).
  - Tier 4: The Void (Seraph) and The Wither (Morwen) after `nether3`, The Lush Caves (Willow) after `siphon3`, The Sunken Temple (Captain Marlowe) after `alchemist3`, The Trial Chambers (Ostrava) after `pillager3`.
  - Daily Quests: 3 a day out of 11, unlocked by Kyle's first quest. Small rewards, about one FemCore `/rewards` daily each, no ores or emeralds.
- Nothing relies on one-time structure loot that doesn't come back (End City shells are a `deliver` with `keep: true`, elder guardians respawn through FemMobs' structure reset). The Wither is never fought: Morwen wants the skulls handed in, so fewer Withers get summoned.

### Reward rule

New quests should follow this so things stay balanced:

| | Stage 1 | Stage 2 | Stage 3 |
| --- | --- | --- | --- |
| Gear | Plain, unenchanted | One item with one low enchant | The FemEnchants book, or a signature item |
| Emeralds | 2 | 3 | 4-5 (Silas: 3 / 4 / 6) |
| XP levels | 3 (5 in tiers 3-4) | 5 (8 in tiers 3-4) | 8 (tiers 1-2), 10-12 (tiers 3-4) |

Never given: diamonds, netherite (template, ingot or scrap), enchanted armour sets, beacons, enchanted golden apples (except one in The Void's finale), server broadcasts.

| NPC | Stage 1 | Stage 2 | Stage 3 |
| --- | --- | --- | --- |
| Jack | 8 bread, 16 torches, 2 em, 3 XP | Iron axe (Eff I), 8 beef, 3 em, 5 XP | Timber book, 2 golden apples, 4 em, 8 XP |
| Farmer Joe | 16 bone meal, 8 bread, 2 em, 3 XP | Iron hoe (Eff I), 8 golden carrots, 3 em, 5 XP | Replenish book, 2 golden apples, 4 em, 8 XP |
| Old Finn | Rod, boat, 8 salmon, 2 em, 3 XP | Rod (Lure II, Unb I), 2 water breathing potions, 3 em, 5 XP | Old Finn's Rod (Luck III, Lure III, Unb III), name tag, 4 em, 8 XP |
| Kyle | Stone pickaxe and sword, 8 cooked chicken, 2 em, 3 XP | Iron shovel (Eff I), 8 potatoes, 3 em, 5 XP | Bundle, 2 golden apples, 4 em, 8 XP |
| Jade | Iron pickaxe, 32 torches, 2 em, 3 XP | Diamond pickaxe (Eff I), 8 beef, 3 em, 5 XP | Autosmelt book, 2 golden apples, 5 em, 10 XP |
| Hilda | Shield, 12 beef, 2 em, 3 XP | Iron sword (Sharp I), 2 golden apples, 3 em, 5 XP | Last Stand book, totem, 5 em, 10 XP |
| Brom | Iron helmet, 8 bread, 2 em, 3 XP | Iron chestplate (Prot I), 4 lanterns, 3 em, 5 XP | Anvil, Protection II book, rib armor trim, 5 em, 10 XP |
| Silas | 4 golden carrots, 3 em, 3 XP | Spyglass, compass, 4 em, 5 XP | Bell, 2 golden apples, 6 em, 8 XP |
| Experius | 6 bookshelves, 16 lapis, 2 em, 5 XP | Iron pickaxe (Eff II), 24 lapis, 3 em, 8 XP | Experience Siphon book, 2 golden apples, 5 em, 12 XP |
| Arcane Brewer | 16 nether wart, 2 blaze rods, 2 em, 3 XP | 2 ghast tears, 16 glowstone, 16 redstone, 3 em, 5 XP | 3 Healing II, 2 long Fire Resistance, 4 dragon's breath, 5 em, 10 XP |
| Zuri | Gold helmet, 2 Fire Resistance potions, 2 em, 3 XP | Crossbow (Multishot), 8 golden carrots, 3 em, 5 XP | Soul Speed II book, Pigstep disc, piglin head, 2 golden apples, 5 em, 10 XP |
| Captain Thorne | Crossbow, 32 arrows, 2 em, 5 XP | Shield (Unb I), 8 golden carrots, 3 em, 8 XP | *Thorne's Banner*, Vex armor trim, 2 golden apples, 5 em, 10 XP |
| Seraph | 3 Slow Falling potions, 8 ender pearls, 2 em, 5 XP | Diamond boots (Feather Falling III), ender chest, 3 em, 8 XP | Shulker box, 1 enchanted golden apple, 5 em, 12 XP |
| Willow | 3 long Night Vision, 8 baked potatoes, 2 em, 5 XP | Diamond pickaxe (Fortune I), 8 golden carrots, 3 em, 8 XP | Wild armor trim, 2 golden apples, 5 em, 12 XP |
| Captain Marlowe | Turtle helmet, 8 salmon, 2 em, 5 XP | Iron boots (Depth Strider I), 2 long Water Breathing, 3 em, 8 XP | Conduit, 2 golden apples, 5 em, 12 XP |
| Ostrava | Iron sword, 8 beef, 2 em, 5 XP | Bow (Power I), 2 long Swiftness, 3 em, 8 XP | Flow armor trim, 2 golden apples, 5 em, 12 XP |
| Morwen | 3 long Strength, 8 porkchops, 2 em, 5 XP | Diamond sword (Smite I), 2 Regeneration II, 3 em, 8 XP | Looting II book, 2 golden apples, 5 em, 12 XP |

`ENCHANTED_BOOK` item rewards store their `enchantments:`, so they work in an anvil. Potion rewards look like `{ material: POTION, potion: long_fire_resistance, amount: 2 }`.

## Message style

Every message uses the same palette as FemItems and FemMobs, so the plugins feel like one thing:

- Icon by meaning: pink ✦ neutral (started, tracking), green ✔ good (objective done, quest complete), red ✖ bad (abandoned, inventory full), gold ★ rewards, aqua 🔓 unlocked.
- Then a lavender (`#c084fc`) label, `»`, the quest name, and `·` details in gray (`#a1a1aa`). Names, numbers and places in white.
- Sub-lines: `  ↳` for rewards, `  ▪` for objectives. NPC names in pink (`#ff7eb6`), answer buttons in lavender (red for abandon).
- Staff replies are in `messages.yml` under `admin:`. A reply's colour follows the bundled wording, so rewording one keeps its tone.

## Permissions

- `femquests.use` (everyone): the `/quests` book.
- `femquests.info` (default false): `/femquests info <player>` and `/femquests view <player> [questline]`, read-only lookups.
- `femquests.admin` (default false, ops included): everything else. Includes `femquests.info`.
- `wipedata` only answers the owner's account, whatever permissions someone has.

## Still open

- Never seen by a real player yet: how the boss bar looks in a real client, the sounds, and the `brew`, `enchant`, `fish`, `smelt`, shift-click `craft`, `interact` and `visit` objectives. Everything was tested with fake players.
- Bedrock forms are confirmed on live, and ViaVersion's fallback is unit-tested, but nobody has played through a quest on Bedrock or an old Java client yet.
- `tracking.auto-track`: live keeps `true` (the lasting "return to the NPC" bar follows the last accepted quest). New installs get `false` (only quests picked in `/quests`). Worth deciding which one the SMP really wants.
- The BetonQuest importer could go now. It also depends on the server's SQLite driver.
- Ideas: a quest-book item for players who miss the old journal, and FemItems custom items in `deliver` and rewards by id.

## Testing that's been done

- Unit tests run with every build.
- Fake-player suites (an MCProtocolLib client adapted from FemItems' `FakePlayerClient`, kept outside this repo) on Paper 26.3 and Folia 26.3. They covered: offers, accept/decline/abandon, turn-ins and rewards, stale buttons, placed blocks not counting, boss bars, tracking, placeholders, progress surviving a restart, staff lookups, daily quests, every questline added in 1.4.x played through, FemMobs and FancyNpcs NPC clicks.
- 1.6.8 was boot-tested on Paper 26.3 build 277 and 26.4.1 build 83, fresh and with all 18 example questlines.

## History

| Version | What changed |
| --- | --- |
| 1.0.0 | Questlines, conversations, quest book, objectives, FancyNpcs hook, BetonQuest import, YAML player files. |
| 1.1.0 | H2 database (old YAML files migrate on their own), PlaceholderAPI, the reworked boss bar. |
| 1.2.0 | Unlock tiers, NPC positions from the real NPC, objectives listed in offers, locked quests say what to finish. |
| 1.3.0 | "Quest unlocked" ping and one message style for everything. |
| 1.3.1 | The Forge (Brom). |
| 1.4.0 | `biome` and `trade` objectives; Nether Trader (Zuri) and The Merchant (Silas). |
| 1.4.1 | The Void (Seraph). No more server broadcasts. |
| 1.4.2 | Fixes from a full playthrough: visit/biome objectives after a teleport, furnace pickups counted once, chorus fruit instead of chorus plants. |
| 1.4.3 | Reward rebalance (the rule above), potion rewards. |
| 1.4.4 | The Pillager Threat (Captain Thorne). |
| 1.5.0 | Quest book redesign: tier rows, progress bars, questline pages drawn as a path. |
| 1.5.1 | Kyle's Lifesteal quest became First Steps. Four tier 4 questlines (Willow, Marlowe, Ostrava, Morwen). `/quests` is the only book command. |
| 1.6.0 | Daily quests. NPCs are FemMobs NPCs (FemQuests' own NPC commands are gone). Staff lookups (`info`, `view`, `femquests.info`). Dialogs close a few seconds after accepting. Reward fixes. |
| 1.6.1 | A player whose rows can't be read is never saved over (before, an empty copy could replace their progress). |
| 1.6.2 | `femMobsReadyQuestlines` for FemMobs' glow. `deliver` with `keep: true`. |
| 1.6.3–1.6.5 | Bedrock players get forms for conversations and the quest book, with a chest menu fallback. |
| 1.6.6 | Every staff reply, time word and page arrow in `messages.yml`; `main-world` for quest locations without a world. |
| 1.6.7 | Season wipe: `/femquests wipedata`, owner only, two confirm menus. The next start moves `database.mv.db` into `wipe-backups/` before the database opens. Same code as FemCore's wipe; FemCore's handoff has the details. |
| 1.6.8 | Clean first start: no bundled questlines, the SMP's files moved to `docs/examples/quests/`. Bundled `tracking.auto-track: false`. Works on Paper 26.4. |
| 1.6.9 | Proper Floodgate/Geyser/Cumulus APIs instead of reflection, a Bedrock form to confirm abandoning, Bedrock taps on FancyNpcs NPCs, and the ViaVersion chat fallback for clients older than 1.21.6. Dialogs are never sent to Bedrock players. |

### Things learned along the way

- Paper fires `FurnaceExtractEvent` once per remembered recipe, so furnace pickups have to be de-duplicated.
- Folia doesn't report every teleport, so visit and biome objectives are also checked every 2 seconds.
- Breaking the bottom of a chorus tree drops the whole tree but only fires one break, so chorus quests count picked-up fruit.
- `pickup` objectives only count mob drops and natural items, never items a player dropped (BetonQuest counted dropping and re-picking the same item).
- An ominous banner can't be told apart from a crafted white banner, so no quest asks for one.
- FancyNpcs drops NPCs created in the first seconds after startup, while it's still loading its own.
- Chat can't delete single lines, so "clearing" a finished conversation in chat style was dropped. Only dialogs close.
- Floodgate has to be reached through its own class loader (1.6.4). Before that, the hook failed quietly and Bedrock players were treated as Java players.

## Keeping this file current

Update this file in the same commit as every change: the version, what changed and why, how it was tested, and what's still open. Fix any part the change makes wrong. No player names, UUIDs, IPs or secrets.
