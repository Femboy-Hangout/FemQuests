package dev.femquests

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Entity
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
 * Quest NPCs. FemQuests doesn't create NPCs itself; a questline's NPC is any of:
 * - a FancyNpcs NPC named in the quest file (`npc.fancynpcs`, its id or name; see [FancyNpcsHook]) - the normal way;
 * - anything that runs `/femquests talk <player> <questline>` (command blocks, FancyNpcs console_command actions);
 * - any real entity carrying the scoreboard tag `femquests.npc.<questline>`;
 * - a FemMobs NPC with `quest: <questline>` (FemMobs calls [FemQuestsPlugin.femMobsOpenQuestline]; unused for now).
 * All of them end up opening the same conversation.
 */
class Npcs(private val plugin: FemQuestsPlugin) : Listener {
    private val lastClick = ConcurrentHashMap<UUID, Long>()


    /**
     * Where [line]'s NPC stands, as "x, y, z": the FancyNpcs NPC if it exists, else a FemMobs NPC handing it out,
     * else the quest file's `npc.location`. Null if none is known.
     */
    fun locationText(line: Questline): String? {
        line.npc.fancyNpcs?.let { id -> plugin.fancyNpcsHook?.locate(id)?.let { return "${it.blockX}, ${it.blockY}, ${it.blockZ}" } }
        femMobsNpc(line)?.let { return "${it.blockX}, ${it.blockY}, ${it.blockZ}" }
        return line.npc.location
    }

    /** How [line]'s NPC is found, for /femquests npc list. */
    fun describe(line: Questline): String {
        val fancy = line.npc.fancyNpcs?.let { id -> plugin.fancyNpcsHook?.locate(id) }
        val femMobs = if (fancy == null) femMobsNpc(line) else null
        val missing = line.npc.fancyNpcs?.let { "FancyNpcs NPC '$it' not found (/npc create $it)" } ?: "no npc.fancynpcs in ${line.id}.yml"
        return when {
            line.daily != null -> "none needed (daily quests start from /quests)"
            fancy != null -> "FancyNpcs NPC at ${fancy.blockX}, ${fancy.blockY}, ${fancy.blockZ} (${fancy.world?.name})"
            femMobs != null -> "FemMobs NPC at ${femMobs.blockX}, ${femMobs.blockY}, ${femMobs.blockZ} (${femMobs.world?.name})"
            line.npc.location != null -> "$missing; messages use the file's location ${line.npc.location}"
            else -> missing
        }
    }

    /**
     * Where the FemMobs NPC with `quest: <this questline>` stands (FemMobs' `femQuestsNpcLocation`, called by
     * reflection because FemMobs is a separate, optional plugin). Null without FemMobs or such an NPC.
     */
    private fun femMobsNpc(line: Questline): Location? = runCatching {
        val femMobs = Bukkit.getPluginManager().getPlugin("FemMobs")?.takeIf { it.isEnabled } ?: return null
        femMobs.javaClass.getMethod("femQuestsNpcLocation", String::class.java).invoke(femMobs, line.id) as? Location
    }.getOrNull()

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

    // ------------------------------------------------------------------ tagged entities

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
        // Tagged villagers don't open trades and tagged armor stands don't swap items.
        event.isCancelled = true
        val line = questlineOf(entity)
        interact(event.player, line, setOfNotNull(line?.id))
    }

    /** Tagged NPCs can't be hurt (players punching the quest giver by accident, mobs, lava). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onDamage(event: EntityDamageEvent) {
        if (event.entity.scoreboardTags.any { it.startsWith(TAG_PREFIX) }) event.isCancelled = true
    }

    companion object {
        const val TAG_PREFIX = "femquests.npc."
    }
}
