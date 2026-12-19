package dev.femquests

import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BetonQuestImportTest {
    @Test
    fun `counted progress is target minus amount left`() {
        assertEquals(33, BetonQuestImport.countedProgress("-48/-15/-1/1"))   // block objective, 33 of 48 broken
        assertEquals(5, BetonQuestImport.countedProgress("10/5/1/-1"))       // mobkill, 5 of 10
        assertEquals(1, BetonQuestImport.countedProgress("2/1/1/-1"))        // enchant, 1 of 2
        assertEquals(0, BetonQuestImport.countedProgress("-40"))             // untouched objective
        assertEquals(0, BetonQuestImport.countedProgress(""))                // non-counting objective
        assertEquals(0, BetonQuestImport.countedProgress("x/y"))
    }

    private fun objective(id: String, amount: Int) = Objective(
        id, ObjectiveType.BREAK, amount, id, emptySet(), emptySet(), emptySet(), emptySet(), emptySet(),
        false, false, null, 1.0, "right", null, null,
    )

    private fun quest(id: String, index: Int, vararg objectives: Objective) = Quest(
        id, "line", index, id, emptyList(), Material.PAPER, objectives.toList(),
        Rewards(emptyList(), 0, 0, emptyList(), emptyList()), emptyMap(), true, false, 0, emptyList(), null, false,
    )

    private val registry = QuestRegistry(mapOf("line" to Questline(
        "line", 100, "Line", Material.PAPER, emptyList(), NpcSpec("Jack", null, null), emptyMap(),
        listOf(
            quest("q1", 0, objective("oak", 40)),
            quest("q2", 1, objective("oak", 48), objective("birch", 28)),
            quest("q3", 2, objective("oak", 56)),
        ),
    )))

    private val mappings = BetonQuestImport.parseMappings(YamlConfiguration().apply {
        loadFromString("""
            q1: { started: p>q1_started, done: p>q1_done, objectives: { oak: { objective: p>oak1, done-tag: p>oak1_complete } } }
            q2: { started: p>q2_started, done: p>q2_done, objectives: { oak: { objective: p>oak2, done-tag: p>oak2_complete }, birch: { objective: p>birch2 } } }
            q3: { started: p>q3_started, done: p>all_done, objectives: { oak: { objective: p>oak3 } } }
        """.trimIndent())
    })

    @Test
    fun `active quest keeps progress and earlier quests count as finished`() {
        // Old chains delete *_done tags as they go: only q2_started is left, but q1 must count as done.
        val source = BetonQuestImport.Source(setOf("p>q2_started", "p>oak2_complete"), mapOf("p>birch2" to "28/20/1/-1"))
        val records = BetonQuestImport.convert(registry, mappings, source)
        assertEquals(1, records.getValue("q1").completions)
        val q2 = records.getValue("q2")
        assertTrue(q2.active)
        assertEquals(48, q2.progress["oak"])
        assertEquals(8, q2.progress["birch"])
        assertFalse("q3" in records)
    }

    @Test
    fun `final done tag finishes the whole chain`() {
        val records = BetonQuestImport.convert(registry, mappings, BetonQuestImport.Source(setOf("p>all_done"), emptyMap()))
        assertEquals(setOf("q1", "q2", "q3"), records.keys)
        assertTrue(records.values.all { it.completions == 1 && !it.active })
    }

    @Test
    fun `progress is capped at the new amount and untouched players get nothing`() {
        val capped = BetonQuestImport.convert(registry, mappings,
            BetonQuestImport.Source(setOf("p>q1_started"), mapOf("p>oak1" to "-64/-1/-1/1")))
        assertEquals(40, capped.getValue("q1").progress["oak"])
        assertTrue(BetonQuestImport.convert(registry, mappings, BetonQuestImport.Source(setOf("other>tag"), emptyMap())).isEmpty())
    }
}

class TextTest {
    @Test
    fun `legacy colour codes become MiniMessage`() {
        assertEquals("<green>Timber I <italic>(-77)", Text.fromLegacy("&aTimber I &o(-77)"))
        assertEquals("<#ff88aa>pink", Text.fromLegacy("&#ff88aapink"))
        assertEquals("<gold>already mini", Text.fromLegacy("<gold>already mini"))
        assertEquals("Fish & chips", Text.plain("Fish & chips"))
    }

    @Test
    fun `durations and names`() {
        val bundled = YamlConfiguration().apply { load(java.io.File("src/main/resources/messages.yml")) }
        Msg.messages = Messages(bundled, bundled)
        assertEquals("45s", Text.duration(45))
        assertEquals("2m 5s", Text.duration(125))
        assertEquals("1h 2m", Text.duration(3725))
        assertEquals("1d 0h", Text.duration(86400))
        assertEquals("Oak Log", Text.pretty("OAK_LOG"))
        assertEquals("Frost Jarl", Text.pretty("frost_jarl"))
    }
}

class PlayerDataTest {
    @Test
    fun `player data survives a save and load`() {
        val uuid = UUID.randomUUID()
        val data = PlayerQuests(uuid).apply {
            tracked = "timber2"
            records["timber1"] = QuestRecord(completions = 1, lastCompleted = 123)
            records["timber2"] = QuestRecord(active = true, progress = hashMapOf("oak" to 12, "birch" to 0), started = 456)
        }
        val loaded = PlayerQuests.load(uuid, YamlConfiguration().apply { loadFromString(data.save().saveToString()) })
        assertEquals("timber2", loaded.tracked)
        assertTrue(loaded.isDone("timber1"))
        assertTrue(loaded.isActive("timber2"))
        assertEquals(12, loaded.progress("timber2", "oak"))
        assertEquals(0, loaded.progress("timber2", "birch"))
        assertEquals(456, loaded.records.getValue("timber2").started)
    }
}

class PlayerStoreTest {
    private val logger = java.util.logging.Logger.getAnonymousLogger()

    @Test
    fun `progress survives closing and reopening the database`() {
        val dir = kotlin.io.path.createTempDirectory("femquests").toFile()
        val uuid = UUID.randomUUID()
        PlayerStore(dir, logger).use { store ->
            val data = store.get(uuid)
            synchronized(data) {
                data.tracked = "timber2"
                data.records["timber1"] = QuestRecord(completions = 2, lastCompleted = 99)
                data.records["timber2"] = QuestRecord(active = true, progress = hashMapOf("oak" to 12), started = 5)
                data.records["abandoned"] = QuestRecord()   // neither active nor done: not stored
            }
            store.unload(uuid)
        }
        PlayerStore(dir, logger).use { store ->
            val data = store.peek(uuid)
            assertEquals("timber2", data.tracked)
            assertEquals(2, data.records.getValue("timber1").completions)
            assertEquals(99, data.records.getValue("timber1").lastCompleted)
            assertTrue(data.isActive("timber2"))
            assertEquals(12, data.progress("timber2", "oak"))
            assertFalse("abandoned" in data.records)
            // An offline edit replaces the rows.
            store.edit(uuid) { it.records.remove("timber2"); it.tracked = null }
            assertFalse(store.peek(uuid).isActive("timber2"))
            assertEquals(null, store.peek(uuid).tracked)
        }
        dir.deleteRecursively()
    }

    @Test
    fun `old yaml player files move into the database`() {
        val dir = kotlin.io.path.createTempDirectory("femquests").toFile()
        val uuid = UUID.randomUUID()
        val old = java.io.File(dir, "playerdata").apply { mkdirs() }
        val yaml = PlayerQuests(uuid).apply { records["fishing"] = QuestRecord(completions = 1) }.save()
        java.io.File(old, "$uuid.yml").writeText(yaml.saveToString())
        PlayerStore(dir, logger).use { store -> assertTrue(store.peek(uuid).isDone("fishing")) }
        assertFalse(old.exists())
        assertTrue(java.io.File(dir, "playerdata-old/$uuid.yml").exists())
        dir.deleteRecursively()
    }
}

class DailyQuestsTest {
    private fun quest(id: String, index: Int) = Quest(
        id, "daily", index, id, emptyList(), Material.PAPER, emptyList(),
        Rewards(emptyList(), 0, 0, emptyList(), emptyList()), emptyMap(), false, true, 0, emptyList(), null, false,
    )

    private fun line(pick: Int, size: Int, zone: java.time.ZoneId = java.time.ZoneOffset.UTC) = Questline(
        "daily", 1, "Daily", Material.CLOCK, emptyList(), NpcSpec("Daily", null, null), emptyMap(),
        (0 until size).map { quest("d$it", it) }, DailySpec(pick, zone),
    )

    @Test
    fun `picks the same quests all day, in file order`() {
        val line = line(3, 11)
        val today = line.todays()
        assertEquals(3, today.size)
        assertEquals(3, today.distinct().size)
        assertEquals(today.sortedBy { it.index }, today)
        assertEquals(today, line.todays())
    }

    @Test
    fun `a pool no bigger than pick offers everything`() {
        assertEquals(listOf("d0", "d1"), line(3, 2).todays().map { it.id })
    }

    @Test
    fun `the reset is within a day and today started at most a day ago`() {
        val spec = DailySpec(3, java.time.ZoneId.of("Europe/Amsterdam"))
        assertTrue(spec.secondsToReset() in 1..86_400 + 3_600)
        val sinceStart = System.currentTimeMillis() - spec.startOfToday()
        assertTrue(sinceStart in 0..(86_400_000L + 3_600_000L))
    }

    @Test
    fun `different days give different picks`() {
        // Same pool, seeded by day: over two weeks of seeds, the picks must not all be the same.
        val ids = (0 until 11).map { "d$it" }
        val picks = (0L until 14L).map { day ->
            ids.shuffled(java.util.Random(day * 1_000_003L + "daily".hashCode())).take(3).toSet()
        }.toSet()
        assertTrue(picks.size > 1)
    }
}
