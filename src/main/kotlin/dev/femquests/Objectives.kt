package dev.femquests

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.block.Block
import org.bukkit.block.data.Ageable
import io.papermc.paper.event.player.PlayerTradeEvent
import org.bukkit.entity.Item
import org.bukkit.entity.Villager
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.enchantment.EnchantItemEvent
import org.bukkit.event.entity.EntityBreedEvent
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.EntityTameEvent
import org.bukkit.event.inventory.BrewEvent
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.FurnaceExtractEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerFishEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerItemConsumeEvent
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerTeleportEvent
import org.bukkit.inventory.BrewerInventory
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.meta.PotionMeta
import org.bukkit.persistence.PersistentDataType
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Counts what players do for active objectives. Each handler maps one Bukkit event to one [ObjectiveType]. */
class Objectives(private val plugin: FemQuestsPlugin) : Listener {
    private val quests get() = plugin.quests
    private val registry get() = plugin.registry
    private val placed = PlacedBlocks(plugin)

    private fun uses(type: ObjectiveType) = type in registry.usesType

    // ------------------------------------------------------------------ blocks

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBreak(event: BlockBreakEvent) {
        val block = event.block
        val wasPlaced = block.type in registry.trackedPlacements && placed.isPlaced(block)
        if (wasPlaced) placed.clear(block)
        if (!uses(ObjectiveType.BREAK)) return
        val material = block.type
        val grown = (block.blockData as? Ageable)?.let { it.age >= it.maximumAge } ?: true
        quests.progress(event.player, ObjectiveType.BREAK) { o ->
            o.matchesMaterial(material) && (!o.fullyGrown || grown) && (o.countPlaced || !wasPlaced)
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPlace(event: BlockPlaceEvent) {
        val block = event.blockPlaced
        if (block.type in registry.trackedPlacements) placed.mark(block)
        if (!uses(ObjectiveType.PLACE)) return
        quests.progress(event.player, ObjectiveType.PLACE) { it.matchesMaterial(block.type) }
    }

    // ------------------------------------------------------------------ mobs and animals

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onKill(event: EntityDeathEvent) {
        val killer = event.entity.killer ?: return
        if (!uses(ObjectiveType.KILL)) return
        val type = event.entityType
        val tags = event.entity.scoreboardTags
        quests.progress(killer, ObjectiveType.KILL) { it.matchesEntity(type, tags) }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBreed(event: EntityBreedEvent) {
        val breeder = event.breeder as? Player ?: return
        if (!uses(ObjectiveType.BREED)) return
        quests.progress(breeder, ObjectiveType.BREED) { it.matchesEntity(event.entityType, emptySet()) }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTame(event: EntityTameEvent) {
        val owner = event.owner as? Player ?: return
        if (!uses(ObjectiveType.TAME)) return
        quests.progress(owner, ObjectiveType.TAME) { it.matchesEntity(event.entityType, emptySet()) }
    }

    // ------------------------------------------------------------------ items

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onFish(event: PlayerFishEvent) {
        if (event.state != PlayerFishEvent.State.CAUGHT_FISH || !uses(ObjectiveType.FISH)) return
        val item = (event.caught as? Item)?.itemStack ?: return
        quests.progress(event.player, ObjectiveType.FISH, item.amount) { it.matchesMaterial(item.type) }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onCraft(event: CraftItemEvent) {
        val player = event.whoClicked as? Player ?: return
        if (!uses(ObjectiveType.CRAFT)) return
        val result = event.recipe.result
        val type = result.type
        if (event.isShiftClick) {
            // Shift-click crafts as many as fit; count what actually arrived in the inventory a tick later.
            val before = count(player, type)
            player.scheduler.run(plugin, {
                val made = count(player, type) - before
                if (made > 0) quests.progress(player, ObjectiveType.CRAFT, made) { it.matchesMaterial(type) }
            }, null)
            return
        }
        val cursor = event.cursor
        val fits = cursor.isEmpty || (cursor.isSimilar(result) && cursor.amount + result.amount <= cursor.maxStackSize)
        if (fits) quests.progress(player, ObjectiveType.CRAFT, result.amount) { it.matchesMaterial(type) }
    }

    private fun count(player: Player, type: Material) = player.inventory.storageContents.filterNotNull().filter { it.type == type }.sumOf { it.amount }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onSmelt(event: FurnaceExtractEvent) {
        if (!uses(ObjectiveType.SMELT)) return
        // Paper fires this once per recipe the furnace remembers, each time with the same items; count one.
        val key = "${event.player.uniqueId}:${event.block.x}:${event.block.y}:${event.block.z}:${event.player.world.gameTime}"
        if (lastExtract.put(event.player.uniqueId, key) == key) return
        quests.progress(event.player, ObjectiveType.SMELT, event.itemAmount) { it.matchesMaterial(event.itemType) }
    }

    private val lastExtract = ConcurrentHashMap<UUID, String>()

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onConsume(event: PlayerItemConsumeEvent) {
        if (!uses(ObjectiveType.CONSUME)) return
        quests.progress(event.player, ObjectiveType.CONSUME) { it.matchesMaterial(event.item.type) }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onPickup(event: EntityPickupItemEvent) {
        val player = event.entity as? Player ?: return
        if (!uses(ObjectiveType.PICKUP)) return
        // Items a player dropped don't count, so the same items can't be dropped and picked up again.
        if (event.item.thrower != null && !plugin.settings.countPlayerDrops) return
        val stack = event.item.itemStack
        val amount = stack.amount - event.remaining
        quests.progress(player, ObjectiveType.PICKUP, amount) { it.matchesMaterial(stack.type) }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onEnchant(event: EnchantItemEvent) {
        if (!uses(ObjectiveType.ENCHANT)) return
        val type = event.item.type
        val added = event.enchantsToAdd.keys.map { it.key.key }.toSet()
        quests.progress(event.enchanter, ObjectiveType.ENCHANT) { o ->
            o.matchesMaterial(type) && (o.enchantments.isEmpty() || added.any { it in o.enchantments })
        }
    }

    // ------------------------------------------------------------------ trading

    /** One trade with a villager or wandering trader (shift-click trades count one each). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTrade(event: PlayerTradeEvent) {
        if (!uses(ObjectiveType.TRADE)) return
        val merchant = event.villager
        val profession = (merchant as? Villager)?.profession?.key()?.asString()
        val result = event.trade.result.type
        quests.progress(event.player, ObjectiveType.TRADE) { o ->
            (o.professions.isEmpty() || profession in o.professions) &&
                (o.entities.isEmpty() || merchant.type in o.entities) &&
                o.matchesMaterial(result)
        }
    }

    // ------------------------------------------------------------------ brewing

    /** Who last put something into each brewing stand (BrewEvent has no player). */
    private val brewers = ConcurrentHashMap<String, UUID>()

    private fun standKey(location: Location) = "${location.world?.name}:${location.blockX}:${location.blockY}:${location.blockZ}"

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBrewerClick(event: InventoryClickEvent) {
        val inventory = event.view.topInventory as? BrewerInventory ?: return
        val location = inventory.location ?: return
        brewers[standKey(location)] = event.whoClicked.uniqueId
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBrewerDrag(event: InventoryDragEvent) {
        val inventory = event.view.topInventory as? BrewerInventory ?: return
        val location = inventory.location ?: return
        brewers[standKey(location)] = event.whoClicked.uniqueId
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBrew(event: BrewEvent) {
        if (!uses(ObjectiveType.BREW)) return
        val player = brewers[standKey(event.block.location)]?.let(Bukkit::getPlayer) ?: return
        val potions = event.results.filterNotNull().mapNotNull { item ->
            val meta = item.itemMeta as? PotionMeta ?: return@mapNotNull null
            item.type to (meta.basePotionType?.key?.key?.let(QuestLoader::normalizePotion) ?: return@mapNotNull null)
        }
        for ((itemType, potion) in potions) {
            quests.progress(player, ObjectiveType.BREW) { o ->
                (o.potions.isEmpty() || potion in o.potions) && o.matchesMaterial(itemType)
            }
        }
    }

    // ------------------------------------------------------------------ places

    @EventHandler(priority = EventPriority.MONITOR)
    fun onInteract(event: PlayerInteractEvent) {
        if (event.hand != EquipmentSlot.HAND || !uses(ObjectiveType.INTERACT)) return
        val block = event.clickedBlock ?: return
        val click = when (event.action) {
            Action.RIGHT_CLICK_BLOCK -> "right"
            Action.LEFT_CLICK_BLOCK -> "left"
            else -> return
        }
        val location = block.location
        quests.progress(event.player, ObjectiveType.INTERACT) { o ->
            (o.click == "any" || o.click == click) && o.location?.isNear(location, o.radius) == true && o.matchesMaterial(block.type)
        }
    }

    /** Arriving by /tp, /home or a portal also counts for visit and biome objectives (no step needed). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTeleport(event: PlayerTeleportEvent) = checkSoon(event.player)

    @EventHandler(priority = EventPriority.MONITOR)
    fun onWorldChange(event: PlayerChangedWorldEvent) = checkSoon(event.player)

    private fun checkSoon(player: Player) {
        if (ObjectiveType.VISIT !in registry.usesType && ObjectiveType.BIOME !in registry.usesType) return
        player.scheduler.runDelayed(plugin, { quests.checkVisits(player) }, null, 2L)
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onMove(event: PlayerMoveEvent) {
        val from = event.from; val to = event.to
        if (from.blockX == to.blockX && from.blockY == to.blockY && from.blockZ == to.blockZ) return
        quests.checkVisits(event.player)
    }
}

/**
 * Remembers player-placed blocks in the chunk's persistent data (one int per block), for the block types that
 * `break` objectives count. Placing a log and breaking it again therefore never counts, even across restarts.
 * Region-thread safe: block events run on the thread that owns the chunk.
 */
class PlacedBlocks(plugin: FemQuestsPlugin) {
    private val key = NamespacedKey(plugin, "placed")

    private fun pack(block: Block) = ((block.y + 2048) shl 8) or ((block.x and 15) shl 4) or (block.z and 15)

    fun isPlaced(block: Block): Boolean =
        block.chunk.persistentDataContainer.get(key, PersistentDataType.INTEGER_ARRAY)?.contains(pack(block)) == true

    fun mark(block: Block) {
        val pdc = block.chunk.persistentDataContainer
        val packed = pack(block)
        val current = pdc.get(key, PersistentDataType.INTEGER_ARRAY) ?: IntArray(0)
        if (packed in current) return
        // A chunk keeps at most MAX entries; the oldest are forgotten first.
        val next = if (current.size >= MAX) current.copyOfRange(current.size - MAX + 1, current.size) + packed else current + packed
        pdc.set(key, PersistentDataType.INTEGER_ARRAY, next)
    }

    fun clear(block: Block) {
        val pdc = block.chunk.persistentDataContainer
        val current = pdc.get(key, PersistentDataType.INTEGER_ARRAY) ?: return
        val packed = pack(block)
        val next = current.filter { it != packed }.toIntArray()
        if (next.isEmpty()) pdc.remove(key) else pdc.set(key, PersistentDataType.INTEGER_ARRAY, next)
    }

    private companion object { const val MAX = 4096 }
}
