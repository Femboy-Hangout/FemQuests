# Moving over from BetonQuest

[Back to the README](../README.md)

1. Install FemQuests next to BetonQuest and restart. Both can run at once, but then both react to NPC clicks.
2. Run `/femquests import betonquest dry-run`: it reads `plugins/BetonQuest/database.db` and reports how many players would get progress, without saving anything.
3. Run `/femquests import betonquest`. Finished quests and active quests (with their objective progress) are copied for every player. Players who already have FemQuests data are skipped unless you add `overwrite`. On the current database: 37 of 196 players, 20 finished quests, 62 active.
4. Remove BetonQuest and restart.
