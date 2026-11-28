package dev.femquests

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

/**
 * `/quests`: a chest menu with one button per questline the player has seen (or can start), and a page per
 * questline listing its quests with status, objectives and rewards. Clicking an active quest tracks it in the
 * (placeholders, highlighted in the book). Replaces BetonQuest's journal book.
 */
class QuestBook(private val plugin: FemQuestsPlugin) {
    private val quests get() = plugin.quests
    private val messages get() = plugin.messages

    fun open(player: Player) {
        val data = plugin.store.get(player.uniqueId)
        val lines = plugin.registry.questlines.values.toList()
        val rows = ((lines.size + 8) / 9 + 1).coerceIn(2, 6)
        val menu = Menu(rows, Text.plain(messages.raw("book.title")))
        if (lines.isEmpty()) {
            menu.set(4, item(Material.BARRIER, Text.parse(messages.raw("book.empty")), emptyList()))
        }
        for ((slot, line) in lines.take((rows - 1) * 9).withIndex()) {
            menu.set(slot, questlineButton(player, data, line)) { p, _ -> openQuestline(p, line) }
        }
        menu.set(rows * 9 - 5, item(Material.BARRIER, messages.get("book.close").color(NamedTextColor.RED), emptyList())) { p, _ -> p.closeInventory() }
        menu.open(player)
    }

    private fun questlineButton(player: Player, data: PlayerQuests, line: Questline): ItemStack {
        val done = synchronized(data) { line.quests.count { data.isDone(it.id) } }
        val lore = mutableListOf<Component>()
        line.description.forEach { lore += Text.item("<gray>$it") }
        lore += messages.get("book.questline-progress", "done" to done, "total" to line.quests.size)
        val current = quests.current(data, line)
        if (current != null) {
            lore += Component.empty()
            lore += Text.parsed(current.name)
            lore += status(player, data, current)
            if (data.isActive(current.id)) lore += objectiveLines(player, data, current)
        }
        lore += Component.empty()
        lore += npcLine(line)
        return item(line.icon, Text.parsed(line.name), lore)
    }

    fun openQuestline(player: Player, line: Questline) {
        val data = plugin.store.get(player.uniqueId)
        val rows = ((line.quests.size + 8) / 9 + 1).coerceIn(2, 6)
        val menu = Menu(rows, Text.plain(messages.get("book.questline-title", "questline" to Text.parsed(line.name))))
        for ((slot, quest) in line.quests.take((rows - 1) * 9).withIndex()) {
            val active = data.isActive(quest.id)
            menu.set(slot, questButton(player, data, quest)) { p, _ ->
                if (!active) return@set
                val tracked = synchronized(data) { data.tracked } == quest.id
                quests.track(p, if (tracked) null else quest)
                p.sendMessage(messages.get(if (tracked) "tracking.stopped" else "tracking.started", "quest" to Text.parsed(quest.name)))
                openQuestline(p, line)
            }
        }
        menu.set((rows - 1) * 9, Menu.back(Text.plain(messages.raw("book.back")))) { p, _ -> open(p) }
        menu.open(player)
    }

    private fun questButton(player: Player, data: PlayerQuests, quest: Quest): ItemStack {
        val state = quests.state(player, data, quest)
        val lore = mutableListOf(status(player, data, quest))
        val locked = state is QuestState.Locked
        if (!locked) {
            quest.description.forEach { lore += Text.item("<gray>$it") }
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
        if (data.isActive(quest.id)) {
            val tracked = synchronized(data) { data.tracked } == quest.id
            lore += Component.empty()
            lore += messages.get(if (tracked) "book.click-untrack" else "book.click-track")
        }
        val icon = if (locked) Material.GRAY_DYE else quest.icon
        return item(icon, Text.parsed(quest.name), lore).also { stack ->
            if (state == QuestState.Ready || (data.isActive(quest.id) && synchronized(data) { data.tracked } == quest.id)) {
                stack.editMeta { it.setEnchantmentGlintOverride(true) }
            }
        }
    }

    private fun status(player: Player, data: PlayerQuests, quest: Quest): Component = when (val state = quests.state(player, data, quest)) {
        QuestState.Active -> messages.get("book.status-active")
        QuestState.Ready -> messages.get("book.status-ready")
        QuestState.Available -> messages.get("book.status-available")
        is QuestState.Locked -> messages.get("book.status-locked", "requirement" to state.requirement)
        is QuestState.Cooldown -> messages.get("book.status-cooldown", "time" to Text.duration(state.secondsLeft))
        QuestState.Done -> {
            val count = synchronized(data) { data.records[quest.id]?.completions ?: 1 }
            if (quest.repeatable) messages.get("book.status-done-repeatable", "count" to count) else messages.get("book.status-done")
        }
    }

    private fun objectiveLines(player: Player, data: PlayerQuests, quest: Quest): List<Component> {
        val active = data.isActive(quest.id)
        return quest.objectives.map { o ->
            val progress = if (active) quests.shownProgress(player, data, quest, o) else if (data.isDone(quest.id)) o.amount else 0
            messages.get(if (progress >= o.amount) "conversation.objective-done" else "conversation.objective",
                "objective" to Text.parsed(o.label), "progress" to progress, "amount" to o.amount)
        }
    }

    private fun npcLine(line: Questline): Component {
        val location = plugin.npcs.locationText(line)
        return if (location != null) messages.get("book.npc-location", "npc" to Text.parsed(line.npc.name), "location" to location)
        else messages.get("book.npc", "npc" to Text.parsed(line.npc.name))
    }

    private fun item(material: Material, name: Component, lore: List<Component>): ItemStack =
        ItemStack(if (material.isItem && !material.isAir) material else Material.PAPER).also { item ->
            item.editMeta { meta ->
                meta.displayName(name.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE))
                if (lore.isNotEmpty()) meta.lore(lore.map { it.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE) })
                meta.addItemFlags(*ItemFlag.entries.toTypedArray())
            }
        }
}
