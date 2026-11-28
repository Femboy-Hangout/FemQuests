package dev.femquests

import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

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
    /** Quest shown in the player's boss bar, or null. */
    var tracked: String? = null
    @Volatile var dirty = false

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

/**
 * Player files in `plugins/FemQuests/playerdata/<uuid>.yml`. Online players are cached; files are read on the
 * async pre-login thread and written off the main threads. [fileLock] keeps an offline edit (admin command,
 * import) and a join from reading and writing the same file at once.
 */
class PlayerStore(private val folder: File, private val logger: Logger) {
    private val cache = ConcurrentHashMap<UUID, PlayerQuests>()
    private val fileLock = Any()

    init { folder.mkdirs() }

    private fun file(uuid: UUID) = File(folder, "$uuid.yml")

    /** The cached data of an online player, or null if it hasn't loaded (never blocks). */
    fun cached(uuid: UUID): PlayerQuests? = cache[uuid]

    /** Cached data, loading it from disk first if needed (blocking file read). */
    fun get(uuid: UUID): PlayerQuests = cache[uuid] ?: cache.computeIfAbsent(uuid) { readFile(it) }

    /** Cached data, or a read-only copy from disk for an offline player (not cached; blocking). */
    fun peek(uuid: UUID): PlayerQuests = cache[uuid] ?: readFile(uuid)

    /** Loads a joining player's file; called from AsyncPlayerPreLoginEvent. */
    fun preload(uuid: UUID) { get(uuid) }

    /** Writes and forgets a player who left. A quick rejoin's read waits on [fileLock] until this is written. */
    fun unload(uuid: UUID) {
        synchronized(fileLock) {
            val data = cache.remove(uuid) ?: return
            write(data)
        }
    }

    private fun readFile(uuid: UUID): PlayerQuests = synchronized(fileLock) {
        val file = file(uuid)
        if (!file.exists()) return PlayerQuests(uuid)
        try {
            PlayerQuests.load(uuid, YamlConfiguration.loadConfiguration(file))
        } catch (e: Exception) {
            logger.warning("Couldn't read ${file.name}, starting that player fresh: ${e.message}")
            PlayerQuests(uuid)
        }
    }

    /** Writes one player's file (blocking). Snapshot under the data lock, write under the file lock. */
    fun write(data: PlayerQuests) {
        val text = synchronized(data) { data.dirty = false; data.save().saveToString() }
        synchronized(fileLock) {
            try {
                val file = file(data.uuid)
                val temp = File(folder, "${data.uuid}.yml.tmp")
                temp.writeText(text)
                if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
            } catch (e: Exception) {
                logger.warning("Couldn't save quest data for ${data.uuid}: ${e.message}")
            }
        }
    }

    /** Writes every cached player with unsaved changes (blocking; run it async). */
    fun saveDirty(): Int = cache.values.filter { it.dirty }.onEach { write(it) }.size

    fun saveAll() = cache.values.forEach { write(it) }

    /**
     * Changes a player's data whether they're online or not (blocking; run it async for offline players).
     * Online players' changes are saved by the next autosave; offline players' file is written right away.
     */
    fun <T> edit(uuid: UUID, block: (PlayerQuests) -> T): T {
        cache[uuid]?.let { data -> return synchronized(data) { block(data).also { data.dirty = true } } }
        synchronized(fileLock) {
            val data = readFile(uuid)
            val result = synchronized(data) { block(data) }
            write(data)
            return result
        }
    }

    /** Every player who has a file (for the import report and admin lookups). */
    fun knownPlayers(): List<UUID> = folder.listFiles { f -> f.extension == "yml" }.orEmpty()
        .mapNotNull { runCatching { UUID.fromString(it.nameWithoutExtension) }.getOrNull() }

    val onlineCount get() = cache.size
}
