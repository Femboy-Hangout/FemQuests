package dev.femquests

import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Where a player stands with one quest. */
sealed interface QuestState {
    data object Active : QuestState
    /** Active, and every objective except hand-ins is done. */
    data object Ready : QuestState
    data object Done : QuestState
    data object Available : QuestState
    /** [requirement] is a short text such as the name of the quest still needed. */
    data class Locked(val requirement: Component) : QuestState
    data class Cooldown(val secondsLeft: Long) : QuestState
}

/**
 * The quest rules: starting, progressing, finishing and abandoning quests, rewards, and the progress boss bar.
 * Listeners call [progress] from whatever region thread their event runs on; everything that touches a player's
 * inventory or world runs on that player's own scheduler.
 */
class QuestService(private val plugin: FemQuestsPlugin) {
    private val registry get() = plugin.registry
    private val settings get() = plugin.settings
    private val messages get() = plugin.messages
    private val store get() = plugin.store

    // ------------------------------------------------------------------ state

    fun objectivesDone(data: PlayerQuests, quest: Quest): Boolean = synchronized(data) {
        quest.objectives.all { it.type == ObjectiveType.DELIVER || data.progress(quest.id, it.id) >= it.amount }
    }

    fun state(player: Player?, data: PlayerQuests, quest: Quest): QuestState = synchronized(data) {
        val record = data.records[quest.id]
        if (record?.active == true) return if (objectivesDone(data, quest)) QuestState.Ready else QuestState.Active
        val line = registry.questlines[quest.questlineId]
        val daily = line?.daily
        if (line != null && daily != null) {
            // Daily: once per day, only while it's one of today's quests; everything comes back at midnight.
            if (record != null && record.completions > 0 && record.lastCompleted >= daily.startOfToday()) return QuestState.Cooldown(daily.secondsToReset())
            missingRequirement(player, data, quest)?.let { return QuestState.Locked(it) }
            if (quest !in line.todays()) return QuestState.Locked(messages.get("daily.not-today"))
            return QuestState.Available
        }
        if (record != null && record.completions > 0) {
            if (!quest.repeatable) return QuestState.Done
            val left = (record.lastCompleted + quest.cooldownSeconds * 1000 - System.currentTimeMillis()) / 1000
            if (left > 0) return QuestState.Cooldown(left)
        }
        missingRequirement(player, data, quest)?.let { return QuestState.Locked(it) }
        return QuestState.Available
    }

    /** What still blocks [quest] (earlier quest, `requires`, permission), or null if nothing. */
    private fun missingRequirement(player: Player?, data: PlayerQuests, quest: Quest): Component? {
        val line = registry.questlines[quest.questlineId] ?: return null
        val previous = if (line.daily != null) null else line.quests.getOrNull(quest.index - 1)
        if (previous != null && !data.isDone(previous.id)) return Text.parsed(previous.name)
        for (required in quest.requires) {
            if (data.isDone(required)) continue
            val other = registry.quests[required] ?: return Component.text(required)
            return messages.get("conversation.requirement", "quest" to Text.parsed(other.name),
                "npc" to Text.parsed(registry.questline(other).npc.name))
        }
        if (quest.permission != null && player != null && !player.hasPermission(quest.permission)) return messages.get("conversation.requirement-permission")
        return null
    }

    /**
     * The quest a questline's NPC talks about: the active one, else the first one never finished, else the first
     * repeatable one. Null when everything is done for good.
     */
    fun current(data: PlayerQuests, line: Questline): Quest? = synchronized(data) {
        if (line.daily != null) {
            val today = line.todays()
            return line.quests.firstOrNull { data.isActive(it.id) }
                ?: today.firstOrNull { state(null, data, it) == QuestState.Available }
                ?: today.firstOrNull()
        }
        line.quests.firstOrNull { data.isActive(it.id) }
            ?: line.quests.firstOrNull { !data.isDone(it.id) }
            ?: line.quests.filter { it.repeatable }.minByOrNull { data.records[it.id]?.lastCompleted ?: 0 }
    }

    /** How many matching items the player carries for a deliver objective. Player thread. */
    fun carried(player: Player, objective: Objective): Int =
        player.inventory.storageContents.filterNotNull().filter { deliverable(it, objective) }.sumOf { it.amount }

    private fun deliverable(item: ItemStack, objective: Objective): Boolean {
        if (item.isEmpty || !objective.matchesMaterial(item.type)) return false
        if (!settings.plainDeliveries) return true
        val meta = item.itemMeta ?: return true
        return !meta.hasCustomName() && !meta.hasItemModel() && meta.persistentDataContainer.isEmpty
    }

    /** Progress of one objective as shown to the player (deliveries count what's in the inventory). */
    fun shownProgress(player: Player, data: PlayerQuests, quest: Quest, objective: Objective): Int =
        if (objective.type == ObjectiveType.DELIVER) carried(player, objective).coerceAtMost(objective.amount)
        else synchronized(data) { data.progress(quest.id, objective.id) }.coerceAtMost(objective.amount)

    /** The quests a questline's book page shows: today's for a daily questline (plus any still active), else all. */
    fun shown(data: PlayerQuests, line: Questline): List<Quest> {
        if (line.daily == null) return line.quests
        val today = line.todays()
        return today + synchronized(data) { line.quests.filter { it !in today && data.isActive(it.id) } }
    }

    /** A daily questline's quests finished today. */
    fun doneToday(data: PlayerQuests, line: Questline): Int {
        val since = line.daily?.startOfToday() ?: return 0
        return synchronized(data) { line.todays().count { (data.records[it.id]?.lastCompleted ?: 0) >= since } }
    }

    // ------------------------------------------------------------------ actions (player thread)

    fun start(player: Player, quest: Quest) {
        val data = store.get(player.uniqueId)
        synchronized(data) {
            val record = data.record(quest.id)
            record.active = true
            record.progress.clear()
            record.started = System.currentTimeMillis()
            if (settings.autoTrack || data.tracked == null) data.tracked = quest.id
            data.dirty = true
        }
        player.sendMessage(messages.get("notify.started", "quest" to Text.parsed(quest.name)))
        play(player, "accept")
        refreshBar(player)
        // Objectives that may already be satisfied (talking to this NPC, standing in place) are checked right away.
        checkVisits(player)
    }

    fun abandon(player: Player, quest: Quest) {
        val data = store.get(player.uniqueId)
        synchronized(data) {
            val record = data.records[quest.id] ?: return
            if (!record.active) return
            record.active = false
            record.progress.clear()
            if (record.completions == 0) data.records.remove(quest.id)
            if (data.tracked == quest.id) data.tracked = null
            data.dirty = true
        }
        player.sendMessage(messages.get("notify.abandoned", "quest" to Text.parsed(quest.name)))
        play(player, "abandon")
        refreshBar(player)
    }

    /** True when the quest could be finished now (objectives done and the items to hand in are carried). */
    fun canFinish(player: Player, data: PlayerQuests, quest: Quest): Boolean =
        data.isActive(quest.id) && objectivesDone(data, quest) &&
            quest.objectives.filter { it.type == ObjectiveType.DELIVER }.all { carried(player, it) >= it.amount }

    /** Takes hand-ins, gives rewards and marks the quest done. Returns false if it couldn't finish. */
    fun complete(player: Player, quest: Quest): Boolean {
        val data = store.get(player.uniqueId)
        if (!canFinish(player, data, quest)) return false
        // Quests of other NPCs that are waiting on this one, to announce the ones it unlocks.
        val waiting = registry.quests.values.filter { quest.id in it.requires && it.questlineId != quest.questlineId && state(player, data, it) is QuestState.Locked }
        for (objective in quest.objectives.filter { it.type == ObjectiveType.DELIVER && !it.keep }) take(player, objective)
        synchronized(data) {
            val record = data.record(quest.id)
            if (!record.active) return false
            record.active = false
            record.progress.clear()
            record.completions++
            record.lastCompleted = System.currentTimeMillis()
            if (data.tracked == quest.id) data.tracked = null
            data.dirty = true
        }
        giveRewards(player, quest)
        player.sendMessage(messages.get("notify.completed", "quest" to Text.parsed(quest.name)))
        val rewards = quest.rewards.describe()
        if (rewards.isNotEmpty()) player.sendMessage(messages.get("notify.rewards", "rewards" to Text.parsed(rewards.joinToString("<gray>, </gray>"))))
        play(player, "complete")
        if (quest.broadcast) {
            val line = messages.get("notify.broadcast", "player" to player.name, "quest" to Text.parsed(quest.name))
            Bukkit.getServer().sendMessage(line)
        }
        announceUnlocks(player, data, waiting)
        refreshBar(player)
        return true
    }

    /** Tells the player about each of [waiting] that is now available, with who to talk to and where. */
    private fun announceUnlocks(player: Player, data: PlayerQuests, waiting: List<Quest>) {
        // One line per questline: a daily questline unlocks several quests at once.
        val unlocked = waiting.filter { state(player, data, it) == QuestState.Available }.distinctBy { it.questlineId }
        if (unlocked.isEmpty()) return
        for (next in unlocked) {
            val line = registry.questline(next)
            if (line.daily != null) { player.sendMessage(messages.get("notify.unlocked-daily", "questline" to Text.parsed(line.name))); continue }
            val location = plugin.npcs.locationText(line)?.let { messages.get("notify.ready-location", "location" to it) } ?: Component.empty()
            player.sendMessage(messages.get("notify.unlocked", "quest" to Text.parsed(next.name), "questline" to Text.parsed(line.name),
                "npc" to Text.parsed(line.npc.name), "location" to location))
        }
        // After the completion sound, so both are heard.
        player.scheduler.runDelayed(plugin, { play(player, "unlock") }, null, 20L)
    }

    private fun take(player: Player, objective: Objective) {
        var left = objective.amount
        val contents = player.inventory.storageContents
        for ((slot, item) in contents.withIndex()) {
            if (left <= 0) break
            if (item == null || !deliverable(item, objective)) continue
            val used = minOf(left, item.amount)
            left -= used
            if (used >= item.amount) player.inventory.setItem(slot, null) else item.amount -= used
        }
    }

    private fun giveRewards(player: Player, quest: Quest) {
        val rewards = quest.rewards
        if (rewards.xpLevels > 0) player.giveExpLevels(rewards.xpLevels)
        if (rewards.xpPoints > 0) player.giveExp(rewards.xpPoints)
        var dropped = false
        for (reward in rewards.items) {
            val leftovers = player.inventory.addItem(reward.create())
            for (item in leftovers.values) {
                dropped = true
                // Marked as the player's own drop, so it never counts for pickup objectives.
                player.world.dropItem(player.location, item) { it.thrower = player.uniqueId; it.owner = player.uniqueId }
            }
        }
        if (dropped) player.sendMessage(messages.get("notify.inventory-full"))
        if (rewards.commands.isNotEmpty()) {
            val name = player.name
            val uuid = player.uniqueId.toString()
            Bukkit.getGlobalRegionScheduler().execute(plugin) {
                for (command in rewards.commands) {
                    val line = command.replace("<player>", name).replace("%player%", name).replace("<uuid>", uuid).removePrefix("/")
                    runCatching { Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line) }
                        .onFailure { plugin.logger.warning("Reward command for ${quest.id} failed ('$line'): ${it.message}") }
                }
            }
        }
    }

    // ------------------------------------------------------------------ progress (any thread)

    private class Hit(val quest: Quest, val objective: Objective, val before: Int, val after: Int, val readyNow: Boolean)

    /**
     * Adds [amount] to every active objective of [type] that [matches]. Safe from any thread; the feedback and
     * any automatic completion run on the player's scheduler.
     */
    fun progress(player: Player, type: ObjectiveType, amount: Int = 1, matches: (Objective) -> Boolean) {
        if (amount <= 0) return
        if (settings.ignoreCreative && type.countsItems && player.gameMode == GameMode.CREATIVE) return
        val data = store.cached(player.uniqueId) ?: return
        val quests = registry.quests
        val hits = mutableListOf<Hit>()
        synchronized(data) {
            for ((id, record) in data.records) {
                if (!record.active) continue
                val quest = quests[id] ?: continue
                for (objective in quest.objectives) {
                    if (objective.type != type || !matches(objective)) continue
                    val before = record.progress[objective.id] ?: 0
                    if (before >= objective.amount) continue
                    val after = (before + amount).coerceAtMost(objective.amount)
                    record.progress[objective.id] = after
                    data.dirty = true
                    hits += Hit(quest, objective, before, after, false)
                }
            }
            if (hits.isEmpty()) return
            // A quest becomes ready when this progress finished its last open objective (flagged on its last hit).
            for (quest in hits.map { it.quest }.distinct()) {
                val finishedOne = hits.any { it.quest == quest && it.after >= it.objective.amount }
                if (!finishedOne || !objectivesDone(data, quest)) continue
                val i = hits.indexOfLast { it.quest == quest }
                hits[i] = Hit(hits[i].quest, hits[i].objective, hits[i].before, hits[i].after, true)
            }
        }
        player.scheduler.run(plugin, { feedback(player, data, hits) }, null)
    }

    private fun feedback(player: Player, data: PlayerQuests, hits: List<Hit>) {
        for (hit in hits) {
            val quest = Text.parsed(hit.quest.name)
            if (settings.actionBar) player.sendActionBar(messages.get("progress.action-bar",
                "quest" to quest, "objective" to Text.parsed(hit.objective.label), "progress" to hit.after, "amount" to hit.objective.amount))
            if (hit.after >= hit.objective.amount) {
                if (hit.objective.message != null) player.sendMessage(Text.parse(hit.objective.message))
                else if (hit.quest.objectives.size > 1) player.sendMessage(messages.get("notify.objective-done",
                    "objective" to Text.parsed(hit.objective.label), "quest" to quest))
                if (!hit.readyNow) play(player, "objective-done")
            }
            if (hit.readyNow) {
                if (!hit.quest.turnIn) { complete(player, hit.quest); continue }
                val line = registry.questline(hit.quest)
                val location = plugin.npcs.locationText(line)?.let { messages.get("notify.ready-location", "location" to it) } ?: Component.empty()
                player.sendMessage(messages.get("notify.ready", "quest" to quest, "npc" to Text.parsed(line.npc.name), "location" to location))
                play(player, "ready")
            }
            showBar(player, data, hit.quest, hit.objective, hit.after)
        }
    }

    /** Visit objectives the player already stands at (after accepting, or moving one block). */
    fun checkVisits(player: Player) {
        val types = registry.usesType
        val location = player.location
        if (ObjectiveType.VISIT in types) progress(player, ObjectiveType.VISIT) { it.location?.isNear(location, it.radius) == true }
        if (ObjectiveType.BIOME in types) {
            val biome = location.block.biome.key().asString()
            progress(player, ObjectiveType.BIOME) { biome in it.biomes }
        }
    }

    private val ObjectiveType.countsItems get() = this !in setOf(ObjectiveType.TALK, ObjectiveType.VISIT, ObjectiveType.BIOME, ObjectiveType.INTERACT, ObjectiveType.DELIVER)

    fun play(player: Player, sound: String) {
        settings.sound(sound)?.let { player.playSound(it, net.kyori.adventure.sound.Sound.Emitter.self()) }
    }

    // ------------------------------------------------------------------ boss bar

    private class Bar(val bar: BossBar) {
        @Volatile var quest: String? = null
        @Volatile var hideAt: Long = 0
        @Volatile var shown = false
    }

    private val bars = ConcurrentHashMap<UUID, Bar>()

    /** Sets the tracked quest (placeholders, the quest book, and the "return to the NPC" bar). */
    fun track(player: Player, quest: Quest?) {
        val data = store.get(player.uniqueId)
        synchronized(data) { data.tracked = quest?.id; data.dirty = true }
        refreshBar(player)
    }

    /**
     * The tracked quest if every objective is done and it waits to be turned in, else null. Quests that are only
     * hand-ins are left out: they'd count as done the moment they start.
     */
    private fun trackedReady(data: PlayerQuests): Quest? {
        val quest = synchronized(data) { data.tracked?.takeIf { data.isActive(it) } }?.let { registry.quests[it] } ?: return null
        return quest.takeIf { q -> q.turnIn && q.objectives.any { it.type != ObjectiveType.DELIVER } && objectivesDone(data, q) }
    }

    /**
     * Puts the bar in its resting state: the tracked quest's "complete, return to <npc>" bar if it's ready to
     * turn in, otherwise nothing. A progress flash that's still running is left alone (it calls this when it
     * ends). Called on join, track, start, abandon, finish and reset. Player thread.
     */
    fun refreshBar(player: Player) {
        val data = store.cached(player.uniqueId) ?: return
        val bar = bars[player.uniqueId]
        val flashing = bar != null && bar.shown && System.currentTimeMillis() < bar.hideAt &&
            bar.quest?.let { data.isActive(it) } == true
        if (flashing) return
        val ready = trackedReady(data)
        if (ready != null) showReady(player, ready) else if (bar != null) hide(player, bar)
    }

    private fun bar(player: Player) = bars.computeIfAbsent(player.uniqueId) {
        Bar(BossBar.bossBar(Component.empty(), 0f, BossBar.Color.PINK, BossBar.Overlay.PROGRESS))
    }

    /** The tracked quest is done: green, full, and stays until it's turned in or no longer tracked. */
    private fun showReady(player: Player, quest: Quest) {
        val bar = bar(player)
        val line = registry.questline(quest)
        val npc = line.npc
        val location = plugin.npcs.locationText(line)?.let { messages.get("notify.ready-location", "location" to it) } ?: Component.empty()
        bar.bar.name(messages.get("progress.boss-bar-ready", "quest" to Text.parsed(quest.name), "npc" to Text.parsed(npc.name), "location" to location))
        bar.bar.progress(1f)
        bar.bar.color(BossBar.Color.GREEN)
        bar.quest = quest.id
        bar.hideAt = 0
        if (!bar.shown) { player.showBossBar(bar.bar); bar.shown = true }
    }

    /**
     * Shows the boss bar for a moment after [objective] moved: the objective's new count, filled to match. Every
     * update restarts the timer; when it ends the bar goes back to its resting state ([refreshBar]). If this
     * finished the tracked quest, the "return to <npc>" bar shows right away instead. Player thread.
     */
    private fun showBar(player: Player, data: PlayerQuests, quest: Quest, objective: Objective, amount: Int) {
        if (!data.isActive(quest.id)) return
        if (trackedReady(data) == quest) { showReady(player, quest); return }
        if (settings.bossBarSeconds <= 0) return
        val bar = bar(player)
        bar.bar.name(messages.get("progress.boss-bar", "quest" to Text.parsed(quest.name), "objective" to Text.parsed(objective.label),
            "progress" to amount, "amount" to objective.amount))
        bar.bar.progress((amount.toFloat() / objective.amount).coerceIn(0f, 1f))
        bar.bar.color(BossBar.Color.PINK)
        bar.quest = quest.id
        if (!bar.shown) { player.showBossBar(bar.bar); bar.shown = true }
        val hideAt = System.currentTimeMillis() + settings.bossBarSeconds * 1000L
        bar.hideAt = hideAt
        player.scheduler.runDelayed(plugin, {
            if (bar.hideAt == hideAt) { bar.hideAt = 0; refreshBar(player) }
        }, null, settings.bossBarSeconds * 20L)
    }

    private fun hide(player: Player, bar: Bar) {
        if (bar.shown) { player.hideBossBar(bar.bar); bar.shown = false }
        bar.quest = null
    }

    fun forget(player: Player) {
        bars.remove(player.uniqueId)?.let { if (it.shown) player.hideBossBar(it.bar) }
    }
}
