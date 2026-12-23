package dev.femquests

import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.type.DialogType
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import org.bukkit.entity.Player
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * NPC conversations. Talking to a questline's NPC shows one "page": what the NPC says, optional detail lines
 * (objective progress, rewards) and answer buttons. Pages are drawn in chat or as a dialog window
 * (`conversation.style`). Only the newest page's buttons work, so old chat lines can't be clicked again.
 */
class Conversations(private val plugin: FemQuestsPlugin) {
    private val quests get() = plugin.quests
    private val messages get() = plugin.messages
    private val store get() = plugin.store

    private class Button(val label: String, val danger: Boolean, val action: (Player) -> Unit)
    private class Page(val npc: String, val lines: List<Component>, val details: List<Component>, val buttons: List<Button>)

    private val sessions = ConcurrentHashMap<UUID, Long>()
    /** The newest page shown to each player (unlike [sessions], kept after its buttons are used). */
    private val lastShown = ConcurrentHashMap<UUID, Long>()
    private val counter = AtomicLong()

    // ------------------------------------------------------------------ flow

    /** The player talked to [line]'s NPC. Player thread. */
    fun open(player: Player, line: Questline) {
        val data = store.get(player.uniqueId)
        val quest = quests.current(data, line)
            ?: return show(player, page(line, null, player, listOf("finished")))
        when (val state = quests.state(player, data, quest)) {
            QuestState.Active, QuestState.Ready -> checkIn(player, line, quest)
            QuestState.Available -> offer(player, line, quest, emptyList())
            QuestState.Done -> show(player, page(line, quest, player, listOf("finished")))
            is QuestState.Locked -> show(player, page(line, quest, player, listOf("locked"), "requirement" to state.requirement))
            is QuestState.Cooldown -> show(player, page(line, quest, player, listOf("cooldown"), "time" to Text.duration(state.secondsLeft)))
        }
    }

    private fun checkIn(player: Player, line: Questline, quest: Quest) {
        val data = store.get(player.uniqueId)
        if (!data.isActive(quest.id)) return open(player, line)
        if (quests.canFinish(player, data, quest)) return finish(player, line, quest)
        val key = if (quests.objectivesDone(data, quest) && quest.hasDeliveries) "missing-items" else "progress"
        show(player, Page(
            npc = line.npc.name,
            lines = say(line, quest, player, key),
            details = objectiveLines(player, data, quest),
            buttons = listOf(
                Button(text(line, quest, "keep-going"), false) { p -> show(p, page(line, quest, p, listOf("keep-going-reply"))) },
                Button(text(line, quest, "abandon"), true) { p -> confirmAbandon(p, line, quest) },
            ),
        ))
    }

    private fun confirmAbandon(player: Player, line: Questline, quest: Quest) {
        show(player, Page(line.npc.name, say(line, quest, player, "abandon-confirm"), emptyList(), listOf(
            Button(text(line, quest, "abandon-yes"), true) { p ->
                if (store.get(p.uniqueId).isActive(quest.id)) {
                    quests.abandon(p, quest)
                    show(p, page(line, quest, p, listOf("abandoned")))
                }
            },
            Button(text(line, quest, "abandon-no"), false) { p -> checkIn(p, line, quest) },
        )))
    }

    private fun finish(player: Player, line: Questline, quest: Quest) {
        if (!quests.complete(player, quest)) return checkIn(player, line, quest)
        val intro = say(line, quest, player, "complete")
        val data = store.get(player.uniqueId)
        val next = quests.current(data, line)
        if (next != null && next != quest && quests.state(player, data, next) == QuestState.Available) offer(player, line, next, intro)
        else show(player, Page(line.npc.name, intro, emptyList(), emptyList()))
    }

    private fun offer(player: Player, line: Questline, quest: Quest, intro: List<Component>) {
        val rewards = quest.rewards.describe()
        val details = quest.objectives.map { o ->
            messages.get("conversation.offer-objective", "objective" to Text.parsed(o.label), "amount" to o.amount)
        } + if (rewards.isEmpty()) emptyList() else listOf(messages.get("conversation.rewards",
            "rewards" to Text.parsed(rewards.joinToString("<gray>, </gray>"))))
        show(player, Page(line.npc.name, intro + say(line, quest, player, "offer"), details, listOf(
            Button(text(line, quest, "accept"), false) { p ->
                val data = store.get(p.uniqueId)
                if (quests.state(p, data, quest) != QuestState.Available) return@Button open(p, line)
                quests.start(p, quest)
                show(p, Page(line.npc.name, say(line, quest, p, "accepted"), objectiveLines(p, data, quest), emptyList()))
                clearLater(p)
            },
            Button(text(line, quest, "decline"), false) { p ->
                show(p, page(line, quest, p, listOf("declined")))
                clearLater(p)
            },
        )))
    }

    // ------------------------------------------------------------------ text

    /** A dialogue line: the quest's own, else the questline's, else messages.yml `dialogue.<key>`. */
    private fun text(line: Questline, quest: Quest?, key: String): String =
        quest?.dialogue?.get(key) ?: line.dialogue[key] ?: messages.raw("dialogue.$key")

    private fun say(line: Questline, quest: Quest?, player: Player, key: String, vararg extra: Pair<String, Any?>): List<Component> {
        val resolvers = Text.resolvers(
            "quest" to Text.parsed(quest?.name), "npc" to Text.parsed(line.npc.name), "player" to player.name, *extra,
        )
        return listOf(Text.parse(text(line, quest, key), resolvers))
    }

    private fun page(line: Questline, quest: Quest?, player: Player, keys: List<String>, vararg extra: Pair<String, Any?>) =
        Page(line.npc.name, keys.flatMap { say(line, quest, player, it, *extra) }, emptyList(), emptyList())

    private fun objectiveLines(player: Player, data: PlayerQuests, quest: Quest): List<Component> = quest.objectives.map { o ->
        val progress = quests.shownProgress(player, data, quest, o)
        messages.get(if (progress >= o.amount) "conversation.objective-done" else "conversation.objective",
            "objective" to Text.parsed(o.label), "progress" to progress, "amount" to o.amount)
    }

    // ------------------------------------------------------------------ drawing

    private fun show(player: Player, page: Page) {
        val session = counter.incrementAndGet()
        sessions[player.uniqueId] = session
        lastShown[player.uniqueId] = session
        when {
            // Bedrock players can't click chat answers or render Java 1.21.6+ Dialog windows.
            Bedrock.isBedrock(player) -> if (page.buttons.isNotEmpty()) showBedrock(player, page, session) else showChat(player, page, session)
            plugin.settings.style == ConversationStyle.CHAT -> showChat(player, page, session)
            // Older ViaVersion Java clients (< 1.21.6 / protocol 771) don't support native Dialog screens: degrade to chat.
            !ViaSupport.supportsDialogs(player) -> showChat(player, page, session)
            else -> showDialog(player, page, session)
        }
    }

    /** Runs a button's action if it belongs to the newest page, on the player's own thread. */
    private fun click(player: Player, session: Long, button: Button) {
        player.scheduler.run(plugin, {
            if (sessions[player.uniqueId] != session) { player.sendMessage(messages.get("conversation.expired")); return@run }
            sessions.remove(player.uniqueId)
            button.action(player)
        }, null)
    }

    /**
     * Dialog style: closes the window [Settings.clearAfterSeconds] after the page just shown, unless the player
     * has opened another page since. Chat style keeps its lines (chat can't delete single messages).
     */
    private fun clearLater(player: Player) {
        val seconds = plugin.settings.clearAfterSeconds
        if (seconds <= 0 || plugin.settings.style != ConversationStyle.DIALOG) return
        if (Bedrock.isBedrock(player) || !ViaSupport.supportsDialogs(player)) return
        val page = lastShown[player.uniqueId] ?: return
        player.scheduler.runDelayed(plugin, {
            if (lastShown[player.uniqueId] != page) return@runDelayed
            runCatching { player.closeDialog() }
        }, null, seconds * 20)
    }

    private val timeout get() = Duration.ofSeconds(plugin.settings.answerTimeoutSeconds)

    private fun showChat(player: Player, page: Page, session: Long) {
        val npc = Text.parsed(page.npc)
        player.sendMessage(Component.empty())
        page.lines.forEach { player.sendMessage(messages.get("conversation.npc-line", "npc" to npc, "text" to it)) }
        page.details.forEach(player::sendMessage)
        if (page.buttons.isEmpty()) return
        var row = Component.text("  ")
        for ((i, button) in page.buttons.withIndex()) {
            if (i > 0) row = row.append(Component.text("  "))
            val label = messages.get(if (button.danger) "conversation.button-danger" else "conversation.button", "text" to Text.parsed(button.label))
                .clickEvent(ClickEvent.callback({ audience -> (audience as? Player)?.let { click(it, session, button) } }) {
                    it.uses(1).lifetime(timeout)
                })
                .hoverEvent(HoverEvent.showText(messages.get("conversation.button-hover")))
            row = row.append(label)
        }
        player.sendMessage(row)
    }

    /** The page as a Bedrock form (see [Bedrock]): uses a ModalForm for 2-choice danger confirmations, else SimpleForm. */
    private fun showBedrock(player: Player, page: Page, session: Long) {
        val title = messages.get("conversation.dialog-title", "npc" to Text.parsed(page.npc))
        val body = page.lines + page.details
        if (page.buttons.size == 2 && page.buttons[0].danger && !page.buttons[1].danger) {
            Bedrock.confirm(
                player = player,
                title = title,
                text = body,
                yesLabel = Text.parsed(page.buttons[0].label).colorIfAbsent(Msg.ERROR_COLOR),
                noLabel = Text.parsed(page.buttons[1].label),
                onYes = { click(player, session, page.buttons[0]) },
                onNo = { click(player, session, page.buttons[1]) },
            )
            return
        }
        Bedrock.show(player, title, body, page.buttons.map { Text.parsed(it.label) }) { index ->
            page.buttons.getOrNull(index)?.let { click(player, session, it) }
        }
    }

    private fun showDialog(player: Player, page: Page, session: Long) {
        val body = (page.lines + page.details).map { DialogBody.plainMessage(it, 300) }
        val base = DialogBase.builder(messages.get("conversation.dialog-title", "npc" to Text.parsed(page.npc)))
            .canCloseWithEscape(true)
            .afterAction(DialogBase.DialogAfterAction.CLOSE)
            .body(body)
            .build()
        val options = ClickCallback.Options.builder().uses(1).lifetime(timeout).build()
        val close = ActionButton.create(Text.parsed(messages.raw("conversation.dialog-close")), null, 150, null)
        val type = if (page.buttons.isEmpty()) DialogType.notice(close) else DialogType.multiAction(
            page.buttons.map { button ->
                val label = Text.parsed(button.label).let { if (button.danger) it.colorIfAbsent(Msg.ERROR_COLOR) else it }
                ActionButton.create(label, null, 250, DialogAction.customClick({ _, audience ->
                    (audience as? Player)?.let { click(it, session, button) }
                }, options))
            },
            close, 1,
        )
        player.showDialog(Dialog.create { it.empty().base(base).type(type) })
    }

    fun forget(player: Player) {
        sessions.remove(player.uniqueId)
        lastShown.remove(player.uniqueId)
    }
}
