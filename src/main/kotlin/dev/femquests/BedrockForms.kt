package dev.femquests

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.lang.reflect.InvocationTargetException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Consumer

/**
 * Conversations for Bedrock players (Geyser + Floodgate). Bedrock can't click chat answers or use Java dialog
 * windows, so a page with answers is sent as a Bedrock form: the NPC's lines at the top, one button per answer. If a
 * form can't be sent, the player gets a chest menu instead (the lines on a book, one slot per answer).
 *
 * Floodgate is reached through its own class loader by reflection, so FemQuests never depends on sharing a classpath
 * with it and runs fine without it. Anything that goes wrong is logged once instead of silently falling back to chat.
 */
object Bedrock {
    /** Bedrock forms understand § colors but not hex ones; legacySection() picks the nearest named color. */
    private val legacy = LegacyComponentSerializer.legacySection()

    @Volatile private var plugin: Plugin? = null
    /** The Floodgate plugin instance [api] was made for; a reloaded Floodgate gets a new hook. */
    @Volatile private var hookedTo: Plugin? = null
    @Volatile private var api: Floodgate? = null
    @Volatile private var hookError: String? = null
    private val warned = ConcurrentHashMap.newKeySet<String>()

    fun init(plugin: Plugin) { this.plugin = plugin }

    /** One line for the log after start-up, so admins can see whether Bedrock players get forms. */
    fun status(): String {
        val fg = floodgatePlugin() ?: return "Floodgate isn't installed: Bedrock players get the normal conversations."
        val version = fg.pluginMeta.version
        return if (floodgate() != null) "Bedrock forms are on (Floodgate $version)."
        else "Floodgate $version is installed but FemQuests couldn't use it (${hookError ?: "unknown error"}): Bedrock players get conversations as chest menus."
    }

    private fun floodgatePlugin(): Plugin? = Bukkit.getPluginManager().getPlugin("floodgate")?.takeIf { it.isEnabled }

    private fun floodgate(): Floodgate? {
        val fg = floodgatePlugin() ?: return null
        if (hookedTo === fg) return api
        synchronized(this) {
            if (hookedTo !== fg) {
                api = try { Floodgate(fg.javaClass.classLoader) } catch (e: Throwable) {
                    hookError = cause(e).toString()
                    warn("hook", "Couldn't hook into Floodgate, Bedrock players get conversations as chest menus", e)
                    null
                }
                hookedTo = fg
            }
            return api
        }
    }

    /**
     * Whether [player] is on Bedrock. Asks Floodgate; if FemQuests can't reach its API, a Floodgate UUID (one that
     * starts with zeros, which unlinked Bedrock players get) still counts, so they get chest menus instead of chat.
     */
    fun isBedrock(player: Player): Boolean {
        if (floodgatePlugin() == null) return false
        val api = floodgate() ?: return player.uniqueId.mostSignificantBits == 0L
        return try { api.isPlayer(player.uniqueId) } catch (e: Throwable) {
            warn("check", "Floodgate couldn't say whether ${player.name} is on Bedrock", e)
            player.uniqueId.mostSignificantBits == 0L
        }
    }

    /**
     * The NPC's lines at the top, one button per answer. [picked] gets the index of the button pressed (it may run on
     * Floodgate's thread, so it must hop to the player's own); closing the form picks nothing.
     */
    fun show(player: Player, title: Component, text: List<Component>, buttons: List<Component>, picked: (Int) -> Unit) {
        val api = floodgate()
        val sent = api != null && try {
            api.simple(legacy.serialize(title), text.joinToString("\n") { legacy.serialize(it) }, buttons.map { legacy.serialize(it) },
                player.uniqueId, picked).also {
                if (!it) warn("refused", "Floodgate didn't send a Bedrock form to ${player.name}; they get a chest menu instead", null)
            }
        } catch (e: Throwable) {
            warn("send", "Couldn't send a Bedrock form to ${player.name}; they get a chest menu instead", e)
            false
        }
        if (!sent) chest(player, title, text, buttons, picked)
    }

    /**
     * A form with no chest fallback, for the quest book (which has its own chest menu). [picked] runs on the player's
     * own thread with the index of the button pressed; closing the form picks nothing. False if no form was sent.
     */
    fun menu(player: Player, title: Component, text: List<Component>, buttons: List<Component>, picked: (Int) -> Unit): Boolean {
        val plugin = plugin ?: return false
        val api = floodgate() ?: return false
        return try {
            api.simple(legacy.serialize(title), text.joinToString("\n") { legacy.serialize(it) }, buttons.map { legacy.serialize(it) },
                player.uniqueId) { i -> player.scheduler.run(plugin, { picked(i) }, null) }.also {
                if (!it) warn("refused-book", "Floodgate didn't send a Bedrock form to ${player.name}; they get the chest menu instead", null)
            }
        } catch (e: Throwable) {
            warn("send-book", "Couldn't send a Bedrock form to ${player.name}; they get the chest menu instead", e)
            false
        }
    }

    /**
     * When no form can be sent: a chest menu, which Bedrock players can tap. The NPC's lines are on a book in the
     * middle of the top row (tap it to read them), and each answer is a slot below.
     */
    private fun chest(player: Player, title: Component, text: List<Component>, buttons: List<Component>, picked: (Int) -> Unit) {
        val plugin = plugin ?: return
        val rows = (1 + (buttons.size + 8) / 9).coerceIn(2, 6)
        val menu = Menu(rows, title)
        val lines = text.ifEmpty { listOf(Component.text("...", NamedTextColor.GRAY)) }
        menu.set(4, item(Material.WRITABLE_BOOK, lines.first(), lines.drop(1)))
        buttons.take((rows - 1) * 9).forEachIndexed { i, label ->
            menu.set(9 + i, item(Material.PAPER, label, emptyList())) { p, _ ->
                p.closeInventory()
                picked(i)
            }
        }
        player.scheduler.run(plugin, { menu.open(player) }, null)
    }

    private fun item(material: Material, name: Component, lore: List<Component>): ItemStack = ItemStack(material).also { item ->
        item.editMeta { meta ->
            meta.displayName(name.colorIfAbsent(NamedTextColor.WHITE).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE))
            if (lore.isNotEmpty()) meta.lore(lore.map { it.colorIfAbsent(NamedTextColor.GRAY).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE) })
            meta.addItemFlags(*ItemFlag.entries.toTypedArray())
        }
    }

    private fun cause(e: Throwable): Throwable = if (e is InvocationTargetException && e.cause != null) e.cause!! else e

    private fun warn(key: String, message: String, e: Throwable?) {
        if (!warned.add(key)) return
        val logger = plugin?.logger ?: return
        logger.warning(if (e == null) message else "$message: ${cause(e)}")
    }
}

/**
 * Floodgate's API (Cumulus forms), looked up in Floodgate's own class loader. Only the handful of methods FemQuests
 * uses; every name and signature here matches Floodgate 2.2 / Cumulus 1.1.
 */
private class Floodgate(private val loader: ClassLoader) {
    private fun type(name: String): Class<*> = Class.forName(name, true, loader)
    private val string = String::class.java

    private val apiType = type("org.geysermc.floodgate.api.FloodgateApi")
    private val instance: Any = apiType.getMethod("getInstance").invoke(null) ?: error("FloodgateApi.getInstance() is null")
    private val isFloodgatePlayer = apiType.getMethod("isFloodgatePlayer", UUID::class.java)
    private val sendForm = apiType.getMethod("sendForm", UUID::class.java, type("org.geysermc.cumulus.form.Form"))

    private val builder = type("org.geysermc.cumulus.form.util.FormBuilder")
    private val title = builder.getMethod("title", string)
    private val validHandler = builder.getMethod("validResultHandler", Consumer::class.java)
    private val build = builder.getMethod("build")

    private val simpleBuilder = type("org.geysermc.cumulus.form.SimpleForm").getMethod("builder")
    private val simpleType = type("org.geysermc.cumulus.form.SimpleForm\$Builder")
    private val content = simpleType.getMethod("content", string)
    private val button = simpleType.getMethod("button", string)
    private val clickedButtonId = type("org.geysermc.cumulus.response.SimpleFormResponse").getMethod("clickedButtonId")

    fun isPlayer(id: UUID): Boolean = isFloodgatePlayer.invoke(instance, id) as Boolean

    fun simple(title: String, content: String, buttons: List<String>, player: UUID, clicked: (Int) -> Unit): Boolean {
        val form = simpleBuilder.invoke(null) ?: error("SimpleForm.builder() returned null")
        this.title.invoke(form, title)
        this.content.invoke(form, content)
        buttons.forEach { button.invoke(form, it) }
        validHandler.invoke(form, Consumer<Any> { clicked(clickedButtonId.invoke(it) as Int) })
        val built = build.invoke(form) ?: error("build() returned null")
        return sendForm.invoke(instance, player, built) as Boolean
    }
}
