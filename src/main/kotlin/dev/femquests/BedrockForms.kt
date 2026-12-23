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
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Native Bedrock support via Floodgate and/or Geyser-Spigot with Cumulus forms (`SimpleForm`, `ModalForm`).
 *
 * Kept strictly separated from [FloodgateBridge], [GeyserBridge], and [CumulusBridge]: public signatures here only
 * reference JDK, Bukkit, and Adventure types, and optional bridges are only touched after verifying the corresponding
 * plugin is enabled. FemQuests therefore runs cleanly with Floodgate only (e.g. behind Velocity/BungeeCord),
 * Geyser-Spigot only, both, or neither.
 */
object Bedrock {
    enum class Backend(val label: String) { FLOODGATE("Floodgate"), GEYSER("Geyser") }

    /** Bedrock forms understand § colors but not hex ones; legacySection() picks the nearest named color. */
    private val legacy = LegacyComponentSerializer.legacySection()

    @Volatile private var plugin: Plugin? = null
    private val warned = ConcurrentHashMap.newKeySet<String>()

    fun init(plugin: Plugin) { this.plugin = plugin }

    fun hasFloodgate(): Boolean = isPluginEnabled("floodgate")
    fun hasGeyser(): Boolean = isPluginEnabled("Geyser-Spigot")
    fun available(): Boolean = hasFloodgate() || hasGeyser()

    private fun isPluginEnabled(name: String): Boolean =
        runCatching { Bukkit.getPluginManager().isPluginEnabled(name) }.getOrDefault(false)

    /** One line for the log after start-up, probing each installed bridge so broken hooks show up immediately. */
    fun status(): String {
        if (!available()) return "Geyser and Floodgate aren't installed: Bedrock players get the normal conversations."
        val working = ArrayList<String>()
        val broken = ArrayList<String>()
        val pm = Bukkit.getPluginManager()
        fun probe(label: String, pluginName: String, check: () -> Unit) {
            if (!pm.isPluginEnabled(pluginName)) return
            val version = pm.getPlugin(pluginName)?.pluginMeta?.version ?: "?"
            try { check(); working += "$label $version" } catch (e: Throwable) { broken += "$label $version ($e)" }
        }
        probe("Floodgate", "floodgate") { FloodgateBridge.isFloodgatePlayer(UUID(0, 0)) }
        probe("Geyser", "Geyser-Spigot") { GeyserBridge.isBedrockPlayer(UUID(0, 0)) }
        return when {
            broken.isEmpty() -> "Bedrock forms are on (${working.joinToString(", ")})."
            working.isEmpty() -> "Bedrock support is installed but FemQuests couldn't use it: ${broken.joinToString("; ")}. Bedrock players get conversations as chest menus."
            else -> "Bedrock forms are on (${working.joinToString(", ")}); couldn't use ${broken.joinToString("; ")}."
        }
    }

    /** Short summary of active Bedrock bridges, e.g. "Floodgate + Geyser" or "none". */
    fun summary(): String = formatBedrockBackends(hasFloodgate(), hasGeyser())

    /**
     * Which Bedrock bridge recognizes [player], checking Floodgate first and falling back to Geyser-Spigot.
     * If a bridge fails, an unlinked Floodgate UUID (zero MSB) still counts so they get chest menus instead of chat.
     */
    fun backendOf(player: Player): Backend? {
        val uuid = player.uniqueId
        var failed = false
        if (hasFloodgate()) {
            try { if (FloodgateBridge.isFloodgatePlayer(uuid)) return Backend.FLOODGATE } catch (e: Throwable) {
                failed = true
                warn("floodgate-check", "Floodgate couldn't say whether ${player.name} is on Bedrock", e)
            }
        }
        if (hasGeyser()) {
            try { if (GeyserBridge.isBedrockPlayer(uuid)) return Backend.GEYSER } catch (e: Throwable) {
                failed = true
                warn("geyser-check", "Geyser couldn't say whether ${player.name} is on Bedrock", e)
            }
        }
        if (failed && uuid.mostSignificantBits == 0L) return Backend.FLOODGATE
        return null
    }

    fun isBedrock(player: Player): Boolean = backendOf(player) != null

    /** Closes any open Bedrock form for [player], if their bridge supports it. */
    fun closeForm(player: Player) {
        val uuid = player.uniqueId
        if (hasFloodgate() && runCatching { FloodgateBridge.closeForm(uuid) }.getOrDefault(false)) return
        if (hasGeyser()) runCatching { GeyserBridge.closeForm(uuid) }
    }

    /** Human-readable client description, e.g. "Bedrock (Floodgate, GOOGLE, TOUCH)" or "Java (1.21.4 / protocol 769)". */
    fun describe(player: Player): String {
        val backend = backendOf(player) ?: return ViaSupport.describeJava(player)
        val uuid = player.uniqueId
        val (device, input) = when (backend) {
            Backend.FLOODGATE -> runCatching { FloodgateBridge.clientInfo(uuid) }.getOrNull() ?: (null to null)
            Backend.GEYSER -> runCatching { GeyserBridge.clientInfo(uuid) }.getOrNull() ?: (null to null)
        }
        return formatBedrockClientDescription(backend, device, input)
    }

    /**
     * The NPC's lines at the top, one button per answer. [picked] gets the index of the button pressed (it may run on
     * Floodgate/Geyser's thread, so callers must hop to the player's own); closing the form picks nothing.
     */
    fun show(player: Player, title: Component, text: List<Component>, buttons: List<Component>, picked: (Int) -> Unit) {
        val sent = available() && try {
            CumulusBridge.sendSimpleForm(
                player = player,
                title = legacy.serialize(title),
                content = text.joinToString("\n") { legacy.serialize(it) },
                buttons = buttons.map { legacy.serialize(it) },
                picked = picked,
            ).also {
                if (!it) warn("refused", "Couldn't send a Bedrock form to ${player.name}; they get a chest menu instead", null)
            }
        } catch (e: Throwable) {
            warn("send", "Couldn't build/send a Bedrock form for ${player.name}; they get a chest menu instead", e)
            false
        }
        if (!sent) chest(player, title, text, buttons, picked)
    }

    /**
     * Two-button confirmation [org.geysermc.cumulus.form.ModalForm] (e.g. abandon quest). Falls back to [show] (and
     * then a chest menu) if a modal form cannot be sent.
     */
    fun confirm(
        player: Player,
        title: Component,
        text: List<Component>,
        yesLabel: Component,
        noLabel: Component,
        onYes: () -> Unit,
        onNo: () -> Unit,
    ) {
        val sent = available() && try {
            CumulusBridge.sendModalForm(
                player = player,
                title = legacy.serialize(title),
                content = text.joinToString("\n") { legacy.serialize(it) },
                yesLabel = legacy.serialize(yesLabel),
                noLabel = legacy.serialize(noLabel),
                onYes = onYes,
                onNo = onNo,
            )
        } catch (e: Throwable) {
            warn("send-modal", "Couldn't build/send a Bedrock confirm form for ${player.name}; falling back", e)
            false
        }
        if (!sent) {
            show(player, title, text, listOf(yesLabel, noLabel)) { idx -> if (idx == 0) onYes() else onNo() }
        }
    }

    /**
     * A form with no chest fallback, for the quest book (which has its own chest menu). [picked] runs on the player's
     * own thread with the index of the button pressed; closing the form picks nothing. False if no form was sent.
     */
    fun menu(player: Player, title: Component, text: List<Component>, buttons: List<Component>, picked: (Int) -> Unit): Boolean {
        val plugin = plugin ?: return false
        if (!available()) return false
        return try {
            CumulusBridge.sendSimpleForm(
                player = player,
                title = legacy.serialize(title),
                content = text.joinToString("\n") { legacy.serialize(it) },
                buttons = buttons.map { legacy.serialize(it) },
            ) { i -> player.scheduler.run(plugin, { picked(i) }, null) }.also {
                if (!it) warn("refused-book", "Couldn't send a Bedrock quest book form to ${player.name}; they get the chest menu instead", null)
            }
        } catch (e: Throwable) {
            warn("send-book", "Couldn't build/send a Bedrock quest book form for ${player.name}; they get the chest menu instead", e)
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

    internal fun warn(key: String, message: String, e: Throwable?) {
        if (!warned.add(key)) return
        val logger = plugin?.logger ?: return
        logger.warning(if (e == null) message else "$message: $e")
    }
}

internal fun formatBedrockBackends(floodgate: Boolean, geyser: Boolean): String = when {
    floodgate && geyser -> "Floodgate + Geyser"
    floodgate -> "Floodgate"
    geyser -> "Geyser"
    else -> "none"
}

internal fun formatBedrockClientDescription(backend: Bedrock.Backend?, device: String?, inputMode: String?): String {
    if (backend == null) return "Java"
    fun clean(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("UNKNOWN", ignoreCase = true) }
    val parts = listOfNotNull(backend.label, clean(device), clean(inputMode))
    return "Bedrock (${parts.joinToString(", ")})"
}

/** Isolated Floodgate API bridge: only loaded when `floodgate` is enabled. */
internal object FloodgateBridge {
    fun isFloodgatePlayer(uuid: UUID): Boolean =
        org.geysermc.floodgate.api.FloodgateApi.getInstance()?.isFloodgatePlayer(uuid) == true

    fun sendForm(uuid: UUID, form: org.geysermc.cumulus.form.Form): Boolean =
        org.geysermc.floodgate.api.FloodgateApi.getInstance()?.sendForm(uuid, form) == true

    fun closeForm(uuid: UUID): Boolean =
        org.geysermc.floodgate.api.FloodgateApi.getInstance()?.closeForm(uuid) == true

    fun clientInfo(uuid: UUID): Pair<String?, String?> {
        val player = org.geysermc.floodgate.api.FloodgateApi.getInstance()?.getPlayer(uuid) ?: return null to null
        return player.deviceOs?.toString() to player.inputMode?.toString()
    }
}

/** Isolated Geyser API bridge: only loaded when `Geyser-Spigot` is enabled. */
internal object GeyserBridge {
    fun isBedrockPlayer(uuid: UUID): Boolean =
        org.geysermc.geyser.api.GeyserApi.api().isBedrockPlayer(uuid)

    fun sendForm(uuid: UUID, form: org.geysermc.cumulus.form.Form): Boolean =
        org.geysermc.geyser.api.GeyserApi.api().sendForm(uuid, form)

    fun closeForm(uuid: UUID): Boolean {
        val connection = org.geysermc.geyser.api.GeyserApi.api().connectionByUuid(uuid) ?: return false
        connection.closeForm()
        return true
    }

    fun clientInfo(uuid: UUID): Pair<String?, String?> {
        val connection = org.geysermc.geyser.api.GeyserApi.api().connectionByUuid(uuid) ?: return null to null
        return connection.platform().toString() to connection.inputMode().toString()
    }
}

/** Isolated Cumulus form builder bridge: only loaded when Geyser or Floodgate is active. */
internal object CumulusBridge {
    fun sendSimpleForm(
        player: Player,
        title: String,
        content: String,
        buttons: List<String>,
        picked: (Int) -> Unit,
    ): Boolean {
        val builder = org.geysermc.cumulus.form.SimpleForm.builder()
            .title(title)
            .content(content)
        buttons.forEach { builder.button(it) }
        builder.validResultHandler { response -> picked(response.clickedButtonId()) }
        return dispatchForm(player, builder.build())
    }

    fun sendModalForm(
        player: Player,
        title: String,
        content: String,
        yesLabel: String,
        noLabel: String,
        onYes: () -> Unit,
        onNo: () -> Unit,
    ): Boolean {
        val form = org.geysermc.cumulus.form.ModalForm.builder()
            .title(title)
            .content(content)
            .button1(yesLabel)
            .button2(noLabel)
            .validResultHandler { response -> if (response.clickedFirst()) onYes() else onNo() }
            .build()
        return dispatchForm(player, form)
    }

    private fun dispatchForm(player: Player, form: org.geysermc.cumulus.form.Form): Boolean {
        val uuid = player.uniqueId
        if (Bedrock.hasFloodgate()) {
            try { if (FloodgateBridge.sendForm(uuid, form)) return true } catch (e: Throwable) {
                Bedrock.warn("floodgate-send", "Floodgate couldn't send a Bedrock form to ${player.name}", e)
            }
        }
        if (Bedrock.hasGeyser()) {
            try { if (GeyserBridge.sendForm(uuid, form)) return true } catch (e: Throwable) {
                Bedrock.warn("geyser-send", "Geyser couldn't send a Bedrock form to ${player.name}", e)
            }
        }
        return false
    }
}
