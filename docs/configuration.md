# Settings, messages and data

[Back to the README](../README.md)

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
| `quest-book.bedrock-forms` | `true` | Bedrock players (Floodgate) get `/quests` as Bedrock forms: the questlines, then a questline's quests, then one quest with its objectives, rewards and Track / Start buttons. `false` = the chest menu, like Java players. If a form can't be sent, the chest menu opens. |
| `autosave-seconds` | `120` | How often changed player data is written. |
| `sounds.*` | | Sound keys for accept, objective done, ready, complete and abandon. |

## Messages (messages.yml)

Everything players see: the `[FemQuests]` prefix, the conversation layout (NPC line, objective lines, buttons, dialog title), default NPC lines, notifications (started, objective done, ready, complete, abandoned, broadcast), the action bar and boss bar, objective verbs, and the quest book (`book.*`; the Bedrock forms reuse those and add `book.form-*` for the few extra lines they need). MiniMessage or `&` codes. Anything removed falls back to the built-in text.

## Player data

Player progress is stored in an embedded H2 database, `plugins/FemQuests/database.mv.db` (H2 is bundled; nothing to set up): active quests with objective progress, completion counts and times, and the tracked quest. A player's rows are read when they log in and written in the background (every `autosave-seconds`, on quit and on shutdown). Back the file up while the server is stopped. Version 1.0.0's `playerdata/*.yml` files are moved into the database automatically on the first start, and the folder is renamed to `playerdata-old`. Quests removed from the quest files keep their old rows, so renaming a quest id resets it for everyone.
