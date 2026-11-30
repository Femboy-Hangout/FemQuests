package dev.femquests

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.SkullMeta

/**
 * `/quests`: the quest book. The main page is a framed 6-row menu with a header (the player's head and totals),
 * one row per difficulty tier (worked out from the questlines' `requires:`), and the tracked quest, help and
 * close at the bottom. Each questline opens a framed page showing its quests as a path. Clicking an active quest
 * tracks it. Replaces BetonQuest's journal book.
 */
class QuestBook(private val plugin: FemQuestsPlugin) {
    private val quests get() = plugin.quests
    private val messages get() = plugin.messages
    private val registry get() = plugin.registry

    // ------------------------------------------------------------------ main page

    fun open(player: Player) {
        val data = plugin.store.get(player.uniqueId)
        val lines = registry.questlines.values.filter { it.daily == null }
        val dailies = registry.questlines.values.filter { it.daily != null }
        val menu = Menu(6, messages.get("book.title"))
        frame(menu, 6)
        menu.set(4, header(player, data))

        val byTier = lines.groupBy { tierOf(it) }.toSortedMap()
        val fitsTiers = byTier.size in 1..4 && byTier.values.all { it.size <= 7 }
        if (lines.isEmpty() && dailies.isEmpty()) {
            menu.set(22, item(Material.BOOK, messages.get("book.empty"), emptyList()))
        } else if (fitsTiers) {
            for ((row, entry) in byTier.entries.withIndex()) {
                val (tier, tierLines) = entry
                val r = row + 1
                val label = tierPane(tier)
                menu.set(r * 9, label); menu.set(r * 9 + 8, label)
                for ((i, column) in columns(tierLines.size).withIndex()) {
                    val line = tierLines[i]
                    menu.set(r * 9 + column, questlineButton(player, data, line)) { p, _ -> click(p); openQuestline(p, line) }
                }
            }
        } else {
            // More tiers or questlines than the rows fit: fill the inner area in order.
            val inner = (1..4).flatMap { r -> (1..7).map { r * 9 + it } }
            for ((slot, line) in inner.zip(lines)) {
                menu.set(slot, questlineButton(player, data, line)) { p, _ -> click(p); openQuestline(p, line) }
            }
        }

        for ((slot, line) in DAILY_SLOTS.zip(dailies)) {
            menu.set(slot, dailyButton(player, data, line)) { p, _ -> click(p); openQuestline(p, line) }
        }
        trackedButton(player, data)?.let { (stack, line) -> menu.set(48, stack) { p, _ -> click(p); openQuestline(p, line) } }
        menu.set(49, item(Material.BARRIER, messages.get("book.close"), emptyList())) { p, _ -> click(p); p.closeInventory() }
        menu.set(50, item(Material.KNOWLEDGE_BOOK, messages.get("book.help"), messages.list("book.help-lore")))
        menu.open(player)
    }

    private fun header(player: Player, data: PlayerQuests): ItemStack {
        // Daily questlines are left out of the totals: they never finish for good.
        val lines = registry.questlines.values.filter { it.daily == null }
        val all = lines.flatMap { it.quests }
        val (questsDone, linesDone, active) = synchronized(data) {
            Triple(
                all.count { data.isDone(it.id) },
                lines.count { l -> l.quests.all { data.isDone(it.id) } },
                data.records.count { it.value.active && it.key in registry.quests },
            )
        }
        val tracked = synchronized(data) { data.tracked?.takeIf { data.isActive(it) } }?.let { registry.quests[it] }
        val lore = listOf(
            messages.get("book.header-quests", "done" to questsDone, "total" to all.size, "bar" to bar(questsDone, all.size)),
            messages.get("book.header-lines", "done" to linesDone, "total" to lines.size),
            messages.get("book.header-active", "count" to active),
            if (tracked != null) messages.get("book.header-tracked", "quest" to Text.parsed(tracked.name)) else messages.get("book.header-tracked-none"),
            Component.empty(),
            messages.get("book.header-hint"),
        )
        return item(Material.PLAYER_HEAD, messages.get("book.header", "player" to player.name), lore).also { stack ->
            stack.editMeta(SkullMeta::class.java) { it.owningPlayer = player }
        }
    }

    private fun questlineButton(player: Player, data: PlayerQuests, line: Questline): ItemStack {
        val done = synchronized(data) { line.quests.count { data.isDone(it.id) } }
        val finished = done == line.quests.size
        val current = quests.current(data, line)
        val lore = mutableListOf<Component>()
        line.description.forEach { lore += Text.item("<#a1a1aa>$it") }
        lore += Component.empty()
        lore += messages.get("book.questline-progress", "done" to done, "total" to line.quests.size, "bar" to bar(done, line.quests.size))
        if (finished) {
            lore += messages.get("book.questline-finished")
        } else if (current != null) {
            lore += Component.empty()
            lore += Text.parsed(current.name)
            lore += status(player, data, current)
            if (data.isActive(current.id)) lore += objectiveLines(player, data, current)
        }
        lore += Component.empty()
        lore += npcLine(line)
        lore += messages.get("book.click-open")
        val glow = current != null && data.isActive(current.id)
        return item(line.icon, Text.parsed(line.name), lore, glow)
    }

    /** A daily questline's button: today's progress, the time to the reset, and the quest it would start next. */
    private fun dailyButton(player: Player, data: PlayerQuests, line: Questline): ItemStack {
        val spec = line.daily!!
        val total = line.todays().size
        val done = quests.doneToday(data, line)
        val current = quests.current(data, line)
        val lore = mutableListOf<Component>()
        line.description.forEach { lore += Text.item("<#a1a1aa>$it") }
        lore += Component.empty()
        lore += messages.get("book.daily-progress", "done" to done, "total" to total, "bar" to bar(done, total))
        if (done >= total) lore += messages.get("book.daily-finished")
        else if (current != null) {
            lore += Component.empty()
            lore += Text.parsed(current.name)
            lore += status(player, data, current)
            if (data.isActive(current.id)) lore += objectiveLines(player, data, current)
        }
        lore += Component.empty()
        lore += messages.get("book.daily-reset", "time" to Text.duration(spec.secondsToReset()))
        lore += messages.get("book.click-open")
        val glow = current != null && data.isActive(current.id)
        return item(line.icon, Text.parsed(line.name), lore, glow)
    }

    private fun trackedButton(player: Player, data: PlayerQuests): Pair<ItemStack, Questline>? {
        val quest = synchronized(data) { data.tracked?.takeIf { data.isActive(it) } }?.let { registry.quests[it] } ?: return null
        val lore = mutableListOf<Component>()
        lore += objectiveLines(player, data, quest)
        lore += Component.empty()
        lore += messages.get("book.click-open")
        return item(Material.COMPASS, messages.get("book.tracked", "quest" to Text.parsed(quest.name)), lore, glow = true) to registry.questline(quest)
    }

    // ------------------------------------------------------------------ questline page

    fun openQuestline(player: Player, line: Questline) {
        val data = plugin.store.get(player.uniqueId)
        val menu = Menu(5, messages.get("book.questline-title", "questline" to Text.parsed(line.name)))
        frame(menu, 5)
        val daily = line.daily
        val headerLore = mutableListOf<Component>()
        line.description.forEach { headerLore += Text.item("<#a1a1aa>$it") }
        if (daily != null) {
            val total = line.todays().size
            val done = quests.doneToday(data, line)
            headerLore += messages.get("book.daily-progress", "done" to done, "total" to total, "bar" to bar(done, total))
            headerLore += messages.get("book.daily-reset", "time" to Text.duration(daily.secondsToReset()))
            headerLore += Component.empty()
            headerLore += messages.get("book.daily-hint")
            headerLore += messages.get("book.daily-hint-2")
        } else {
            val done = synchronized(data) { line.quests.count { data.isDone(it.id) } }
            headerLore += messages.get("book.questline-progress", "done" to done, "total" to line.quests.size, "bar" to bar(done, line.quests.size))
            headerLore += npcLine(line)
        }
        menu.set(4, item(line.icon, Text.parsed(line.name), headerLore))

        val path = quests.shown(data, line)
        if (path.size <= 7) {
            val cols = columns(path.size)
            for ((i, quest) in path.withIndex()) {
                val slot = 18 + cols[i]
                menu.set(slot, questButton(player, data, quest)) { p, _ -> clickQuest(p, data, line, quest) }
                // Connectors between spaced quests: green once the quest before is done. Daily quests are no path.
                if (i > 0 && daily == null) for (gap in (18 + cols[i - 1] + 1) until slot) {
                    menu.set(gap, pane(if (data.isDone(path[i - 1].id)) Material.LIME_STAINED_GLASS_PANE else Material.GRAY_STAINED_GLASS_PANE))
                }
            }
        } else {
            val inner = (1..3).flatMap { r -> (1..7).map { r * 9 + it } }
            for ((slot, quest) in inner.zip(path)) menu.set(slot, questButton(player, data, quest)) { p, _ -> clickQuest(p, data, line, quest) }
        }
        menu.set(39, item(Material.ARROW, messages.get("book.back"), emptyList())) { p, _ -> click(p); open(p) }
        menu.set(41, item(Material.BARRIER, messages.get("book.close"), emptyList())) { p, _ -> click(p); p.closeInventory() }
        menu.open(player)
    }

    /** Starts an available daily quest, or tracks/untracks an active quest. */
    private fun clickQuest(player: Player, data: PlayerQuests, line: Questline, quest: Quest) {
        if (line.daily != null && quests.state(player, data, quest) == QuestState.Available) {
            click(player)
            quests.start(player, quest)
            openQuestline(player, line)
            return
        }
        toggleTrack(player, data, line, quest)
    }

    private fun toggleTrack(player: Player, data: PlayerQuests, line: Questline, quest: Quest) {
        if (!data.isActive(quest.id)) return
        click(player)
        val tracked = synchronized(data) { data.tracked } == quest.id
        quests.track(player, if (tracked) null else quest)
        player.sendMessage(messages.get(if (tracked) "tracking.stopped" else "tracking.started", "quest" to Text.parsed(quest.name)))
        openQuestline(player, line)
    }

    private fun questButton(player: Player, data: PlayerQuests, quest: Quest): ItemStack {
        val state = quests.state(player, data, quest)
        val locked = state is QuestState.Locked
        val lore = mutableListOf(status(player, data, quest))
        if (!locked) {
            quest.description.forEach { lore += Text.item("<#a1a1aa>$it") }
            lore += Component.empty()
            lore += messages.get("book.objectives")
            lore += objectiveLines(player, data, quest)
            val rewards = quest.rewards.describe()
            if (rewards.isNotEmpty()) {
                lore += Component.empty()
                lore += messages.get("book.rewards")
                rewards.forEach { lore += messages.get("book.reward-line", "reward" to Text.parsed(it)) }
            }
        }
        val tracked = data.isActive(quest.id) && synchronized(data) { data.tracked } == quest.id
        if (data.isActive(quest.id)) {
            lore += Component.empty()
            lore += messages.get(if (tracked) "book.click-untrack" else "book.click-track")
        } else if (state == QuestState.Available && registry.questline(quest).daily != null) {
            lore += Component.empty()
            lore += messages.get("book.click-start")
        }
        val icon = if (locked) Material.GRAY_DYE else quest.icon
        val name = if (locked) Text.parsed(Text.plain(quest.name)).color(TextColor.color(0x71717a)) else Text.parsed(quest.name)
        return item(icon, name, lore, glow = state == QuestState.Ready || tracked)
    }

    // ------------------------------------------------------------------ pieces

    private fun status(player: Player, data: PlayerQuests, quest: Quest): Component = when (val state = quests.state(player, data, quest)) {
        QuestState.Active -> messages.get("book.status-active")
        QuestState.Ready -> messages.get("book.status-ready")
        QuestState.Available -> messages.get("book.status-available")
        is QuestState.Locked -> messages.get("book.status-locked", "requirement" to state.requirement)
        is QuestState.Cooldown -> messages.get(if (registry.questline(quest).daily != null) "book.status-daily-done" else "book.status-cooldown",
            "time" to Text.duration(state.secondsLeft))
        QuestState.Done -> {
            val count = synchronized(data) { data.records[quest.id]?.completions ?: 1 }
            if (quest.repeatable) messages.get("book.status-done-repeatable", "count" to count) else messages.get("book.status-done")
        }
    }

    private fun objectiveLines(player: Player, data: PlayerQuests, quest: Quest): List<Component> {
        val active = data.isActive(quest.id)
        return quest.objectives.map { o ->
            val progress = if (active) quests.shownProgress(player, data, quest, o) else if (data.isDone(quest.id)) o.amount else 0
            messages.get(if (progress >= o.amount) "book.objective-done" else "book.objective",
                "objective" to Text.parsed(o.label), "progress" to progress, "amount" to o.amount, "bar" to bar(progress, o.amount))
        }
    }

    private fun npcLine(line: Questline): Component {
        val location = plugin.npcs.locationText(line)
        return if (location != null) messages.get("book.npc-location", "npc" to Text.parsed(line.npc.name), "location" to location)
        else messages.get("book.npc", "npc" to Text.parsed(line.npc.name))
    }

    /** `▰▰▰▱▱▱▱▱` in pink (green when full). */
    private fun bar(done: Int, total: Int): Component {
        val segments = 8
        val filled = if (total <= 0) segments else (done.toDouble() / total * segments).toInt().coerceIn(0, segments)
        val full = total > 0 && done >= total
        return Component.text("▰".repeat(filled), if (full) Msg.SUCCESS_COLOR else Msg.PINK_COLOR)
            .append(Component.text("▱".repeat(segments - filled), TextColor.color(0x52525b)))
    }

    /** Where n items go in a row of 7 inner columns (1-7): spaced out when they fit, centred otherwise. */
    private fun columns(n: Int): List<Int> = when (n) {
        1 -> listOf(4)
        2 -> listOf(3, 5)
        3 -> listOf(2, 4, 6)
        4 -> listOf(1, 3, 5, 7)
        else -> (0 until n).map { 1 + (7 - n) / 2 + it }
    }

    /**
     * A questline's difficulty tier: 1 if its first quest needs nothing from other questlines, else one more than
     * the highest tier it needs a quest from.
     */
    private fun tierOf(line: Questline, seen: Set<String> = emptySet()): Int {
        if (line.id in seen) return 1
        val needs = line.quests.firstOrNull()?.requires.orEmpty().mapNotNull { registry.quests[it] }.map { registry.questline(it) }
            .filter { it.id != line.id }
        return if (needs.isEmpty()) 1 else 1 + needs.maxOf { tierOf(it, seen + line.id) }
    }

    private fun tierPane(tier: Int): ItemStack {
        val (material, color) = TIERS.getOrElse(tier - 1) { TIERS.last() }
        val names = messages.list("book.tier-names")
        val name = names.getOrNull(tier - 1)?.let { Text.plain(it) } ?: names.lastOrNull()?.let { Text.plain(it) } ?: ""
        return item(material, messages.get("book.tier", "tier" to tier, "name" to name).colorIfAbsent(color), messages.list("book.tier-lore"))
    }

    /** Gray glass border with pink corners. */
    private fun frame(menu: Menu, rows: Int) {
        val size = rows * 9
        for (slot in 0 until size) {
            val r = slot / 9; val c = slot % 9
            if (r == 0 || r == rows - 1 || c == 0 || c == 8) menu.set(slot, pane(Material.GRAY_STAINED_GLASS_PANE))
        }
        for (corner in listOf(0, 8, size - 9, size - 1)) menu.set(corner, pane(Material.PINK_STAINED_GLASS_PANE))
    }

    private fun pane(material: Material): ItemStack = ItemStack(material).also { item ->
        item.editMeta { it.isHideTooltip = true }
    }

    private fun click(player: Player) = quests.play(player, "book-click")

    private fun item(material: Material, name: Component, lore: List<Component>, glow: Boolean = false): ItemStack =
        ItemStack(if (material.isItem && !material.isAir) material else Material.PAPER).also { item ->
            item.editMeta { meta ->
                meta.displayName(name.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE))
                if (lore.isNotEmpty()) meta.lore(lore.map { it.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE) })
                meta.addItemFlags(*ItemFlag.entries.toTypedArray())
                if (glow) meta.setEnchantmentGlintOverride(true)
            }
        }

    private companion object {
        /** Bottom row of the main page, left and right of the tracked/close/help buttons. */
        val DAILY_SLOTS = listOf(46, 52)
        val TIERS = listOf(
            Material.LIME_STAINED_GLASS_PANE to TextColor.color(0x7ee8a2),
            Material.YELLOW_STAINED_GLASS_PANE to TextColor.color(0xfde047),
            Material.ORANGE_STAINED_GLASS_PANE to TextColor.color(0xfb923c),
            Material.RED_STAINED_GLASS_PANE to TextColor.color(0xff6b81),
            Material.PURPLE_STAINED_GLASS_PANE to TextColor.color(0xc084fc),
        )
    }
}
