package dev.femquests

import org.bukkit.configuration.file.YamlConfiguration

import java.util.UUID



/** One player's state for one quest. */
class QuestRecord(
    var active: Boolean = false,
    val progress: MutableMap<String, Int> = HashMap(),
    var completions: Int = 0,
    /** Epoch millis of the last completion (for repeatable cooldowns) and of the last start. */
    var lastCompleted: Long = 0,
    var started: Long = 0,
) {
    fun copy() = QuestRecord(active, HashMap(progress), completions, lastCompleted, started)
}

/**
 * Everything FemQuests remembers about a player. Listeners on different region threads (Folia) can touch it at
 * the same time, so every read or write goes through `synchronized(data)`.
 */
class PlayerQuests(val uuid: UUID) {
    val records = HashMap<String, QuestRecord>()
    /** The quest the player tracks (placeholders, quest book), or null. */
    var tracked: String? = null
    @Volatile var dirty = false
    /**
     * Set when the database couldn't be read for this player. Saving would replace their real rows with this
     * empty copy, so [PlayerStore] never writes it; they play without saving until the next join.
     */
    @Volatile var unreadable = false

    fun record(id: String): QuestRecord = records.getOrPut(id) { QuestRecord() }
    fun isActive(id: String) = records[id]?.active == true
    fun isDone(id: String) = (records[id]?.completions ?: 0) > 0
    fun progress(quest: String, objective: String) = records[quest]?.progress?.get(objective) ?: 0
    val isEmpty get() = records.isEmpty()

    fun save(): YamlConfiguration = YamlConfiguration().also { yaml ->
        yaml.set("tracked", tracked)
        for ((id, record) in records.toSortedMap()) {
            if (!record.active && record.completions == 0) continue
            val path = "quests.$id"
            yaml.set("$path.active", record.active)
            if (record.completions > 0) yaml.set("$path.completions", record.completions)
            if (record.lastCompleted > 0) yaml.set("$path.last-completed", record.lastCompleted)
            if (record.started > 0) yaml.set("$path.started", record.started)
            record.progress.filterValues { it > 0 }.toSortedMap().forEach { (objective, amount) -> yaml.set("$path.progress.$objective", amount) }
        }
    }

    companion object {
        fun load(uuid: UUID, yaml: YamlConfiguration): PlayerQuests = PlayerQuests(uuid).also { data ->
            data.tracked = yaml.getString("tracked")
            val quests = yaml.getConfigurationSection("quests") ?: return@also
            for (id in quests.getKeys(false)) {
                val s = quests.getConfigurationSection(id) ?: continue
                val progress = HashMap<String, Int>()
                s.getConfigurationSection("progress")?.let { p -> p.getKeys(false).forEach { progress[it] = p.getInt(it) } }
                data.records[id] = QuestRecord(
                    active = s.getBoolean("active"),
                    progress = progress,
                    completions = s.getInt("completions"),
                    lastCompleted = s.getLong("last-completed"),
                    started = s.getLong("started"),
                )
            }
        }
    }
}

