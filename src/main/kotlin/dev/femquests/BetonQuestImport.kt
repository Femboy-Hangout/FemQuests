package dev.femquests

import org.bukkit.command.CommandSender
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.sql.DriverManager
import java.util.UUID
import kotlin.math.absoluteValue

/**
 * `/femquests import betonquest`: copies players' progress out of BetonQuest's SQLite database. Which BetonQuest
 * tags and objectives mean what is written in `betonquest-import.yml` (bundled for the ported quests).
 *
 * Per questline, the furthest quest a player reached decides everything: earlier quests count as finished (old
 * BetonQuest chains deleted their `*_done` tags as they went), that quest is finished if it has a done tag, and
 * otherwise active with its objective progress.
 */
class BetonQuestImport(private val plugin: FemQuestsPlugin) {
    class ObjectiveMapping(val objective: String?, val doneTag: String?)
    class QuestMapping(val started: List<String>, val done: List<String>, val objectives: Map<String, ObjectiveMapping>)

    /** One player's BetonQuest state: their tags and objective instructions, keys as `package>name`. */
    class Source(val tags: Set<String>, val objectives: Map<String, String>)

    class Report {
        var players = 0; var imported = 0; var skipped = 0; var finished = 0; var active = 0
    }

    fun run(sender: CommandSender, mode: String) {
        val dryRun = mode == "dry-run"
        val overwrite = mode == "overwrite"
        val mappingFile = File(plugin.dataFolder, "betonquest-import.yml")
        if (!mappingFile.exists()) plugin.saveResource("betonquest-import.yml", false)
        val yaml = YamlConfiguration.loadConfiguration(mappingFile)
        val database = File(plugin.dataFolder.parentFile.parentFile, yaml.getString("database") ?: "plugins/BetonQuest/database.db")
        if (!database.exists()) { plugin.tell(sender, "Import failed: ${database.path} not found (set database: in betonquest-import.yml)."); return }
        val prefix = yaml.getString("table-prefix") ?: "betonquest_"
        val mappings = parseMappings(yaml.getConfigurationSection("quests"))
        val unknown = mappings.keys.filter { it !in plugin.registry.quests }
        if (unknown.isNotEmpty()) plugin.tell(sender, "Import note: no loaded quest for ${unknown.joinToString(", ")}; those are skipped.")

        val sources = try { readDatabase(database, prefix) } catch (e: Exception) {
            plugin.tell(sender, "Import failed reading ${database.name}: ${e.message}"); return
        }
        val report = Report()
        for ((uuid, source) in sources) {
            report.players++
            val records = convert(plugin.registry, mappings, source)
            if (records.isEmpty()) continue
            val done = dryRun || plugin.store.edit(uuid) { data ->
                if (!data.isEmpty && !overwrite) return@edit false
                data.records.clear()
                data.records.putAll(records)
                data.tracked = records.entries.firstOrNull { it.value.active }?.key
                true
            }
            if (!done) { report.skipped++; continue }
            report.imported++
            report.finished += records.values.count { it.completions > 0 }
            report.active += records.values.count { it.active }
        }
        val verb = if (dryRun) "Import dry run (nothing saved)" else "Import finished"
        val wouldBe = if (dryRun) "would get" else "got"
        plugin.tell(sender, "$verb: ${report.imported} of ${report.players} BetonQuest players $wouldBe progress " +
            "(${report.finished} finished quests, ${report.active} active).")
        if (report.skipped > 0) plugin.tell(sender, "${report.skipped} players already had FemQuests progress and were left alone (use 'overwrite' to replace it).")
        plugin.logger.info("$verb from ${database.path}: ${report.imported}/${report.players} players, ${report.finished} finished, ${report.active} active, ${report.skipped} skipped")
    }

    /** Reads every player's active profile's tags and objectives. */
    private fun readDatabase(file: File, prefix: String): Map<UUID, Source> {
        Class.forName("org.sqlite.JDBC")
        val tags = HashMap<String, MutableSet<String>>()
        val objectives = HashMap<String, MutableMap<String, String>>()
        val profiles = HashMap<UUID, String>()
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { connection ->
            connection.createStatement().use { st ->
                st.executeQuery("SELECT playerID, active_profile FROM ${prefix}player").use { rs ->
                    while (rs.next()) runCatching { profiles[UUID.fromString(rs.getString(1))] = rs.getString(2) }
                }
                st.executeQuery("SELECT profileID, tag FROM ${prefix}tags").use { rs ->
                    while (rs.next()) tags.getOrPut(rs.getString(1)) { HashSet() } += rs.getString(2)
                }
                st.executeQuery("SELECT profileID, objective, instructions FROM ${prefix}objectives").use { rs ->
                    while (rs.next()) objectives.getOrPut(rs.getString(1)) { HashMap() }[rs.getString(2)] = rs.getString(3) ?: ""
                }
            }
        }
        return profiles.mapValues { (_, profile) -> Source(tags[profile].orEmpty(), objectives[profile].orEmpty()) }
    }

    companion object {
        fun parseMappings(section: ConfigurationSection?): Map<String, QuestMapping> {
            if (section == null) return emptyMap()
            return section.getKeys(false).associateWith { id ->
                val s = section.getConfigurationSection(id)!!
                fun list(path: String) = if (s.isList(path)) s.getStringList(path) else listOfNotNull(s.getString(path))
                val objectives = s.getConfigurationSection("objectives")?.let { os ->
                    os.getKeys(false).associateWith { key ->
                        os.getConfigurationSection(key)?.let { ObjectiveMapping(it.getString("objective"), it.getString("done-tag")) }
                            ?: ObjectiveMapping(os.getString(key), null)
                    }
                }.orEmpty()
                QuestMapping(list("started"), list("done"), objectives)
            }
        }

        /**
         * Progress stored in a BetonQuest counting objective, `target/amountLeft/direction/lastChange`
         * (e.g. `-48/-15/-1/1` = 33 of 48 blocks broken). A bare number means nothing was done yet.
         */
        fun countedProgress(instructions: String): Int {
            val parts = instructions.trim().split('/')
            if (parts.size < 2) return 0
            val target = parts[0].trim().toIntOrNull() ?: return 0
            val left = parts[1].trim().toIntOrNull() ?: return 0
            return (target - left).absoluteValue
        }

        /** Turns one player's BetonQuest state into FemQuests records. Pure, apart from reading the registry. */
        fun convert(registry: QuestRegistry, mappings: Map<String, QuestMapping>, source: Source): Map<String, QuestRecord> {
            val records = HashMap<String, QuestRecord>()
            val now = System.currentTimeMillis()
            for (line in registry.questlines.values) {
                val mapped = line.quests.filter { it.id in mappings }
                if (mapped.isEmpty()) continue
                fun done(q: Quest) = mappings.getValue(q.id).done.any { it in source.tags }
                fun started(q: Quest) = mappings.getValue(q.id).started.any { it in source.tags }
                val furthest = mapped.lastOrNull { done(it) || started(it) } ?: continue
                for (quest in line.quests) {
                    if (quest.index > furthest.index) break
                    val finished = quest.index < furthest.index || done(quest)
                    if (finished) { records[quest.id] = QuestRecord(completions = 1, lastCompleted = now); continue }
                    val mapping = mappings[quest.id] ?: continue
                    val progress = HashMap<String, Int>()
                    for (objective in quest.objectives) {
                        val m = mapping.objectives[objective.id] ?: continue
                        val amount = when {
                            m.doneTag != null && m.doneTag in source.tags -> objective.amount
                            m.objective != null -> source.objectives[m.objective]?.let(::countedProgress) ?: 0
                            else -> 0
                        }.coerceAtMost(objective.amount)
                        if (amount > 0) progress[objective.id] = amount
                    }
                    records[quest.id] = QuestRecord(active = true, progress = progress, started = now)
                }
            }
            return records
        }
    }
}
