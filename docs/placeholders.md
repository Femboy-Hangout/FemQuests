# Placeholders

[Back to the README](../README.md)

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
