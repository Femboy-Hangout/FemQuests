package dev.femquests

import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Tag
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.EntityType
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.EnchantmentStorageMeta
import org.bukkit.inventory.meta.PotionMeta
import org.bukkit.potion.PotionType
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** What a player has to do for one objective. Each type is counted by one listener in [Objectives]. */
enum class ObjectiveType(val key: String) {
    BREAK("break"), PLACE("place"), KILL("kill"), FISH("fish"), CRAFT("craft"), SMELT("smelt"), BREW("brew"),
    ENCHANT("enchant"), PICKUP("pickup"), DELIVER("deliver"), INTERACT("interact"), VISIT("visit"), TALK("talk"),
    CONSUME("consume"), BREED("breed"), TAME("tame"), TRADE("trade"), BIOME("biome");

    companion object {
        fun of(key: String): ObjectiveType? = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
    }
}

/** A block position (or a point with a radius) in a world, written as `{ world: world, x: 1, y: 64, z: 2 }`. */
data class QuestLocation(val world: String, val x: Double, val y: Double, val z: Double) {
    fun isNear(location: Location, radius: Double): Boolean {
        if (location.world?.name != world) return false
        val dx = location.x - x; val dy = location.y - y; val dz = location.z - z
        return dx * dx + dy * dy + dz * dz <= radius * radius
    }

    override fun toString() = "${x.toInt()}, ${y.toInt()}, ${z.toInt()}"
}

class Objective(
    val id: String,
    val type: ObjectiveType,
    val amount: Int,
    /** Shown in progress lines; config `label`, or built from the type and the first block/item/mob. */
    val label: String,
    /** Blocks or items. Empty means any. */
    val materials: Set<Material>,
    val entities: Set<EntityType>,
    /** Kill: scoreboard tags, any of which counts (FemMobs mobs carry `forsaken.<profile>`). */
    val tags: Set<String>,
    /** Brew: base potion names (`healing` also counts strong and long healing). */
    val potions: Set<String>,
    /** Enchant: enchantment keys, any of which counts. Empty means any enchantment. */
    val enchantments: Set<String>,
    /** Break: only fully grown crops count. */
    val fullyGrown: Boolean,
    /** Break: whether blocks a player placed count. Off by default so placing and re-breaking can't farm it. */
    val countPlaced: Boolean,
    val location: QuestLocation?,
    val radius: Double,
    /** Interact: `right`, `left` or `any`. */
    val click: String,
    /** Talk: the questline id, FancyNpcs id or FancyNpcs name of the NPC to talk to. */
    val npc: String?,
    /** Sent to the player when this objective is finished. */
    val message: String?,
    /** Trade: villager professions (`minecraft:farmer`), any of which counts. Empty means any merchant. */
    val professions: Set<String> = emptySet(),
    /** Biome: biome keys (`minecraft:cherry_grove`), any of which counts. */
    val biomes: Set<String> = emptySet(),
    /** Deliver: the items only have to be carried at turn-in; the player keeps them (`keep: true`). */
    val keep: Boolean = false,
) {
    fun matchesMaterial(material: Material) = materials.isEmpty() || material in materials
    fun matchesEntity(type: EntityType, scoreboardTags: Set<String>): Boolean {
        if (entities.isEmpty() && tags.isEmpty()) return true
        if (tags.isNotEmpty() && scoreboardTags.none { it in tags }) return false
        return entities.isEmpty() || type in entities
    }
}

class ItemReward(
    val material: Material,
    val amount: Int,
    val name: String?,
    val lore: List<String>,
    val enchantments: Map<Enchantment, Int>,
    /** For potions, splash/lingering potions and tipped arrows: the potion type (`long_fire_resistance`). */
    val potion: PotionType? = null,
) {
    fun create(): ItemStack = ItemStack(material, amount).also { item ->
        if (name != null || lore.isNotEmpty() || enchantments.isNotEmpty() || potion != null) item.editMeta { meta ->
            name?.let { meta.displayName(Text.item(it)) }
            if (lore.isNotEmpty()) meta.lore(lore.map { Text.item(it) })
            // An enchanted book stores its enchantments (usable in an anvil); anything else wears them.
            enchantments.forEach { (enchantment, level) ->
                if (meta is EnchantmentStorageMeta) meta.addStoredEnchant(enchantment, level, true) else meta.addEnchant(enchantment, level, true)
            }
            if (potion != null && meta is PotionMeta) meta.basePotionType = potion
        }
    }

    /** `16× Emerald`, `2× Fire Resistance Potion`, or the custom name. */
    fun describe(): String {
        val what = name?.let(Text::plain)
            ?: potion?.let { "${Text.pretty(it.key.key.removePrefix("long_").removePrefix("strong_"))} ${Text.pretty(material.name)}" }
            ?: Text.pretty(material.name)
        // Enchanted books say what they hold: "1× Enchanted Book (Looting III)".
        val held = if (name == null && material == Material.ENCHANTED_BOOK && enchantments.isNotEmpty())
            " (" + enchantments.entries.joinToString(", ") { (e, l) -> "${Text.pretty(e.key.key)} ${roman(l)}" } + ")" else ""
        return "${amount}× $what$held"
    }
}

private fun roman(n: Int) = listOf("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X").getOrElse(n - 1) { n.toString() }

class Rewards(
    val items: List<ItemReward>,
    val xpLevels: Int,
    val xpPoints: Int,
    /** Console commands; `<player>` (or BetonQuest's `%player%`) is the player's name. */
    val commands: List<String>,
    /** Extra lines for the quest book and the completion message, e.g. for rewards given by commands. */
    val display: List<String>,
) {
    /** Every reward as a short text, for the book and the "Rewards:" line. */
    fun describe(): List<String> = buildList {
        display.forEach { add(it) }
        items.forEach { add(it.describe()) }
        if (xpLevels > 0) add("$xpLevels XP levels")
        if (xpPoints > 0) add("$xpPoints XP")
    }

    val isEmpty get() = items.isEmpty() && xpLevels <= 0 && xpPoints <= 0 && commands.isEmpty()
}

class Quest(
    val id: String,
    val questlineId: String,
    /** Position in its questline; quests are offered in this order. */
    val index: Int,
    val name: String,
    val description: List<String>,
    val icon: Material,
    val objectives: List<Objective>,
    val rewards: Rewards,
    /** NPC lines for this quest; anything missing falls back to the questline, then messages.yml. */
    val dialogue: Map<String, String>,
    /** `true`: the player returns to the NPC to finish. `false`: it finishes as soon as the objectives are done. */
    val turnIn: Boolean,
    val repeatable: Boolean,
    val cooldownSeconds: Long,
    /** Quests (from any questline) that must be finished first, besides the previous one in this questline. */
    val requires: List<String>,
    val permission: String?,
    /** Tell the whole server when someone finishes it. */
    val broadcast: Boolean,
) {
    val hasDeliveries = objectives.any { it.type == ObjectiveType.DELIVER }
}

class NpcSpec(
    /** The name shown in conversations and "return to" messages. */
    val name: String,
    /** FancyNpcs NPC id (UUID) or name. */
    val fancyNpcs: String?,
    /** Where the NPC stands, for "return to <npc> (x, y, z)" messages. Free text. */
    val location: String?,
)

/**
 * A daily questline: every day [pick] of its quests are offered (the same ones for everyone), each can be done
 * once that day, and everything resets at midnight in [zone]. Players start them from the quest book.
 */
class DailySpec(val pick: Int, val zone: ZoneId) {
    fun today(): LocalDate = LocalDate.now(zone)
    fun startOfToday(): Long = today().atStartOfDay(zone).toInstant().toEpochMilli()
    fun secondsToReset(): Long =
        ((today().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - System.currentTimeMillis()) / 1000).coerceAtLeast(1)
}

class Questline(
    val id: String,
    /** Sort order in the quest book and lists (`order:`, lower first; easy questlines first). */
    val order: Int,
    val name: String,
    val icon: Material,
    val description: List<String>,
    val npc: NpcSpec,
    val dialogue: Map<String, String>,
    val quests: List<Quest>,
    /** Set for a daily questline (`daily:`), null for a normal one. */
    val daily: DailySpec? = null,
) {
    /** Today's quests of a daily questline (in file order), or every quest of a normal one. */
    fun todays(): List<Quest> {
        val spec = daily ?: return quests
        if (quests.size <= spec.pick) return quests
        val random = java.util.Random(spec.today().toEpochDay() * 1_000_003L + id.hashCode())
        return quests.shuffled(random).take(spec.pick).sortedBy { it.index }
    }
}

/** Every loaded questline, with lookups used by listeners. Immutable; replaced as a whole on reload. */
class QuestRegistry(val questlines: Map<String, Questline>) {
    val quests: Map<String, Quest> = questlines.values.flatMap { it.quests }.associateBy { it.id }

    fun questline(quest: Quest): Questline = questlines.getValue(quest.questlineId)

    /** Questline bound to a FancyNpcs NPC, by its id or name (case-insensitive). */
    fun forFancyNpc(id: String, name: String): Questline? = questlines.values.firstOrNull { line ->
        line.npc.fancyNpcs?.let { it.equals(id, true) || it.equals(name, true) } == true
    }

    /** Blocks whose placement is remembered, so re-breaking them doesn't count for `break` objectives. */
    val trackedPlacements: Set<Material> = quests.values.flatMap { it.objectives }
        .filter { it.type == ObjectiveType.BREAK && !it.countPlaced && !it.fullyGrown }
        .flatMap { it.materials }.toSet()

    val usesType: Set<ObjectiveType> = quests.values.flatMap { q -> q.objectives.map { it.type } }.toSet()

    companion object {
        val EMPTY = QuestRegistry(emptyMap())
    }
}

/**
 * Reads every `.yml` file in `quests/`. One file is one questline: an NPC and its quests in order. A broken file is skipped
 * with its errors listed; the others still load.
 */
object QuestLoader {
    /** World for a location without one (`main-world`, else the server's first world); set by [load]. */
    @Volatile private var defaultWorld = "world"

    class Result(val registry: QuestRegistry, val errors: List<String>)

    private val ID = Regex("[a-z0-9_\\-]+")

    fun load(folder: File, verbs: Map<String, String>, defaultWorld: String = "world"): Result {
        this.defaultWorld = defaultWorld
        val errors = mutableListOf<String>()
        val lines = linkedMapOf<String, Questline>()
        val files = folder.walkTopDown().filter { it.isFile && it.extension in setOf("yml", "yaml") }.sortedBy { it.path }.toList()
        for (file in files) {
            val id = file.nameWithoutExtension.lowercase()
            val fileErrors = mutableListOf<String>()
            val yaml = YamlConfiguration()
            try { yaml.load(file) } catch (e: Exception) {
                errors += "${file.name}: invalid YAML: ${e.message?.lineSequence()?.firstOrNull()}"; continue
            }
            if (yaml.getBoolean("disabled", false)) continue
            if (!ID.matches(id)) { errors += "${file.name}: file names may only use a-z, 0-9, _ and -"; continue }
            if (id in lines) { errors += "${file.name}: another questline is already called '$id'"; continue }
            val line = runCatching { parseQuestline(id, yaml, verbs, fileErrors) }
                .getOrElse { fileErrors += it.message ?: it.toString(); null }
            if (fileErrors.isNotEmpty() || line == null) {
                errors += fileErrors.map { "${file.name}: $it" }
                continue
            }
            lines[id] = line
        }
        // Quest ids must be unique across files, since player data and `requires` refer to them alone.
        val seen = mutableMapOf<String, String>()
        for (line in lines.values.toList()) for (quest in line.quests) {
            val other = seen.putIfAbsent(quest.id, line.id)
            if (other != null) {
                errors += "${line.id}.yml: quest id '${quest.id}' is also used in $other.yml; skipping ${line.id}.yml"
                lines.remove(line.id)
            }
        }
        val registry = QuestRegistry(lines.values.sortedWith(compareBy({ it.order }, { it.id })).associateByTo(linkedMapOf()) { it.id })
        for (quest in registry.quests.values) for (required in quest.requires) {
            if (required !in registry.quests) errors += "${quest.questlineId}.yml: quest '${quest.id}' requires unknown quest '$required'"
        }
        return Result(registry, errors)
    }

    private fun parseQuestline(id: String, yaml: ConfigurationSection, verbs: Map<String, String>, errors: MutableList<String>): Questline {
        val npcSection = yaml.getConfigurationSection("npc")
        val npc = NpcSpec(
            name = npcSection?.getString("name") ?: Text.pretty(id),
            fancyNpcs = npcSection?.getString("fancynpcs")?.takeIf { it.isNotBlank() },
            location = npcSection?.getString("location")?.takeIf { it.isNotBlank() },
        )
        val daily = yaml.getConfigurationSection("daily")?.let { d ->
            val zoneName = d.getString("timezone").orEmpty().trim()
            val zone = if (zoneName.isEmpty()) ZoneId.systemDefault() else runCatching { ZoneId.of(zoneName) }.getOrElse {
                errors += "daily.timezone: unknown time zone '$zoneName' (e.g. Europe/Amsterdam, UTC)"; ZoneId.systemDefault()
            }
            DailySpec(d.getInt("pick", 3).coerceAtLeast(1), zone)
        }
        val dailyRequires = yaml.getConfigurationSection("daily")?.let { stringList(it, "requires") }.orEmpty()
        val questsSection = yaml.getConfigurationSection("quests")
        if (questsSection == null || questsSection.getKeys(false).isEmpty()) {
            errors += "no 'quests:' section"
        }
        val quests = questsSection?.getKeys(false).orEmpty().mapIndexedNotNull { index, key ->
            val section = questsSection!!.getConfigurationSection(key)
            if (section == null) { errors += "quests.$key must be a section"; return@mapIndexedNotNull null }
            if (!ID.matches(key)) { errors += "quest id '$key' may only use a-z, 0-9, _ and -"; return@mapIndexedNotNull null }
            parseQuest(id, index, key, section, verbs, errors, daily != null, dailyRequires)
        }
        return Questline(
            id = id,
            order = yaml.getInt("order", 100),
            name = yaml.getString("name") ?: Text.pretty(id),
            icon = material(yaml.getString("icon"), "icon", errors) ?: Material.BOOK,
            description = stringList(yaml, "description"),
            npc = npc,
            dialogue = strings(yaml.getConfigurationSection("dialogue")),
            quests = quests,
            daily = daily,
        )
    }

    private fun parseQuest(
        line: String, index: Int, id: String, s: ConfigurationSection, verbs: Map<String, String>, errors: MutableList<String>,
        daily: Boolean = false, dailyRequires: List<String> = emptyList(),
    ): Quest {
        val where = "quests.$id"
        val objectivesSection = s.getConfigurationSection("objectives")
        if (objectivesSection == null || objectivesSection.getKeys(false).isEmpty()) errors += "$where has no objectives"
        val objectives = objectivesSection?.getKeys(false).orEmpty().mapNotNull { key ->
            val os = objectivesSection!!.getConfigurationSection(key)
            if (os == null) { errors += "$where.objectives.$key must be a section"; null }
            else parseObjective(key, os, "$where.objectives.$key", verbs, errors)
        }
        // Daily quests finish by themselves by default: they're started from the book, with no NPC to return to.
        val turnIn = s.getBoolean("turn-in", !daily)
        if (!turnIn && objectives.any { it.type == ObjectiveType.DELIVER }) {
            errors += "$where: 'deliver' objectives need turn-in: true (items are handed over at the NPC)"
        }
        return Quest(
            id = id,
            questlineId = line,
            index = index,
            name = s.getString("name") ?: Text.pretty(id),
            description = stringList(s, "description"),
            icon = material(s.getString("icon"), "$where.icon", errors) ?: objectives.firstOrNull()?.materials?.firstOrNull()?.takeIf { it.isItem } ?: Material.PAPER,
            objectives = objectives,
            rewards = parseRewards(s.getConfigurationSection("rewards"), "$where.rewards", errors),
            dialogue = strings(s.getConfigurationSection("dialogue")),
            turnIn = turnIn,
            repeatable = daily || s.getBoolean("repeatable", false),
            cooldownSeconds = s.getLong("cooldown-seconds", 0).coerceAtLeast(0),
            requires = (stringList(s, "requires") + dailyRequires).distinct(),
            permission = s.getString("permission")?.takeIf { it.isNotBlank() },
            broadcast = s.getBoolean("broadcast", false),
        )
    }

    private fun parseObjective(
        id: String, s: ConfigurationSection, where: String, verbs: Map<String, String>, errors: MutableList<String>,
    ): Objective? {
        val typeName = s.getString("type")
        val type = typeName?.let(ObjectiveType::of)
        if (type == null) {
            errors += "$where: unknown type '${typeName ?: ""}' (types: ${ObjectiveType.entries.joinToString(", ") { it.key }})"
            return null
        }
        val materials = buildSet {
            for (name in stringList(s, "blocks") + stringList(s, "items")) addAll(materials(name, where, errors))
        }
        val entities = stringList(s, "entities").mapNotNull { name ->
            val clean = name.substringAfter(':').uppercase()
            EntityType.entries.firstOrNull { it.name == clean }.also { if (it == null) errors += "$where: unknown entity '$name'" }
        }.toSet()
        val location = s.getConfigurationSection("location")?.let { loc ->
            QuestLocation(loc.getString("world")?.takeIf { it.isNotBlank() } ?: defaultWorld, loc.getDouble("x"), loc.getDouble("y"), loc.getDouble("z"))
        }
        val npc = s.getString("npc")
        val professions = stringList(s, "professions").mapNotNull { name ->
            val key = NamespacedKey.fromString(name.lowercase())
            val found = key?.let { RegistryAccess.registryAccess().getRegistry(RegistryKey.VILLAGER_PROFESSION).get(it) }
            if (found == null) { errors += "$where: unknown villager profession '$name'"; null } else key.asString()
        }.toSet()
        val biomes = stringList(s, "biomes").mapNotNull { name ->
            val key = NamespacedKey.fromString(name.lowercase())
            val found = key?.let { RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME).get(it) }
            if (found == null) { errors += "$where: unknown biome '$name'"; null } else key.asString()
        }.toSet()
        val tags = stringList(s, "tags").toSet()
        when (type) {
            ObjectiveType.VISIT, ObjectiveType.INTERACT -> if (location == null) errors += "$where: '${type.key}' needs a location"
            ObjectiveType.TALK -> if (npc.isNullOrBlank()) errors += "$where: 'talk' needs npc: (a questline id or FancyNpcs id/name)"
            ObjectiveType.BIOME -> if (biomes.isEmpty()) errors += "$where: 'biome' needs biomes: (e.g. [cherry_grove])"
            ObjectiveType.DELIVER, ObjectiveType.BREAK, ObjectiveType.PLACE, ObjectiveType.FISH, ObjectiveType.CRAFT,
            ObjectiveType.SMELT, ObjectiveType.PICKUP, ObjectiveType.CONSUME ->
                if (materials.isEmpty() && type == ObjectiveType.DELIVER) errors += "$where: 'deliver' needs items:"
            else -> Unit
        }
        val amount = s.getInt("amount", 1)
        if (amount < 1) errors += "$where: amount must be at least 1"
        val subject = when {
            materials.isNotEmpty() -> Text.pretty(materials.first().name)
            entities.isNotEmpty() -> Text.pretty(entities.first().name)
            tags.isNotEmpty() -> Text.pretty(tags.first().substringAfterLast('.'))
            stringList(s, "potions").isNotEmpty() -> Text.pretty(stringList(s, "potions").first()) + " Potion"
            biomes.isNotEmpty() -> Text.pretty(biomes.first())
            professions.isNotEmpty() -> "a " + Text.pretty(professions.first())
            npc != null -> Text.pretty(npc)
            else -> Text.pretty(id)
        }
        return Objective(
            id = id,
            type = type,
            amount = amount.coerceAtLeast(1),
            label = s.getString("label") ?: "${verbs[type.key] ?: Text.pretty(type.key)} $subject".trim(),
            materials = materials,
            entities = entities,
            tags = tags,
            potions = stringList(s, "potions").map { normalizePotion(it) }.toSet(),
            enchantments = stringList(s, "enchantments").map { it.substringAfter(':').lowercase() }.toSet(),
            fullyGrown = s.getBoolean("fully-grown", false),
            countPlaced = s.getBoolean("count-placed", false),
            location = location,
            radius = s.getDouble("radius", if (type == ObjectiveType.VISIT) 5.0 else 1.5),
            click = (s.getString("click") ?: "right").lowercase(),
            npc = npc,
            message = s.getString("message"),
            professions = professions,
            biomes = biomes,
            keep = type == ObjectiveType.DELIVER && s.getBoolean("keep", false),
        )
    }

    private fun parseRewards(s: ConfigurationSection?, where: String, errors: MutableList<String>): Rewards {
        if (s == null) return Rewards(emptyList(), 0, 0, emptyList(), emptyList())
        val items = s.getList("items").orEmpty().mapNotNull { entry -> parseItem(entry, "$where.items", errors) }
        return Rewards(
            items = items,
            xpLevels = s.getInt("xp-levels", 0),
            xpPoints = s.getInt("xp", 0),
            commands = stringList(s, "commands"),
            display = stringList(s, "display"),
        )
    }

    /** `"EMERALD 3"`, or `{ material: IRON_AXE, amount: 1, name: ..., lore: [...], enchantments: { efficiency: 2 } }`. */
    private fun parseItem(entry: Any?, where: String, errors: MutableList<String>): ItemReward? {
        when (entry) {
            is String -> {
                val parts = entry.trim().split(Regex("\\s+"))
                val material = material(parts[0], where, errors) ?: return null
                val amount = parts.getOrNull(1)?.toIntOrNull() ?: 1
                return ItemReward(material, amount.coerceAtLeast(1), null, emptyList(), emptyMap())
            }
            is Map<*, *> -> {
                val material = material(entry["material"]?.toString(), where, errors) ?: return null
                val enchantments = (entry["enchantments"] as? Map<*, *>).orEmpty().mapNotNull { (key, level) ->
                    val enchantment = enchantment(key.toString())
                    if (enchantment == null) { errors += "$where: unknown enchantment '$key'"; null }
                    else enchantment to (level?.toString()?.toIntOrNull() ?: 1)
                }.toMap()
                val potion = entry["potion"]?.toString()?.let { name ->
                    val key = NamespacedKey.fromString(name.lowercase())
                    (key?.let { RegistryAccess.registryAccess().getRegistry(RegistryKey.POTION).get(it) })
                        .also { if (it == null) errors += "$where: unknown potion '$name'" }
                }
                return ItemReward(
                    material = material,
                    amount = (entry["amount"]?.toString()?.toIntOrNull() ?: 1).coerceAtLeast(1),
                    name = entry["name"]?.toString(),
                    lore = (entry["lore"] as? List<*>).orEmpty().map { it.toString() },
                    enchantments = enchantments,
                    potion = potion,
                )
            }
            else -> { errors += "$where: '$entry' is not an item"; return null }
        }
    }

    private fun enchantment(name: String): Enchantment? {
        val key = NamespacedKey.fromString(name.lowercase()) ?: return null
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(key)
    }

    private fun material(name: String?, where: String, errors: MutableList<String>): Material? {
        if (name.isNullOrBlank()) return null
        return Material.matchMaterial(name).also { if (it == null) errors += "$where: unknown material '$name'" }
    }

    /** A material name, or a vanilla tag such as `#logs` (block tags first, then item tags). */
    private fun materials(name: String, where: String, errors: MutableList<String>): Set<Material> {
        if (name.startsWith("#")) {
            val key = NamespacedKey.fromString(name.removePrefix("#").lowercase())
            val tag = key?.let { Bukkit.getTag(Tag.REGISTRY_BLOCKS, it, Material::class.java) ?: Bukkit.getTag(Tag.REGISTRY_ITEMS, it, Material::class.java) }
            if (tag == null) { errors += "$where: unknown tag '$name'"; return emptySet() }
            return tag.values
        }
        return setOfNotNull(material(name, where, errors))
    }

    /** `STRONG_HEALING` and `long_healing` both become `healing`. */
    fun normalizePotion(name: String): String =
        name.substringAfter(':').lowercase().removePrefix("strong_").removePrefix("long_")

    private fun strings(s: ConfigurationSection?): Map<String, String> =
        s?.getKeys(false)?.mapNotNull { key -> s.getString(key)?.let { key to it } }?.toMap().orEmpty()

    /** A list, or a single string, as a list. */
    private fun stringList(s: ConfigurationSection, path: String): List<String> =
        if (s.isList(path)) s.getStringList(path) else listOfNotNull(s.getString(path)?.takeIf { it.isNotBlank() })
}
