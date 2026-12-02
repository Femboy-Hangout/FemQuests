package dev.femquests

import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.sql.Connection
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

/**
 * Player progress in an embedded H2 database, `plugins/FemQuests/database.mv.db`. Online players are cached;
 * rows are read on the async pre-login thread and written off the main threads. One connection is shared and
 * every statement runs under [lock], which also keeps an offline edit (admin command, import) and a join from
 * interleaving.
 */
class PlayerStore(dataFolder: File, private val logger: Logger) : AutoCloseable {
    private val cache = ConcurrentHashMap<UUID, PlayerQuests>()
    private val lock = Any()
    private val connection: Connection

    init {
        dataFolder.mkdirs()
        val path = File(dataFolder, "database").absolutePath
        // The driver is used directly (not through DriverManager), so another plugin's H2 can't get in the way.
        // DB_CLOSE_ON_EXIT=FALSE: FemQuests closes it itself, after the last save on shutdown.
        connection = org.h2.Driver().connect(
            "jdbc:h2:file:$path;DB_CLOSE_ON_EXIT=FALSE",
            Properties().apply { put("user", "sa"); put("password", "") },
        ) ?: error("H2 refused the database URL")
        createTables()
        migrateYamlFiles(File(dataFolder, "playerdata"))
    }

    private fun createTables() = synchronized(lock) {
        connection.createStatement().use { st ->
            st.execute("CREATE TABLE IF NOT EXISTS fq_players (uuid VARCHAR(36) PRIMARY KEY, tracked VARCHAR(128))")
            st.execute(
                "CREATE TABLE IF NOT EXISTS fq_quests (uuid VARCHAR(36) NOT NULL, quest VARCHAR(128) NOT NULL, " +
                    "active BOOLEAN NOT NULL, completions INT NOT NULL, last_completed BIGINT NOT NULL, " +
                    "started BIGINT NOT NULL, PRIMARY KEY (uuid, quest))",
            )
            st.execute(
                "CREATE TABLE IF NOT EXISTS fq_progress (uuid VARCHAR(36) NOT NULL, quest VARCHAR(128) NOT NULL, " +
                    "objective VARCHAR(128) NOT NULL, amount INT NOT NULL, PRIMARY KEY (uuid, quest, objective))",
            )
        }
    }

    /** Moves FemQuests 1.0.0's `playerdata/<uuid>.yml` files into the database once, then renames the folder. */
    private fun migrateYamlFiles(folder: File) {
        val files = folder.listFiles { f -> f.extension == "yml" }.orEmpty()
        if (files.isEmpty()) return
        var moved = 0
        for (file in files) {
            val uuid = runCatching { UUID.fromString(file.nameWithoutExtension) }.getOrNull() ?: continue
            try {
                if (!read(uuid).isEmpty) continue
                write(PlayerQuests.load(uuid, YamlConfiguration.loadConfiguration(file)))
                moved++
            } catch (e: Exception) {
                logger.warning("Couldn't move ${file.name} into the database: ${e.message}")
            }
        }
        val renamed = folder.renameTo(File(folder.parentFile, "playerdata-old"))
        logger.info("Moved $moved player files into the H2 database" + if (renamed) "; the old files are in playerdata-old/." else ".")
    }

    /** The cached data of an online player, or null if it hasn't loaded (never blocks). */
    fun cached(uuid: UUID): PlayerQuests? = cache[uuid]

    /** Cached data, loading it from the database first if needed (blocking). */
    fun get(uuid: UUID): PlayerQuests = cache[uuid] ?: cache.computeIfAbsent(uuid) { read(it) }

    /** Cached data, or a read-only copy from the database for an offline player (not cached; blocking). */
    fun peek(uuid: UUID): PlayerQuests = cache[uuid] ?: read(uuid)

    /** Loads a joining player's data; called from AsyncPlayerPreLoginEvent. */
    fun preload(uuid: UUID) { get(uuid) }

    /** Writes and forgets a player who left. A quick rejoin's read waits on [lock] until this is written. */
    fun unload(uuid: UUID) {
        synchronized(lock) {
            val data = cache.remove(uuid) ?: return
            write(data)
        }
    }

    private fun read(uuid: UUID): PlayerQuests = synchronized(lock) {
        val data = PlayerQuests(uuid)
        val id = uuid.toString()
        try {
            connection.prepareStatement("SELECT tracked FROM fq_players WHERE uuid = ?").use { ps ->
                ps.setString(1, id)
                ps.executeQuery().use { rs -> if (rs.next()) data.tracked = rs.getString(1) }
            }
            connection.prepareStatement("SELECT quest, active, completions, last_completed, started FROM fq_quests WHERE uuid = ?").use { ps ->
                ps.setString(1, id)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        data.records[rs.getString(1)] = QuestRecord(rs.getBoolean(2), HashMap(), rs.getInt(3), rs.getLong(4), rs.getLong(5))
                    }
                }
            }
            connection.prepareStatement("SELECT quest, objective, amount FROM fq_progress WHERE uuid = ?").use { ps ->
                ps.setString(1, id)
                ps.executeQuery().use { rs ->
                    while (rs.next()) data.records[rs.getString(1)]?.progress?.put(rs.getString(2), rs.getInt(3))
                }
            }
        } catch (e: Exception) {
            data.records.clear()
            data.tracked = null
            data.unreadable = true
            logger.warning("Couldn't read quest data for $uuid: ${e.message}. Their saved progress is left untouched; " +
                "nothing is saved for them until they rejoin and it can be read.")
        }
        data
    }

    /** Writes one player (blocking): snapshot under the data lock, then replace their rows in one transaction. */
    fun write(data: PlayerQuests) {
        // Never overwrite rows that couldn't be read with an empty copy.
        if (data.unreadable) { data.dirty = false; return }
        val (tracked, records) = synchronized(data) {
            data.dirty = false
            data.tracked to data.records.filter { it.value.active || it.value.completions > 0 }.mapValues { it.value.copy() }
        }
        val id = data.uuid.toString()
        synchronized(lock) {
            try {
                connection.autoCommit = false
                for (table in listOf("fq_progress", "fq_quests")) {
                    connection.prepareStatement("DELETE FROM $table WHERE uuid = ?").use { ps -> ps.setString(1, id); ps.executeUpdate() }
                }
                connection.prepareStatement("MERGE INTO fq_players (uuid, tracked) KEY (uuid) VALUES (?, ?)").use { ps ->
                    ps.setString(1, id); ps.setString(2, tracked); ps.executeUpdate()
                }
                connection.prepareStatement("INSERT INTO fq_quests VALUES (?, ?, ?, ?, ?, ?)").use { ps ->
                    for ((quest, r) in records) {
                        ps.setString(1, id); ps.setString(2, quest); ps.setBoolean(3, r.active); ps.setInt(4, r.completions)
                        ps.setLong(5, r.lastCompleted); ps.setLong(6, r.started); ps.addBatch()
                    }
                    ps.executeBatch()
                }
                connection.prepareStatement("INSERT INTO fq_progress VALUES (?, ?, ?, ?)").use { ps ->
                    for ((quest, r) in records) for ((objective, amount) in r.progress) {
                        if (amount <= 0) continue
                        ps.setString(1, id); ps.setString(2, quest); ps.setString(3, objective); ps.setInt(4, amount); ps.addBatch()
                    }
                    ps.executeBatch()
                }
                connection.commit()
            } catch (e: Exception) {
                runCatching { connection.rollback() }
                data.dirty = true
                logger.warning("Couldn't save quest data for ${data.uuid}: ${e.message}")
            } finally {
                runCatching { connection.autoCommit = true }
            }
        }
    }

    /** Writes every cached player with unsaved changes (blocking; run it async). */
    fun saveDirty(): Int = cache.values.filter { it.dirty }.onEach { write(it) }.size

    fun saveAll() = cache.values.forEach { write(it) }

    /**
     * Changes a player's data whether they're online or not (blocking; run it async for offline players).
     * Online players' changes are saved by the next autosave; offline players are written right away.
     */
    fun <T> edit(uuid: UUID, block: (PlayerQuests) -> T): T {
        cache[uuid]?.let { data -> return synchronized(data) { block(data).also { data.dirty = true } } }
        synchronized(lock) {
            val data = read(uuid)
            val result = synchronized(data) { block(data) }
            write(data)
            return result
        }
    }


    override fun close() {
        synchronized(lock) { runCatching { connection.close() } }
    }
}
