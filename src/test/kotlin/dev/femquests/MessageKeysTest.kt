package dev.femquests

import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every messages.yml key the code names exists, and moved texts read exactly as before. */
class MessageKeysTest {
    private val bundled = YamlConfiguration().apply { load(File("src/main/resources/messages.yml")) }
    private val adminLiteral = Regex("\"(admin(?:\\.[a-z0-9-]+)+)\"")
    private val helperLiteral = Regex("\\b(?:reply|text|detailText|get|plain|tellText)\\(\\s*\"([a-z][a-z0-9-]*(?:\\.[a-z0-9-]+)+)\"")

    @Test
    fun `every key the code uses is in the bundled messages yml`() {
        val missing = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().withIndex().flatMap { (i, line) ->
                (adminLiteral.findAll(line) + helperLiteral.findAll(line)).map { it.groupValues[1] }
                    .filter { !bundled.isString(it) }.map { "${file.name}:${i + 1} $it" }
            }
        }.toList()
        assertTrue(missing.isEmpty(), "Keys missing from messages.yml:\n" + missing.joinToString("\n"))
    }

    @Test
    fun `staff texts read like the old hardcoded lines`() {
        Msg.messages = Messages(bundled, bundled)
        assertEquals("FemQuests reloaded: 3 questlines, 9 quests, messages.yml.",
            Msg.plain("admin.reload.done", "questlines" to 3, "quests" to 9))
        assertEquals("Reset 2 quest(s) for Bob.", Msg.plain("admin.reset.done", "count" to 2, "player" to "Bob"))
        assertEquals("Unknown quest '<red>x'.", Msg.plain("admin.unknown-quest", "quest" to "<red>x"))
        assertEquals(Msg.Tone.SUCCESS, Msg.toneOf(bundled.getString("admin.reload.done")!!))
        assertEquals(Msg.Tone.ERROR, Msg.toneOf(bundled.getString("admin.unknown-player")!!))
    }
}
