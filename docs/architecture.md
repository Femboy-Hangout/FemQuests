# FemQuests architecture

[Back to the README](../README.md) · [Contributing](../CONTRIBUTING.md) · [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md)

A map of the code for developers. All source is in `src/main/kotlin/dev/femquests/`, one package.

## The big picture

```text
quests/*.yml ──▶ QuestLoader ──▶ QuestRegistry (questlines → quests → objectives, rewards)
config.yml   ──▶ Settings        messages.yml ──▶ Messages
                                        │
 Bukkit events ──▶ Objectives ──▶ QuestService ──▶ PlayerStore (H2 database, cache of online players)
 NPC clicks    ──▶ Npcs / FancyNpcsHook / FemMobs ──▶ Conversations ──▶ QuestService
 /quests       ──▶ QuestBook                        PlaceholderAPI ──▶ FemQuestsExpansion
```

`FemQuestsPlugin.loadAll` builds a new `Settings`, `Messages` and `QuestRegistry` on every start and `/femquests reload`. A quest file with a mistake is skipped and listed (console, `/femquests list`); the others still load. Player progress isn't touched by a reload.

## Files

| File | What |
| --- | --- |
| `FemQuestsPlugin.kt` | Entry point: loading, permissions, the `/quests` and `/femquests` commands, join/quit, and the methods FemMobs calls by reflection (`femMobsOpenQuestline`, `femMobsNpcTalk`, `femMobsQuestNpcs`, `femMobsReadyQuestlines`, `femMobsQuestlines`) |
| `Quests.kt` | The quest model (`Questline`, `Quest`, `Objective`, `ObjectiveType`, `Rewards`, `DailySpec`, `NpcSpec`) and `QuestLoader`, which parses and validates quest files |
| `QuestService.kt` | The rules: a quest's state (`QuestState`: active, ready, done, available, locked, cooldown), starting, progress, turning in, rewards, abandoning, daily quests, and the progress boss bar |
| `Objectives.kt` | One listener per objective type, each turning a Bukkit event into progress; `PlacedBlocks` remembers player-placed blocks in chunk data so they never count for `break` |
| `Conversations.kt` | NPC conversations as "pages" (NPC line, details, answer buttons), in chat or as a dialog window. Only the newest page's buttons work |
| `BedrockForms.kt` | Conversation pages (`show`) and the quest book (`menu`, no chest fallback of its own) as Bedrock forms for Floodgate players (Floodgate is optional and reached by reflection through its own class loader, so no shared classpath is needed; a chest menu is the fallback when a form can't be sent, and failures are logged once) |
| `QuestBook.kt`, `Menu.kt` | The `/quests` book: chest menus, or Bedrock forms (`formMain`, `formQuestline`, `openQuest`) for Floodgate players |
| `Npcs.kt`, `FancyNpcsHook.kt` | Finding a questline's NPC: a FemMobs NPC, a FancyNpcs NPC, `/femquests talk`, or an entity tagged `femquests.npc.<questline>`; where it stands, for "return to" messages |
| `PlayerData.kt`, `PlayerStore.kt` | One player's quests (`PlayerQuests`, `QuestRecord`), and the H2 database (`database.mv.db`) |
| `FemQuestsExpansion.kt` | `%femquests_...%` placeholders |
| `BetonQuestImport.kt` | `/femquests import betonquest`, using the mapping in `betonquest-import.yml` |
| `Settings.kt`, `Text.kt`, `Msg.kt` | `config.yml` and `messages.yml` snapshots, text helpers, chat output |

## Player data

- On login, the player's rows are read on the async pre-login thread and cached. Progress changes the cached `PlayerQuests`; changed players are written in the background every `autosave-seconds`, on quit and on shutdown.
- One shared H2 connection; every statement runs under a lock, so an admin edit of an offline player and a login can't interleave.
- Quest ids are the database keys. **Renaming a quest id resets it for everyone**, and deleting a quest leaves its old rows behind (harmless).
- Back up `database.mv.db` only while the server is stopped.

## FemMobs and other plugins

FemQuests has no compile-time dependency on FemMobs, FancyNpcs or PlaceholderAPI. FemMobs NPCs carry `quest: <questline>` in FemMobs' `npcs.yml` and call FemQuests' `femMobs*` methods by reflection; FemQuests calls FemMobs' `femQuestsNpcLocation` the same way. These method names and parameters are an API: change both plugins together. Details in [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md#the-hooks-between-them).

FancyNpcs and PlaceholderAPI are `compileOnly` and only touched when the plugin is enabled.

## Tests

`src/test/kotlin/dev/femquests/FemQuestsTest.kt` covers the pure parts (quest file parsing, rules). Try player-facing changes on the team's test server. When you add an option, make sure `quests/examples.yml` still loads without errors (`/femquests list`).

## Typical changes

- **A new message:** never a sentence in the code. Add a key to `messages.yml` (staff ones under `admin:`) and send it with `Msg.text` / `sender.reply` / `plugin.tellText` / `Msg.detailText` / `Msg.commandText("/syntax", key)`, or `Msg.plain` for menus and forms; values go in as placeholders. `MessageKeysTest` fails when the code names a key the bundled file doesn't have.
- **A new objective type:** add it to `ObjectiveType` and its options to `Objective` in `Quests.kt`, parse and validate it in `QuestLoader`, add a listener in `Objectives.kt` that calls `QuestService` progress, add a verb in `messages.yml`, and document it in [Objective types](quests.md#objective-types) and `examples.yml`.
- **A new questline for the server:** FemQuests ships none (`BUNDLED_QUESTS` is empty). Put the file on the server, and add a copy to `docs/examples/quests/` so other servers can reuse it; give it an NPC with FemMobs' `/npc` (not in FemMobs' bundled `npcs.yml`, which is empty) and its intro in the server's `dialogs/quests.yml`.
- **A new setting:** read it in `Settings.load`, add it with a comment to `config.yml`, document it in [Settings](configuration.md).
