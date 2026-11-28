package dev.femquests

import de.oliver.fancynpcs.api.actions.ActionTrigger
import de.oliver.fancynpcs.api.events.NpcInteractEvent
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
        if (event.interactionType == ActionTrigger.LEFT_CLICK) return
        val data = event.npc.data
        val line = plugin.registry.forFancyNpc(data.id, data.name)
        plugin.npcs.interact(event.player, line, setOfNotNull(data.id, data.name, line?.id))
    }
}
