package dev.femquests

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionProvider
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.command.CommandSender
import org.bukkit.command.ConsoleCommandSender
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.AsyncPlayerPreLoginEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.permissions.Permission
import org.bukkit.permissions.PermissionDefault
import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.TimeUnit

class FemQuestsPlugin : JavaPlugin(), Listener {
    @Volatile lateinit var settings: Settings; private set
    @Volatile lateinit var messages: Messages; private set
    @Volatile var registry: QuestRegistry = QuestRegistry.EMPTY; private set
    @Volatile private var loadErrors: List<String> = emptyList()

    lateinit var store: PlayerStore; private set
    lateinit var quests: QuestService; private set
    lateinit var conversations: Conversations; private set
    lateinit var npcs: Npcs; private set
    lateinit var book: QuestBook; private set
    private var fancyNpcs = false
    /** Set when FancyNpcs is installed. */
    var fancyNpcsHook: FancyNpcsHook? = null; private set
    private var placeholders = false
    private var autosave: ScheduledTask? = null
    private val ownedPermissions = mutableListOf<String>()

    private val questFolder get() = File(dataFolder, "quests")

    override fun onEnable() {
        saveDefaultConfig()
        if (!File(dataFolder, "messages.yml").exists()) saveResource("messages.yml", false)
        if (!File(dataFolder, "betonquest-import.yml").exists()) saveResource("betonquest-import.yml", false)
        if (!questFolder.exists()) BUNDLED_QUESTS.forEach { saveResource("quests/$it.yml", false) }

        store = PlayerStore(dataFolder, logger)
        quests = QuestService(this)
        conversations = Conversations(this)
        npcs = Npcs(this)
        npcs.loadSpots()
        book = QuestBook(this)
        loadAll()?.let { logger.warning(it) }

        server.pluginManager.registerEvents(this, this)
        server.pluginManager.registerEvents(Objectives(this), this)
        server.pluginManager.registerEvents(npcs, this)
        if (server.pluginManager.isPluginEnabled("FancyNpcs")) {
            fancyNpcsHook = FancyNpcsHook(this).also { server.pluginManager.registerEvents(it, this) }
            fancyNpcs = true
        } else {
            val wanted = registry.questlines.values.count { it.npc.fancyNpcs != null }
            if (wanted > 0) logger.warning("FancyNpcs isn't installed: $wanted questline(s) name a FancyNpcs NPC. Bind entities with /femquests npc bind instead.")
        }
        if (server.pluginManager.isPluginEnabled("PlaceholderAPI")) {
            placeholders = FemQuestsExpansion(this).register()
        }
        registerPermission(ADMIN, PermissionDefault.FALSE)
        registerPermission(USE, PermissionDefault.TRUE)
        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            event.registrar().register(adminCommand(), "FemQuests admin commands")
            event.registrar().register(bookCommand(), "Open your quest book", settings.bookAliases)
        }
        startAutosave()
        // Visit and biome objectives are also checked every 2 seconds: Folia doesn't report every teleport
        // (/tp, /home, portals), and a player standing still in the right place should count too.
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(this, {
            if (ObjectiveType.VISIT in registry.usesType || ObjectiveType.BIOME in registry.usesType) {
                Bukkit.getOnlinePlayers().forEach { p -> p.scheduler.run(this, { quests.checkVisits(p) }, null) }
            }
        }, 40L, 40L)
        // After a plugin reload, players are already online.
        Bukkit.getOnlinePlayers().forEach { player ->
            Bukkit.getAsyncScheduler().runNow(this) { store.preload(player.uniqueId); player.scheduler.run(this, { quests.refreshBar(player) }, null) }
        }
    }

    override fun onDisable() {
        autosave?.cancel()
        if (::store.isInitialized) { store.saveAll(); store.close() }
        Bukkit.getOnlinePlayers().forEach { if (::quests.isInitialized) quests.forget(it) }
        ownedPermissions.forEach { server.pluginManager.removePermission(it) }
    }

    private fun registerPermission(name: String, default: PermissionDefault) {
        val existing = server.pluginManager.getPermission(name)
        if (existing == null) { server.pluginManager.addPermission(Permission(name, default)); ownedPermissions += name }
        else existing.default = default
    }

    private fun startAutosave() {
        autosave?.cancel()
        val every = settings.autosaveSeconds
        autosave = Bukkit.getAsyncScheduler().runAtFixedRate(this, { store.saveDirty() }, every, every, TimeUnit.SECONDS)
    }

    /** Reads config.yml, messages.yml and every quest file. Returns a warning to show, or null. */
    private fun loadAll(): String? {
        reloadConfig()
        settings = Settings.load(config)
        val bundled = getResource("messages.yml")!!.use { YamlConfiguration.loadConfiguration(InputStreamReader(it, Charsets.UTF_8)) }
        messages = Messages.load(File(dataFolder, "messages.yml"), bundled)
        Msg.prefix = messages.raw("prefix")
        questFolder.mkdirs()
        val result = QuestLoader.load(questFolder, messages.verbs)
        registry = result.registry
        loadErrors = result.errors
        result.errors.forEach { logger.warning("Quest file problem: $it") }
        logger.info("Loaded ${registry.questlines.size} questlines with ${registry.quests.size} quests.")
        return if (result.errors.isEmpty()) null else "${result.errors.size} problem(s) in quest files; see above."
    }

    // ------------------------------------------------------------------ players

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPreLogin(event: AsyncPlayerPreLoginEvent) {
        if (event.loginResult == AsyncPlayerPreLoginEvent.Result.ALLOWED) store.preload(event.uniqueId)
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        player.scheduler.runDelayed(this, { quests.refreshBar(player) }, null, 20L)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        val player = event.player
        conversations.forget(player)
        npcs.forget(player)
        quests.forget(player)
        val uuid = player.uniqueId
        Bukkit.getAsyncScheduler().runNow(this) { store.unload(uuid) }
    }

    @EventHandler(ignoreCancelled = true)
    fun onInventoryClick(event: InventoryClickEvent) {
        val menu = event.view.topInventory.holder as? Menu ?: return
        event.isCancelled = true
        val player = event.whoClicked as? Player ?: return
        if (event.clickedInventory == event.view.topInventory) menu.click(player, event.rawSlot, event.click)
    }

    @EventHandler(ignoreCancelled = true)
    fun onInventoryDrag(event: InventoryDragEvent) {
        if (event.view.topInventory.holder is Menu) event.isCancelled = true
    }

    // ------------------------------------------------------------------ commands

    private val CommandContext<CommandSourceStack>.sender: CommandSender get() = source.sender
    private fun CommandContext<CommandSourceStack>.arg(name: String): String = StringArgumentType.getString(this, name)

    private fun isAdmin(sender: CommandSender) = sender is ConsoleCommandSender || sender.hasPermission(ADMIN)

    private val questlineSuggestions = SuggestionProvider<CommandSourceStack> { _, b ->
        registry.questlines.keys.filter { it.startsWith(b.remainingLowerCase) }.forEach(b::suggest); b.buildFuture()
    }
    private val questSuggestions = SuggestionProvider<CommandSourceStack> { _, b ->
        registry.quests.keys.filter { it.startsWith(b.remainingLowerCase) }.forEach(b::suggest); b.buildFuture()
    }
    private val resetSuggestions = SuggestionProvider<CommandSourceStack> { _, b ->
        (listOf("all") + registry.questlines.keys + registry.quests.keys).distinct()
            .filter { it.startsWith(b.remainingLowerCase) }.forEach(b::suggest); b.buildFuture()
    }
    private val playerSuggestions = SuggestionProvider<CommandSourceStack> { _, b ->
        Bukkit.getOnlinePlayers().map { it.name }.filter { it.lowercase().startsWith(b.remainingLowerCase) }.forEach(b::suggest); b.buildFuture()
    }

    private fun bookCommand() = Commands.literal("quests")
        .requires { it.sender.hasPermission(USE) }
        .executes { ctx -> openBook(ctx.sender, null) }
        .then(Commands.argument("questline", StringArgumentType.word()).suggests(questlineSuggestions)
            .executes { ctx -> openBook(ctx.sender, ctx.arg("questline")) })
        .build()

    private fun openBook(sender: CommandSender, questline: String?): Int {
        if (sender !is Player) { sender.say("Only players have a quest book."); return 0 }
        val line = questline?.let { registry.questlines[it.lowercase()] }
        sender.scheduler.run(this, { if (line != null) book.openQuestline(sender, line) else book.open(sender) }, null)
        return Command.SINGLE_SUCCESS
    }

    private fun playerArg() =
        Commands.argument("player", StringArgumentType.word()).suggests(playerSuggestions)

    private fun adminCommand() = Commands.literal("femquests")
        .requires { isAdmin(it.sender) }
        .executes { ctx -> sendHelp(ctx.sender) }
        .then(Commands.literal("help").executes { ctx -> sendHelp(ctx.sender) })
        .then(Commands.literal("reload").executes { ctx -> reload(ctx.sender) })
        .then(Commands.literal("list").executes { ctx -> list(ctx.sender) })
        .then(Commands.literal("info").then(playerArg().executes { ctx -> info(ctx.sender, ctx.arg("player")) }))
        .then(Commands.literal("start").then(playerArg()
            .then(Commands.argument("quest", StringArgumentType.word()).suggests(questSuggestions)
                .executes { ctx -> start(ctx.sender, ctx.arg("player"), ctx.arg("quest")) })))
        .then(Commands.literal("complete").then(playerArg()
            .then(Commands.argument("quest", StringArgumentType.word()).suggests(questSuggestions)
                .executes { ctx -> complete(ctx.sender, ctx.arg("player"), ctx.arg("quest")) })))
        .then(Commands.literal("reset").then(playerArg()
            .then(Commands.argument("what", StringArgumentType.word()).suggests(resetSuggestions)
                .executes { ctx -> reset(ctx.sender, ctx.arg("player"), ctx.arg("what")) })))
        .then(Commands.literal("talk").then(playerArg()
            .then(Commands.argument("questline", StringArgumentType.word()).suggests(questlineSuggestions)
                .executes { ctx -> talk(ctx.sender, ctx.arg("player"), ctx.arg("questline")) })))
        .then(npcCommand())
        .then(Commands.literal("import").then(Commands.literal("betonquest")
            .executes { ctx -> import(ctx.sender, "") }
            .then(Commands.literal("dry-run").executes { ctx -> import(ctx.sender, "dry-run") })
            .then(Commands.literal("overwrite").executes { ctx -> import(ctx.sender, "overwrite") })))
        .build()

    private fun npcCommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("npc")
        .then(Commands.literal("bind").then(Commands.argument("questline", StringArgumentType.word()).suggests(questlineSuggestions)
            .executes { ctx -> npcBind(ctx.sender, ctx.arg("questline")) }))
        .then(Commands.literal("unbind").executes { ctx -> npcUnbind(ctx.sender) })
        .then(Commands.literal("list").executes { ctx -> npcList(ctx.sender) })
        .then(Commands.literal("spawn").then(Commands.argument("questline", StringArgumentType.word())
            .suggests { _, b -> (listOf("all") + registry.questlines.keys).filter { it.startsWith(b.remainingLowerCase) }.forEach(b::suggest); b.buildFuture() }
            .executes { ctx -> npcSpawn(ctx.sender, ctx.arg("questline"), "VILLAGER") }
            .then(Commands.argument("entity", StringArgumentType.word())
                .suggests { _, b -> NPC_TYPES.filter { it.lowercase().startsWith(b.remainingLowerCase) }.forEach { b.suggest(it.lowercase()) }; b.buildFuture() }
                .executes { ctx -> npcSpawn(ctx.sender, ctx.arg("questline"), ctx.arg("entity")) })))

    private fun sendHelp(sender: CommandSender): Int {
        val platform = if (isFolia()) "Folia" else "Paper"
        sender.sendMessage(Msg.line("v${pluginMeta.version} on $platform", Msg.Tone.INFO))
        sender.sendMessage(Msg.detail("${registry.questlines.size} questlines · ${registry.quests.size} quests · " +
            "FancyNpcs ${if (fancyNpcs) "hooked" else "not installed"} · PlaceholderAPI ${if (placeholders) "hooked" else "not installed"} · conversations: ${settings.style.name.lowercase()}" +
            if (loadErrors.isEmpty()) "" else " · ${loadErrors.size} file problem(s)"))
        listOf(
            "/quests" to "the quest book (every player)",
            "/femquests list" to "questlines, their NPCs and file problems",
            "/femquests info <player>" to "a player's active and finished quests",
            "/femquests start <player> <quest>" to "start a quest for a player",
            "/femquests complete <player> <quest>" to "mark a quest finished (no rewards)",
            "/femquests reset <player> <quest|questline|all>" to "forget a player's progress",
            "/femquests talk <player> <questline>" to "open an NPC conversation (for command NPCs)",
            "/femquests npc bind <questline>" to "make the entity you look at a quest NPC",
            "/femquests npc spawn <questline|all> [entity]" to "spawn a quest NPC in front of you (all: every one, around you)",
            "/femquests npc list" to "where each questline's NPC is",
            "/femquests npc unbind" to "remove the NPC role from the entity you look at",
            "/femquests import betonquest [dry-run|overwrite]" to "copy progress from BetonQuest",
            "/femquests reload" to "reload config.yml, messages.yml and quests/",
        ).forEach { (command, description) -> sender.sendMessage(Msg.command(command, description)) }
        return Command.SINGLE_SUCCESS
    }

    private fun reload(sender: CommandSender): Int {
        Bukkit.getGlobalRegionScheduler().execute(this) {
            try {
                val warning = loadAll()
                startAutosave()
                tell(sender, "FemQuests reloaded: ${registry.questlines.size} questlines, ${registry.quests.size} quests, messages.yml.")
                if (warning != null) {
                    tell(sender, warning)
                    loadErrors.take(8).forEach { e -> if (sender is Player) sender.scheduler.run(this, { sender.sendMessage(Msg.detail(e)) }, null) else sender.sendMessage(Msg.detail(e)) }
                }
                Bukkit.getOnlinePlayers().forEach { p -> p.scheduler.run(this, { quests.refreshBar(p) }, null) }
            } catch (e: Exception) {
                logger.warning("Reload failed: ${e.message}")
                tell(sender, "Reload failed: ${e.message}")
            }
        }
        return Command.SINGLE_SUCCESS
    }

    private fun list(sender: CommandSender): Int {
        sender.sendMessage(Msg.line("Questlines", Msg.Tone.INFO))
        if (registry.questlines.isEmpty()) sender.sendMessage(Msg.detail("No quests loaded. Add files to plugins/FemQuests/quests/."))
        for (line in registry.questlines.values) {
            val npc = when {
                line.npc.fancyNpcs != null -> "FancyNpcs ${line.npc.fancyNpcs}" + if (fancyNpcs) "" else " (FancyNpcs missing!)"
                else -> "entity tag ${Npcs.TAG_PREFIX}${line.id}"
            }
            sender.sendMessage(Msg.detail("${line.id}: ${Text.plain(line.name)} · ${line.quests.size} quests · ${Text.plain(line.npc.name)} · $npc"))
        }
        loadErrors.forEach { sender.sendMessage(Msg.line(it, Msg.Tone.ERROR)) }
        return Command.SINGLE_SUCCESS
    }

    /** An online player, or a known offline one, by name. */
    private fun findPlayer(name: String): OfflinePlayer? =
        Bukkit.getPlayerExact(name) ?: Bukkit.getOfflinePlayerIfCached(name)?.takeIf { it.hasPlayedBefore() }

    private fun info(sender: CommandSender, name: String): Int {
        val target = findPlayer(name) ?: run { sender.say("Unknown player '$name'."); return 0 }
        Bukkit.getAsyncScheduler().runNow(this) {
            val data = store.peek(target.uniqueId)
            val (active, done) = synchronized(data) {
                data.records.filter { it.value.active }.map { it.key to it.value.copy() } to
                    data.records.filter { it.value.completions > 0 }.map { it.key to it.value.completions }
            }
            val lines = mutableListOf(Msg.line("${target.name ?: name}: ${active.size} active, ${done.size} finished", Msg.Tone.INFO))
            for ((id, record) in active) {
                val quest = registry.quests[id]
                val progress = quest?.objectives?.joinToString(", ") { "${Text.plain(it.label)} ${record.progress[it.id] ?: 0}/${it.amount}" } ?: "quest no longer exists"
                lines += Msg.detail("Active ${quest?.let { Text.plain(it.name) } ?: id} ($id): $progress")
            }
            if (done.isNotEmpty()) lines += Msg.detail("Finished: " + done.joinToString(", ") { (id, n) -> if (n > 1) "$id ×$n" else id })
            if (sender is Player) sender.scheduler.run(this, { lines.forEach(sender::sendMessage) }, null) else lines.forEach(sender::sendMessage)
        }
        return Command.SINGLE_SUCCESS
    }

    private fun start(sender: CommandSender, name: String, questId: String): Int {
        val target = Bukkit.getPlayerExact(name) ?: run { sender.say("Player '$name' isn't online."); return 0 }
        val quest = registry.quests[questId.lowercase()] ?: run { sender.say("Unknown quest '$questId'."); return 0 }
        target.scheduler.run(this, {
            if (store.get(target.uniqueId).isActive(quest.id)) tell(sender, "${target.name} already has ${quest.id} active.")
            else { quests.start(target, quest); tell(sender, "Started ${quest.id} for ${target.name}.") }
        }, null)
        return Command.SINGLE_SUCCESS
    }

    private fun complete(sender: CommandSender, name: String, questId: String): Int {
        val target = findPlayer(name) ?: run { sender.say("Unknown player '$name'."); return 0 }
        val quest = registry.quests[questId.lowercase()] ?: run { sender.say("Unknown quest '$questId'."); return 0 }
        Bukkit.getAsyncScheduler().runNow(this) {
            store.edit(target.uniqueId) { data ->
                val record = data.record(quest.id)
                record.active = false; record.progress.clear(); record.completions++; record.lastCompleted = System.currentTimeMillis()
                if (data.tracked == quest.id) data.tracked = null
            }
            tell(sender, "Completed ${quest.id} for ${target.name ?: name} (no rewards given).")
            target.player?.let { p -> p.scheduler.run(this, { quests.refreshBar(p) }, null) }
        }
        return Command.SINGLE_SUCCESS
    }

    private fun reset(sender: CommandSender, name: String, what: String): Int {
        val target = findPlayer(name) ?: run { sender.say("Unknown player '$name'."); return 0 }
        val key = what.lowercase()
        val ids: Set<String>? = when {
            key == "all" -> null
            key in registry.questlines -> registry.questlines.getValue(key).quests.map { it.id }.toSet()
            else -> setOf(key)
        }
        Bukkit.getAsyncScheduler().runNow(this) {
            val removed = store.edit(target.uniqueId) { data ->
                val before = data.records.size
                if (ids == null) data.records.clear() else ids.forEach { data.records.remove(it) }
                if (data.tracked !in data.records) data.tracked = null
                before - data.records.size
            }
            tell(sender, if (removed == 0) "Nothing to reset for ${target.name ?: name} ($what)." else "Reset $removed quest(s) for ${target.name ?: name}.")
            target.player?.let { p -> p.scheduler.run(this, { quests.refreshBar(p) }, null) }
        }
        return Command.SINGLE_SUCCESS
    }

    private fun talk(sender: CommandSender, name: String, questline: String): Int {
        val target = Bukkit.getPlayerExact(name) ?: run { sender.say("Player '$name' isn't online."); return 0 }
        val line = registry.questlines[questline.lowercase()] ?: run { sender.say("Unknown questline '$questline'."); return 0 }
        npcs.interact(target, line, setOf(line.id))
        return Command.SINGLE_SUCCESS
    }

    private fun npcBind(sender: CommandSender, questline: String): Int {
        if (sender !is Player) { sender.say("Only a player can look at an entity."); return 0 }
        val line = registry.questlines[questline.lowercase()] ?: run { sender.say("Unknown questline '$questline'."); return 0 }
        sender.scheduler.run(this, {
            val entity = sender.getTargetEntity(8)
            if (entity == null || entity is Player) { sender.say("Look at the entity to bind (within 8 blocks)."); return@run }
            entity.scheduler.run(this, { npcs.bind(entity, line); tell(sender, "Bound ${entity.type.name.lowercase()} as the NPC for ${line.id}.") }, null)
        }, null)
        return Command.SINGLE_SUCCESS
    }

    private fun npcUnbind(sender: CommandSender): Int {
        if (sender !is Player) { sender.say("Only a player can look at an entity."); return 0 }
        sender.scheduler.run(this, {
            val entity = sender.getTargetEntity(8)
            if (entity == null) { sender.say("Look at the NPC to unbind (within 8 blocks)."); return@run }
            entity.scheduler.run(this, {
                val was = npcs.unbind(entity)
                tell(sender, if (was == null) "That entity isn't a quest NPC." else "Unbound the NPC for $was. It keeps its name and settings.")
            }, null)
        }, null)
        return Command.SINGLE_SUCCESS
    }

    private fun npcList(sender: CommandSender): Int {
        sender.sendMessage(Msg.line("Quest NPCs", Msg.Tone.INFO))
        registry.questlines.values.forEach { line -> sender.sendMessage(Msg.detail("${line.id} (${Text.plain(line.npc.name)}): ${npcs.describe(line)}")) }
        return Command.SINGLE_SUCCESS
    }

    private fun npcSpawn(sender: CommandSender, questline: String, entity: String): Int {
        if (sender !is Player) { sender.say("Only a player can spawn an NPC."); return 0 }
        val type = EntityType.entries.firstOrNull { it.name.equals(entity, true) && it.isSpawnable && it.isAlive }
            ?: run { sender.say("Unknown entity '$entity'. Try ${NPC_TYPES.joinToString(", ") { it.lowercase() }}."); return 0 }
        if (questline.equals("all", true)) return npcSpawnAll(sender, type)
        val line = registry.questlines[questline.lowercase()] ?: run { sender.say("Unknown questline '$questline'."); return 0 }
        sender.scheduler.run(this, {
            val at = sender.location.clone().add(sender.location.direction.setY(0).normalize().multiply(2))
            val eye = sender.eyeLocation
            Bukkit.getRegionScheduler().execute(this, at) {
                npcs.spawn(at, eye, line, type)
                tell(sender, "Spawned ${type.name.lowercase()} NPC for ${line.id}.")
            }
        }, null)
        return Command.SINGLE_SUCCESS
    }

    /** Every questline's NPC in a circle around the player (4 blocks out), facing the middle. For test servers. */
    private fun npcSpawnAll(player: Player, type: EntityType): Int {
        // Daily questlines are started from the quest book, so they have no NPC to spawn.
        val lines = registry.questlines.values.filter { it.daily == null }
        player.scheduler.run(this, {
            val center = player.location.toBlockLocation().add(0.5, 0.0, 0.5)
            val eye = center.clone().add(0.0, 1.6, 0.0)
            lines.forEachIndexed { i, line ->
                val angle = 2 * Math.PI * i / lines.size
                val at = center.clone().add(Math.cos(angle) * 4, 0.0, Math.sin(angle) * 4)
                Bukkit.getRegionScheduler().execute(this, at) { npcs.spawn(at, eye, line, type) }
            }
            tell(player, "Spawned ${lines.size} quest NPCs around you. /femquests npc list shows where they are.")
        }, null)
        return Command.SINGLE_SUCCESS
    }

    private fun import(sender: CommandSender, mode: String): Int {
        tell(sender, "Importing BetonQuest progress${if (mode.isEmpty()) "" else " ($mode)"}...")
        Bukkit.getAsyncScheduler().runNow(this) { BetonQuestImport(this).run(sender, mode) }
        return Command.SINGLE_SUCCESS
    }

    /** Replies on the sender's own thread (players) or directly (console). */
    fun tell(sender: CommandSender, message: String) {
        if (sender is Player) sender.scheduler.run(this, { sender.say(message) }, null)
        else sender.say(message)
    }

    private fun isFolia(): Boolean = runCatching { Class.forName("io.papermc.paper.threadedregions.RegionizedServer") }.isSuccess

    companion object {
        const val ADMIN = "femquests.admin"
        const val USE = "femquests.use"
        /** Quest files copied to plugins/FemQuests/quests/ on first start. */
        val BUNDLED_QUESTS = listOf("starter", "daily", "timber", "autosmelt", "replenish", "fishing", "laststand", "alchemist", "experiencesiphon", "forge", "nether", "merchant", "theend", "pillager", "lushcaves", "ocean", "trials", "wither", "examples")
        val NPC_TYPES = listOf("VILLAGER", "WANDERING_TRADER", "ARMOR_STAND", "MANNEQUIN", "ZOMBIE", "SKELETON", "PIGLIN", "ALLAY", "IRON_GOLEM", "WITCH")
    }
}
