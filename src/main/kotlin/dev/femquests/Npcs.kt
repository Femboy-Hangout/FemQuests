package dev.femquests

import org.bukkit.Location
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Mob
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.inventory.EquipmentSlot
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Quest NPCs. A questline's NPC is either a FancyNpcs NPC (`npc.fancynpcs` in the quest file, see
 * [FancyNpcsHook]) or any real entity carrying the scoreboard tag `femquests.npc.<questline>`
 * (`/femquests npc bind` or `/femquests npc spawn`). Both end up in [interact].
 */
class Npcs(private val plugin: FemQuestsPlugin) : Listener {
    private val lastClick = ConcurrentHashMap<UUID, Long>()

    /**
     * A player clicked an NPC. [refs] are the names a `talk` objective can use for it (questline id, FancyNpcs
     * id and name); [line] is the questline it gives out, if any. Any thread.
     */
    fun interact(player: Player, line: Questline?, refs: Set<String>) {
        val now = System.currentTimeMillis()
        val last = lastClick.put(player.uniqueId, now) ?: 0
        if (now - last < plugin.settings.interactCooldownMs) return
        player.scheduler.run(plugin, {
            plugin.quests.progress(player, ObjectiveType.TALK) { o -> refs.any { it.equals(o.npc, ignoreCase = true) } }
            if (line != null) plugin.conversations.open(player, line)
        }, null)
    }

    fun forget(player: Player) { lastClick.remove(player.uniqueId) }

    // ------------------------------------------------------------------ bound entities

    private fun questlineOf(entity: Entity): Questline? = entity.scoreboardTags
        .firstOrNull { it.startsWith(TAG_PREFIX) }
        ?.let { plugin.registry.questlines[it.removePrefix(TAG_PREFIX)] }

    @EventHandler(priority = EventPriority.LOW)
    fun onInteractEntity(event: PlayerInteractEntityEvent) = handle(event)

    @EventHandler(priority = EventPriority.LOW)
    fun onInteractAtEntity(event: PlayerInteractAtEntityEvent) = handle(event)

    private fun handle(event: PlayerInteractEntityEvent) {
        if (event.hand != EquipmentSlot.HAND) return
        val entity = event.rightClicked
        if (entity.scoreboardTags.none { it.startsWith(TAG_PREFIX) }) return
        // Bound villagers don't open trades and bound armor stands don't swap items.
        event.isCancelled = true
        val line = questlineOf(entity)
        interact(event.player, line, setOfNotNull(line?.id))
    }

    /** Bound NPCs can't be hurt (players punching the quest giver by accident, mobs, lava). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onDamage(event: EntityDamageEvent) {
        if (event.entity.scoreboardTags.any { it.startsWith(TAG_PREFIX) }) event.isCancelled = true
    }

    /** Makes [entity] the NPC of [line]. Entity thread. */
    fun bind(entity: Entity, line: Questline) {
        entity.scoreboardTags.filter { it.startsWith(TAG_PREFIX) }.forEach { entity.removeScoreboardTag(it) }
        entity.addScoreboardTag(TAG_PREFIX + line.id)
        entity.isPersistent = true
        if (entity is LivingEntity) entity.removeWhenFarAway = false
    }

    /** Removes the binding; returns the questline id it had, if any. Entity thread. */
    fun unbind(entity: Entity): String? {
        val tag = entity.scoreboardTags.firstOrNull { it.startsWith(TAG_PREFIX) } ?: return null
        entity.removeScoreboardTag(tag)
        return tag.removePrefix(TAG_PREFIX)
    }

    /** Spawns a standing, silent, unhurtable NPC for [line] at [location], facing [face]. Region thread. */
    fun spawn(location: Location, face: Location, line: Questline, type: EntityType): Entity {
        val spot = location.clone().apply { direction = face.toVector().subtract(location.toVector()) }
        return location.world.spawnEntity(spot, type, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM) { entity ->
            entity.customName(Text.parsed(line.npc.name))
            entity.isCustomNameVisible = true
            entity.isSilent = true
            entity.isInvulnerable = true
            if (entity is Mob) entity.setAI(false)
            bind(entity, line)
        }
    }

    companion object {
        const val TAG_PREFIX = "femquests.npc."
    }
}
