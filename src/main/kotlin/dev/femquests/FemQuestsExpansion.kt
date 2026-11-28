package dev.femquests

import me.clip.placeholderapi.expansion.PlaceholderExpansion
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer

/**
 * PlaceholderAPI placeholders, `%femquests_<name>%`. Only loaded when PlaceholderAPI is installed (this class
 * references its API). Scoreboards often ask from other threads, so this reads cached data only (online
 * players) and never the database or a player's inventory; offline players get empty values.
 *
 * Names are coloured with section codes; add `_plain` to a name placeholder for plain text.
 */
class FemQuestsExpansion(private val plugin: FemQuestsPlugin) : PlaceholderExpansion() {
    override fun getIdentifier() = "femquests"
    override fun getAuthor() = "FemQuests"
    override fun getVersion(): String = plugin.pluginMeta.version
    override fun persist() = true

    private val legacy = LegacyComponentSerializer.legacySection()

    private fun name(text: String?, plain: Boolean): String =
        if (text == null) "" else if (plain) Text.plain(text) else legacy.serialize(Text.parsed(text))

    override fun onRequest(player: OfflinePlayer?, params: String): String? {
        val registry = plugin.registry
        val key = params.lowercase()
        if (key == "total_quests") return registry.quests.size.toString()
        if (key == "total_questlines") return registry.questlines.size.toString()
        val uuid = player?.uniqueId ?: return ""
        val data = plugin.store.cached(uuid) ?: return ""
        val online = Bukkit.getPlayer(uuid)
        val quests = plugin.quests

        fun progress(quest: Quest, objective: Objective) =
            synchronized(data) { data.progress(quest.id, objective.id) }.coerceAtMost(objective.amount)

        // The tracked quest, or else the first active one.
        val tracked = synchronized(data) {
            (data.tracked?.takeIf { data.isActive(it) } ?: data.records.entries.firstOrNull { it.value.active }?.key)
        }?.let { registry.quests[it] }

        when (key) {
            "active_count" -> return synchronized(data) { data.records.values.count { it.active } }.toString()
            "completed_count" -> return synchronized(data) { data.records.count { it.value.completions > 0 && it.key in registry.quests } }.toString()
            "completions_total" -> return synchronized(data) { data.records.values.sumOf { it.completions } }.toString()
            "tracked", "tracked_plain" -> return name(tracked?.name, key.endsWith("_plain"))
            "tracked_id" -> return tracked?.id ?: ""
            "tracked_questline", "tracked_questline_plain" ->
                return name(tracked?.let { registry.questline(it).name }, key.endsWith("_plain"))
            "tracked_npc", "tracked_npc_plain" -> return name(tracked?.let { registry.questline(it).npc.name }, key.endsWith("_plain"))
            "tracked_npc_location" -> return tracked?.let { plugin.npcs.locationText(registry.questline(it)) } ?: ""
            "tracked_ready" -> return (tracked != null && quests.objectivesDone(data, tracked)).toString()
            "tracked_objectives" -> {
                val t = tracked ?: return ""
                val counted = t.objectives.filter { it.type != ObjectiveType.DELIVER }
                return "${counted.count { progress(t, it) >= it.amount }}/${counted.size}"
            }
            "tracked_percent" -> {
                val t = tracked ?: return ""
                val counted = t.objectives.filter { it.type != ObjectiveType.DELIVER }
                val total = counted.sumOf { it.amount }.coerceAtLeast(1)
                return (counted.sumOf { progress(t, it) } * 100 / total).toString()
            }
            "tracked_objective", "tracked_objective_plain" -> {
                val t = tracked ?: return ""
                val next = t.objectives.firstOrNull { it.type != ObjectiveType.DELIVER && progress(t, it) < it.amount } ?: return ""
                return "${name(next.label, key.endsWith("_plain"))} ${progress(t, next)}/${next.amount}"
            }
        }

        // quest_<id>_<field>: quest ids may contain underscores, so match the longest known id.
        if (key.startsWith("quest_")) {
            val rest = key.removePrefix("quest_")
            val quest = registry.quests.keys.filter { rest.startsWith("${it}_") }.maxByOrNull { it.length }
                ?.let { registry.quests.getValue(it) } ?: return null
            val field = rest.removePrefix("${quest.id}_")
            return when {
                field == "name" || field == "name_plain" -> name(quest.name, field.endsWith("_plain"))
                field == "status" -> when (val state = quests.state(online, data, quest)) {
                    QuestState.Active -> "active"
                    QuestState.Ready -> "ready"
                    QuestState.Done -> "done"
                    QuestState.Available -> "available"
                    is QuestState.Locked -> "locked"
                    is QuestState.Cooldown -> "cooldown"
                }
                field == "done" -> data.isDone(quest.id).toString()
                field == "active" -> data.isActive(quest.id).toString()
                field == "completions" -> synchronized(data) { data.records[quest.id]?.completions ?: 0 }.toString()
                field == "cooldown" -> (quests.state(online, data, quest) as? QuestState.Cooldown)?.let { Text.duration(it.secondsLeft) } ?: ""
                field.startsWith("progress_") -> {
                    val objective = quest.objectives.firstOrNull { it.id == field.removePrefix("progress_") } ?: return null
                    progress(quest, objective).toString()
                }
                field.startsWith("amount_") -> quest.objectives.firstOrNull { it.id == field.removePrefix("amount_") }?.amount?.toString()
                else -> null
            }
        }

        // questline_<id>_<field>
        if (key.startsWith("questline_")) {
            val rest = key.removePrefix("questline_")
            val line = registry.questlines.keys.filter { rest.startsWith("${it}_") }.maxByOrNull { it.length }
                ?.let { registry.questlines.getValue(it) } ?: return null
            return when (val field = rest.removePrefix("${line.id}_")) {
                "name", "name_plain" -> name(line.name, field.endsWith("_plain"))
                "done" -> synchronized(data) { line.quests.count { data.isDone(it.id) } }.toString()
                "total" -> line.quests.size.toString()
                "finished" -> synchronized(data) { line.quests.all { data.isDone(it.id) } }.toString()
                "current", "current_plain" -> name(quests.current(data, line)?.name, field.endsWith("_plain"))
                else -> null
            }
        }
        return null
    }
}
