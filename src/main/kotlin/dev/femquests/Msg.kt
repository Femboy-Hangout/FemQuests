package dev.femquests

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder
import org.bukkit.command.CommandSender

/**
 * Chat styling shared with FemItems and FemMobs: a `[FemQuests]` prefix in the same pink-to-lavender gradient,
 * green for success, red for errors, gray for details, and clickable `▸ /command — description` help lines.
 */
object Msg {
    const val PINK = "#ff7eb6"
    const val LAVENDER = "#c084fc"
    const val SUCCESS = "#7ee8a2"
    const val ERROR = "#ff6b81"
    const val MUTED = "#a1a1aa"

    val PINK_COLOR: TextColor = TextColor.fromHexString(PINK)!!
    val LAVENDER_COLOR: TextColor = TextColor.fromHexString(LAVENDER)!!
    val SUCCESS_COLOR: TextColor = TextColor.fromHexString(SUCCESS)!!
    val ERROR_COLOR: TextColor = TextColor.fromHexString(ERROR)!!
    val MUTED_COLOR: TextColor = TextColor.fromHexString(MUTED)!!

    private val mm = MiniMessage.miniMessage()
    /** messages.yml, set on every (re)load; the key-based helpers below read it. */
    @Volatile var messages: Messages? = null
    /** From messages.yml (`prefix`); this is the built-in default. */
    @Volatile var prefix = "<dark_gray>[</dark_gray><gradient:$PINK:$LAVENDER>FemQuests</gradient><dark_gray>]</dark_gray> "

    enum class Tone(val color: String) { INFO(LAVENDER), SUCCESS(Msg.SUCCESS), ERROR(Msg.ERROR), MUTED(Msg.MUTED) }

    /** A prefixed line. [text] is plain text (never parsed), so player and config names are safe in it. */
    fun line(text: String, tone: Tone = Tone.INFO): Component =
        mm.deserialize("$prefix<color:${tone.color}><text></color>", Placeholder.unparsed("text", text))

    /** A prefixed line whose tone is guessed from its wording: problems in red, finished actions in green. */
    fun auto(text: String): Component = line(text, toneOf(text))

    private val errorWords = listOf(
        "unknown", "only a player", "only players", "failed", "can't", "cannot", "couldn't", "isn't", "aren't",
        "must ", "usage:", "not found", "already", "look at", "no such", "error",
    )
    private val mutedWords = listOf("nothing to", "no quests", "no players")
    private val successWords = listOf(
        "started", "reloaded", "reset", "completed", "bound", "unbound", "spawned", "imported", "import finished",
        "saved", "tracking", "stopped tracking",
    )

    internal fun toneOf(text: String): Tone {
        val lower = text.lowercase()
        return when {
            mutedWords.any { it in lower } -> Tone.MUTED
            successWords.any { lower.startsWith(it) || lower.startsWith("femquests $it") } -> Tone.SUCCESS
            errorWords.any { it in lower } -> Tone.ERROR
            else -> Tone.INFO
        }
    }

    /** [key] in messages.yml with [placeholders] (values never parsed); the key itself when nothing is loaded. */
    fun get(key: String, vararg placeholders: Pair<String, Any?>): Component =
        messages?.get(key, *placeholders) ?: Component.text(key)

    /** Plain words of [key], for menus and forms that colour them in code. */
    fun plain(key: String, vararg placeholders: Pair<String, Any?>): String = Text.plain(get(key, *placeholders))

    /**
     * A prefixed line from messages.yml. [tone] defaults to the one the jar's wording of [key] gives, so a reworded
     * or translated line keeps its colour.
     */
    fun text(key: String, vararg placeholders: Pair<String, Any?>, tone: Tone? = null): Component =
        mm.deserialize("$prefix<color:${(tone ?: toneOf(messages?.bundledRaw(key) ?: "")).color}><text></color>", Placeholder.component("text", get(key, *placeholders)))

    /** A detail line from messages.yml. */
    fun detailText(key: String, vararg placeholders: Pair<String, Any?>): Component = detail(get(key, *placeholders))

    /** A help line whose description is [key] in messages.yml; the syntax stays in code. */
    fun commandText(command: String, key: String, fill: String = command.substringBefore(" <").substringBefore(" [")): Component =
        command(command, get(key), fill)

    /** `  ✦ text` detail line under a header (no prefix), in the FemItems layout. */
    fun detail(text: String): Component = detail(Component.text(text))
    fun detail(text: Component): Component =
        mm.deserialize("<color:$PINK>  ✦</color> <color:$MUTED><text></color>", Placeholder.component("text", text))

    /** A clickable `  ▸ /command — description` line that fills the command into chat. */
    fun command(command: String, description: String, fill: String = command.substringBefore(" <").substringBefore(" [")): Component =
        command(command, Component.text(description), fill)
    fun command(command: String, description: Component, fill: String = command.substringBefore(" <").substringBefore(" [")): Component =
        mm.deserialize(
            "<color:$PINK>  ▸</color> <color:$LAVENDER><command></color> <color:$MUTED>— <description></color>",
            Placeholder.unparsed("command", command),
            Placeholder.component("description", description),
        )
            .clickEvent(ClickEvent.suggestCommand("$fill "))
            .hoverEvent(HoverEvent.showText(get("admin.click-to-fill", "command" to fill)))
}

/** Sends a styled `[FemQuests]` line; the tone (success, error, info) is picked from the wording. */
fun CommandSender.say(text: String) = sendMessage(Msg.auto(text))

/** Sends [key] from messages.yml as a `[FemQuests]` line; nothing when the server set it to "". */
fun CommandSender.reply(key: String, vararg placeholders: Pair<String, Any?>, tone: Msg.Tone? = null) {
    if (Msg.messages?.raw(key)?.isEmpty() == true) return
    sendMessage(Msg.text(key, *placeholders, tone = tone))
}
