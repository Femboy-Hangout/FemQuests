package dev.femquests

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer

/**
 * Text from quest files and messages.yml. Everything is MiniMessage, but BetonQuest-style `&` colour codes
 * (`&a`, `&l`, `&#ff88aa`) are also understood so old quest text can be pasted in unchanged.
 */
object Text {
    private val mm = MiniMessage.miniMessage()
    private val plain = PlainTextComponentSerializer.plainText()

    private val legacyCodes = mapOf(
        '0' to "<black>", '1' to "<dark_blue>", '2' to "<dark_green>", '3' to "<dark_aqua>", '4' to "<dark_red>",
        '5' to "<dark_purple>", '6' to "<gold>", '7' to "<gray>", '8' to "<dark_gray>", '9' to "<blue>",
        'a' to "<green>", 'b' to "<aqua>", 'c' to "<red>", 'd' to "<light_purple>", 'e' to "<yellow>",
        'f' to "<white>", 'k' to "<obfuscated>", 'l' to "<bold>", 'm' to "<strikethrough>", 'n' to "<underlined>",
        'o' to "<italic>", 'r' to "<reset>",
    )
    private val legacyHex = Regex("&#([0-9a-fA-F]{6})")
    private val legacyCode = Regex("&([0-9a-fk-orA-FK-OR])")

    /** Turns `&` codes into MiniMessage tags; text without them is returned unchanged. */
    fun fromLegacy(text: String): String {
        if ('&' !in text) return text
        return text
            .replace(legacyHex) { "<#${it.groupValues[1]}>" }
            .replace(legacyCode) { legacyCodes[it.groupValues[1].lowercase()[0]] ?: it.value }
    }

    /** Parses config text into a component; `\n` written in YAML strings becomes a line break. */
    fun parse(text: String, resolvers: TagResolver = TagResolver.empty()): Component =
        mm.deserialize(fromLegacy(text).replace("\\n", "<newline>"), resolvers)

    /** Parses text for item names and lore, where Minecraft would otherwise italicize it. */
    fun item(text: String, resolvers: TagResolver = TagResolver.empty()): Component =
        parse(text, resolvers).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)

    /**
     * Renders a template with placeholders. Component values are inserted as-is, strings are inserted as plain
     * text (so player names can't inject tags). Use [parsed] for strings from config that should keep formatting.
     */
    fun render(template: String, vararg placeholders: Pair<String, Any?>): Component = parse(template, resolvers(*placeholders))

    fun resolvers(vararg placeholders: Pair<String, Any?>): TagResolver = TagResolver.resolver(placeholders.map { (key, value) ->
        when (value) {
            is Component -> Placeholder.component(key, value)
            null -> Placeholder.unparsed(key, "")
            else -> Placeholder.unparsed(key, value.toString())
        }
    })

    /** Config text (quest names, NPC lines) parsed into a component for use as a placeholder value. */
    fun parsed(text: String?): Component = if (text.isNullOrEmpty()) Component.empty() else parse(text)

    fun plain(component: Component): String = plain.serialize(component)

    /** Plain text of config text, without any formatting tags (for logs and command replies). */
    fun plain(text: String): String = plain(parse(text))

    /** `OAK_LOG` → `Oak Log`. */
    fun pretty(name: String): String =
        name.substringAfter(':').lowercase().split('_').filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }

    /** `3725` seconds → `1h 2m`; under a minute → `45s`. */
    fun duration(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0)
        val days = s / 86400; val hours = s % 86400 / 3600; val minutes = s % 3600 / 60; val seconds = s % 60
        return when {
            days > 0 -> Msg.plain("units.days-hours", "d" to days, "h" to hours)
            hours > 0 -> Msg.plain("units.hours-minutes", "h" to hours, "m" to minutes)
            minutes > 0 -> Msg.plain("units.minutes-seconds", "m" to minutes, "s" to seconds)
            else -> Msg.plain("units.seconds", "s" to seconds)
        }
    }
}
