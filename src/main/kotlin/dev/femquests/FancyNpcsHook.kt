package dev.femquests

import de.oliver.fancynpcs.api.FancyNpcsPlugin
import de.oliver.fancynpcs.api.actions.ActionTrigger
import de.oliver.fancynpcs.api.events.NpcInteractEvent
import org.bukkit.Location
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener

/**
 * Talking to FancyNpcs NPCs. Only loaded when FancyNpcs is installed (this class references its API). An NPC
 * belongs to the questline whose `npc.fancynpcs` matches its id or name; every NPC also counts for `talk`
 * objectives by its id and name. Right-clicks only, like BetonQuest's default.
 */
class FancyNpcsHook(private val plugin: FemQuestsPlugin) : Listener {
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onNpcInteract(event: NpcInteractEvent) {
        // Bedrock touch/controller players tapping an NPC often send a left-click/attack packet instead of interact.
        if (event.interactionType == ActionTrigger.LEFT_CLICK && !Bedrock.isBedrock(event.player)) return
        val data = event.npc.data
        val line = plugin.registry.forFancyNpc(data.id, data.name)
        plugin.npcs.interact(event.player, line, setOfNotNull(data.id, data.name, line?.id))
    }

    /**
     * The FancyNpcs NPC's look and spot, for FemMobs' `/femmobs npc import quests` (plain values only, so FemMobs
     * needs no FancyNpcs classes). Null if there's no such NPC.
     */
    fun describe(idOrName: String): Map<String, Any?>? = runCatching {
        val manager = FancyNpcsPlugin.get().npcManager
        val data = (manager.getNpcById(idOrName) ?: manager.getNpc(idOrName))?.data ?: return null
        val skin = data.skinData?.let { s ->
            when {
                s.hasTexture() -> "texture:${s.textureValue}:${s.textureSignature}"
                s.identifier?.matches(Regex("[A-Za-z0-9_]{1,16}")) == true -> s.identifier
                else -> null
            }
        }
        mapOf(
            "location" to data.location, "skin" to skin, "slim" to (data.skinData?.variant?.name == "SLIM"),
            "glowing" to data.isGlowing, "glowColor" to data.glowingColor?.toString(),
            "lookAtPlayers" to data.isTurnToPlayer, "scale" to data.scale.toDouble(),
        )
    }.getOrNull()

    /** Where the FancyNpcs NPC with this id (or name) stands, or null if there's no such NPC. */
    fun locate(idOrName: String): Location? = runCatching {
        val manager = FancyNpcsPlugin.get().npcManager
        (manager.getNpcById(idOrName) ?: manager.getNpc(idOrName))?.data?.location
    }.onFailure { warnOnce("locate", it) }.getOrNull()

    private val warned = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Logs a FancyNpcs API failure once per kind, so a FancyNpcs update that changes its API shows up. */
    private fun warnOnce(what: String, error: Throwable) {
        if (warned.add(what + error.javaClass.name)) plugin.logger.warning("FancyNpcs $what failed: $error")
    }
}
