package dev.femquests

import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import net.kyori.adventure.text.Component
import org.bukkit.configuration.file.FileConfiguration
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File

enum class ConversationStyle { CHAT, DIALOG }

/** config.yml, read once per (re)load into an immutable snapshot. */
class Settings(
    val style: ConversationStyle,
    val interactCooldownMs: Long,
    val answerTimeoutSeconds: Long,
    val clearAfterSeconds: Long,
    val ignoreCreative: Boolean,
    val actionBar: Boolean,
    val bossBarSeconds: Int,
    val countPlayerDrops: Boolean,
    val autoTrack: Boolean,
    val plainDeliveries: Boolean,
    val bookAliases: List<String>,
    val bookForms: Boolean,
    val autosaveSeconds: Long,
    private val sounds: Map<String, Sound?>,
    /** `main-world`: the world a quest location without one is in; "" = the server's first world. */
    val mainWorld: String = "",
) {
    fun sound(name: String): Sound? = sounds[name]

    companion object {
        private val DEFAULT_SOUNDS = mapOf(
            "accept" to "entity.experience_orb.pickup",
            "objective-done" to "block.note_block.pling",
            "ready" to "entity.player.levelup",
            "complete" to "ui.toast.challenge_complete",
            "abandon" to "block.note_block.bass",
            "unlock" to "block.amethyst_block.chime",
            "book-click" to "ui.button.click",
        )

        fun load(config: FileConfiguration): Settings {
            val style = when (config.getString("conversation.style", "chat")!!.lowercase()) {
                "dialog", "dialogue", "menu" -> ConversationStyle.DIALOG
                else -> ConversationStyle.CHAT
            }
            // A sound missing from an older config.yml uses its default; "" turns it off.
            val sounds = DEFAULT_SOUNDS.mapValues { (key, default) ->
                config.getString("sounds.$key", default)?.takeIf { it.isNotBlank() }?.let { name ->
                    runCatching { Sound.sound(Key.key(name.lowercase()), Sound.Source.MASTER, 1f, 1f) }.getOrNull()
                }
            }
            return Settings(
                style = style,
                interactCooldownMs = config.getLong("conversation.interact-cooldown-ms", 500).coerceAtLeast(0),
                answerTimeoutSeconds = config.getLong("conversation.answer-timeout-seconds", 300).coerceIn(10, 3600),
                clearAfterSeconds = config.getLong("conversation.clear-after-seconds", 4).coerceIn(0, 60),
                ignoreCreative = config.getBoolean("progress.ignore-creative", true),
                actionBar = config.getBoolean("progress.action-bar", false),
                bossBarSeconds = config.getInt("progress.boss-bar-seconds", 5).coerceIn(0, 600),
                countPlayerDrops = config.getBoolean("progress.count-player-drops", false),
                autoTrack = config.getBoolean("tracking.auto-track", true),
                plainDeliveries = config.getBoolean("deliver.plain-items-only", true),
                bookAliases = config.getStringList("quest-book.aliases").map { it.lowercase().trim() }.filter { it.isNotEmpty() },
                bookForms = config.getBoolean("quest-book.bedrock-forms", true),
                autosaveSeconds = config.getLong("autosave-seconds", 120).coerceIn(10, 3600),
                sounds = sounds,
                mainWorld = config.getString("main-world", "")!!.trim(),
            )
        }
    }
}

/**
 * messages.yml. Every lookup falls back to the bundled file, so a message deleted from the server's copy (or added
 * in a newer version) still has text.
 */
class Messages(private val yaml: YamlConfiguration, private val bundled: YamlConfiguration) {
    fun raw(path: String): String = yaml.getString(path) ?: bundled.getString(path) ?: path

    /** The jar's text for [path] (for the colour of a reply, which mustn't change when a server rewords it). */
    fun bundledRaw(path: String): String? = bundled.getString(path)

    /** A message with placeholders; see [Text.render] for how values are inserted. */
    fun get(path: String, vararg placeholders: Pair<String, Any?>): Component = Text.render(raw(path), *placeholders)

    /** A list of lines (e.g. item lore), each parsed; falls back to the bundled list. */
    fun list(path: String): List<Component> =
        (if (yaml.isList(path)) yaml.getStringList(path) else bundled.getStringList(path)).map { Text.item(it) }

    val verbs: Map<String, String> get() = ObjectiveType.entries.associate { it.key to raw("objective-verbs.${it.key}") }

    companion object {
        fun load(file: File, bundled: YamlConfiguration) = Messages(YamlConfiguration.loadConfiguration(file), bundled)
    }
}
