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
 * - a FemMobs NPC with `quest: <questline>` (FemMobs' npcs.yml, `/femmobs npc`) - the normal way. FemMobs calls
 *   [FemQuestsPlugin.femMobsOpenQuestline] and [FemQuestsPlugin.femMobsNpcTalk]; the link is in FemMobs' config, so
 *   it holds before the NPC is placed;
 * - a FancyNpcs NPC named in the quest file (`npc.fancynpcs`, see [FancyNpcsHook]) - the old live setup;
 * - anything that runs `/femquests talk <player> <questline>` (command blocks);
 * - any real entity carrying the scoreboard tag `femquests.npc.<questline>`.
 * All of them end up opening the same conversation.
 */
class Npcs(private val plugin: FemQuestsPlugin) : Listener {
    private val lastClick = ConcurrentHashMap<UUID, Long>()


    /**
     * Where [line]'s NPC stands, as "x, y, z": the placed FemMobs NPC handing it out, else the FancyNpcs NPC, else
     * the quest file's `npc.location`. Null if none is known.
     */
    fun locationText(line: Questline): String? {
        femMobsNpc(line)?.let { return "${it.blockX}, ${it.blockY}, ${it.blockZ}" }
        line.npc.fancyNpcs?.let { id -> plugin.fancyNpcsHook?.locate(id)?.let { return "${it.blockX}, ${it.blockY}, ${it.blockZ}" } }
        return line.npc.location
    }

    /** How [line]'s NPC is found, for /femquests npc list. */
    fun describe(line: Questline): String {
        val femMobs = femMobsNpc(line)
        val fancy = if (femMobs == null) line.npc.fancyNpcs?.let { id -> plugin.fancyNpcsHook?.locate(id) } else null
        val missing = Msg.plain("admin.npcs.missing", "questline" to line.id, "list" to "/femmobs npc list", "movehere" to "/femmobs npc movehere <id>")
        return when {
            line.daily != null -> Msg.plain("admin.npcs.daily")
            femMobs != null -> Msg.plain("admin.npcs.femmobs-at", "x" to femMobs.blockX, "y" to femMobs.blockY, "z" to femMobs.blockZ, "world" to femMobs.world?.name)
            fancy != null -> Msg.plain("admin.npcs.fancynpcs-at", "x" to fancy.blockX, "y" to fancy.blockY, "z" to fancy.blockZ, "world" to fancy.world?.name)
            line.npc.location != null -> Msg.plain("admin.npcs.file-location", "missing" to missing, "location" to line.npc.location)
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
