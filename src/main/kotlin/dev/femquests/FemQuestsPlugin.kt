package dev.femquests

import dev.femquests.wipe.DataWipe
import net.kyori.adventure.text.Component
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
import java.util.concurrent.TimeUnit

class FemQuestsPlugin : JavaPlugin(), Listener {
    @Volatile lateinit var settings: Settings; private set
    @Volatile lateinit var messages: Messages; private set
    @Volatile var registry: QuestRegistry = QuestRegistry.EMPTY; private set
    @Volatile private var loadErrors: List<String> = emptyList()

    lateinit var store: PlayerStore; private set
    private lateinit var dataWipe: DataWipe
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
        // A new server starts with an empty quests/ folder (the SMP's quest lines are in docs/examples/quests/ to copy by
        // hand); betonquest-import.yml is only written when /femquests import betonquest needs it.
        if (!questFolder.exists()) { questFolder.mkdirs(); BUNDLED_QUESTS.forEach { saveResource("quests/$it.yml", false) } }

        // Season wipe (/femquests wipedata, the owner's account only): when armed, FemQuests' own data (database.mv.db,
        // quest progress) is wiped here, before the database is opened. Only FemQuests': every Fem plugin wipes itself.
        dataWipe = DataWipe(this, DataWipe.h2(dataFolder.toPath(), "database"))
        dataWipe.atStartup()
        server.pluginManager.registerEvents(dataWipe, this)
        store = PlayerStore(dataFolder, logger)
        quests = QuestService(this)
        conversations = Conversations(this)
        Bedrock.init(this)
        ViaSupport.init(this)
        // After start-up (Floodgate/Geyser/ViaVersion enable around the same time): report crossplay status.
        Bukkit.getGlobalRegionScheduler().runDelayed(this, {
            logger.info(Bedrock.status())
            logger.info(ViaSupport.status())
        }, 20L)
        npcs = Npcs(this)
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
            // NPCs normally come from FemMobs now; only warn when neither plugin is there to provide them.
            val femMobs = server.pluginManager.getPlugin("FemMobs") != null
            if (wanted > 0 && !femMobs) logger.warning("Neither FemMobs nor FancyNpcs is installed: quest NPCs can't open quests. Use /femquests talk <player> <questline>, or install FemMobs.")
        }
        if (server.pluginManager.isPluginEnabled("PlaceholderAPI")) {
            placeholders = FemQuestsExpansion(this).register()
        }
        registerPermission(ADMIN, PermissionDefault.FALSE)
        registerPermission(INFO, PermissionDefault.FALSE)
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
        Msg.messages = messages
        Msg.prefix = messages.raw("prefix")
        questFolder.mkdirs()
        val defaultWorld = settings.mainWorld.ifEmpty { Bukkit.getWorlds().firstOrNull()?.name ?: "world" }
        val result = QuestLoader.load(questFolder, messages.verbs, defaultWorld)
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
    /** Staff who may look up players' quests (info, view): femquests.info, or anyone with femquests.admin. */
    private fun isStaff(sender: CommandSender) = isAdmin(sender) || sender.hasPermission(INFO)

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
        if (sender !is Player) { sender.reply("admin.book-only-players"); return 0 }
        val line = questline?.let { registry.questlines[it.lowercase()] }
        sender.scheduler.run(this, { if (line != null) book.openQuestline(sender, line) else book.open(sender) }, null)
        return Command.SINGLE_SUCCESS
    }

    /** Subcommands that change things need femquests.admin; info and view only need femquests.info. */
    private fun admin(builder: LiteralArgumentBuilder<CommandSourceStack>) = builder.requires { isAdmin(it.sender) }

    private fun playerArg() =
        Commands.argument("player", StringArgumentType.word()).suggests(playerSuggestions)

    private fun adminCommand() = Commands.literal("femquests")
        .requires { isStaff(it.sender) || DataWipe.isOwner(it.sender) }
        .executes { ctx -> sendHelp(ctx.sender) }
        .then(Commands.literal("help").executes { ctx -> sendHelp(ctx.sender) })
        .then(dataWipe.brigadier())
        .then(Commands.literal("info").then(playerArg().executes { ctx -> info(ctx.sender, ctx.arg("player")) }))
        .then(Commands.literal("view").then(playerArg()
            .executes { ctx -> view(ctx.sender, ctx.arg("player"), null) }
            .then(Commands.argument("questline", StringArgumentType.word()).suggests(questlineSuggestions)
                .executes { ctx -> view(ctx.sender, ctx.arg("player"), ctx.arg("questline") ) })))
        .then(admin(Commands.literal("reload").executes { ctx -> reload(ctx.sender) }))
        .then(admin(Commands.literal("list").executes { ctx -> list(ctx.sender) }))
        .then(admin(Commands.literal("start")).then(playerArg()
            .then(Commands.argument("quest", StringArgumentType.word()).suggests(questSuggestions)
                .executes { ctx -> start(ctx.sender, ctx.arg("player"), ctx.arg("quest")) })))
        .then(admin(Commands.literal("complete")).then(playerArg()
            .then(Commands.argument("quest", StringArgumentType.word()).suggests(questSuggestions)
                .executes { ctx -> complete(ctx.sender, ctx.arg("player"), ctx.arg("quest")) })))
        .then(admin(Commands.literal("reset")).then(playerArg()
            .then(Commands.argument("what", StringArgumentType.word()).suggests(resetSuggestions)
                .executes { ctx -> reset(ctx.sender, ctx.arg("player"), ctx.arg("what")) })))
        .then(admin(Commands.literal("talk")).then(playerArg()
            .then(Commands.argument("questline", StringArgumentType.word()).suggests(questlineSuggestions)
                .executes { ctx -> talk(ctx.sender, ctx.arg("player"), ctx.arg("questline")) })))
        .then(admin(npcCommand()))
        .then(admin(Commands.literal("import")).then(Commands.literal("betonquest")
            .executes { ctx -> import(ctx.sender, "") }
            .then(Commands.literal("dry-run").executes { ctx -> import(ctx.sender, "dry-run") })
            .then(Commands.literal("overwrite").executes { ctx -> import(ctx.sender, "overwrite") })))
        .build()

    // FemQuests doesn't create NPCs: they're FemMobs NPCs with quest: <questline> (or FancyNpcs NPCs named in
    // npc.fancynpcs), anything running /femquests talk, or an entity tagged femquests.npc.<questline>.
    private fun npcCommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("npc")
        .then(Commands.literal("list").executes { ctx -> npcList(ctx.sender) })

    private fun sendHelp(sender: CommandSender): Int {
        val platform = if (isFolia()) "Folia" else "Paper"
        sender.sendMessage(Msg.text("admin.help.title", "version" to pluginMeta.version, "platform" to platform, tone = Msg.Tone.INFO))
        fun hooked(on: Boolean) = Msg.plain(if (on) "admin.help.hooked" else "admin.help.not-installed")
        sender.sendMessage(Msg.detailText("admin.help.summary", "questlines" to registry.questlines.size, "quests" to registry.quests.size,
            "fancynpcs" to hooked(fancyNpcs), "placeholderapi" to hooked(placeholders), "style" to settings.style.name.lowercase(),
            "problems" to if (loadErrors.isEmpty()) Component.empty() else Msg.get("admin.help.problems", "count" to loadErrors.size)))
        listOf(
            "/quests" to "admin.help.quests",
            "/femquests list" to "admin.help.list",
            "/femquests info <player>" to "admin.help.info",
            "/femquests view <player> [questline]" to "admin.help.view",
            "/femquests start <player> <quest>" to "admin.help.start",
            "/femquests complete <player> <quest>" to "admin.help.complete",
            "/femquests reset <player> <quest|questline|all>" to "admin.help.reset",
            "/femquests talk <player> <questline>" to "admin.help.talk",
            "/femquests npc list" to "admin.help.npc-list",
            "/femquests import betonquest [dry-run|overwrite]" to "admin.help.import",
            "/femquests reload" to "admin.help.reload",
        ).filter { (command, _) -> isAdmin(sender) || command.startsWith("/quests") || command.startsWith("/femquests info") || command.startsWith("/femquests view") }
            .forEach { (command, key) -> sender.sendMessage(Msg.commandText(command, key)) }
        return Command.SINGLE_SUCCESS
    }

    private fun reload(sender: CommandSender): Int {
        Bukkit.getGlobalRegionScheduler().execute(this) {
            try {
                val warning = loadAll()
                startAutosave()
                tellText(sender, "admin.reload.done", "questlines" to registry.questlines.size, "quests" to registry.quests.size)
                if (warning != null) {
                    tellText(sender, "admin.reload.problems", "count" to loadErrors.size)
                    loadErrors.take(8).forEach { e -> if (sender is Player) sender.scheduler.run(this, { sender.sendMessage(Msg.detail(e)) }, null) else sender.sendMessage(Msg.detail(e)) }
                }
                Bukkit.getOnlinePlayers().forEach { p -> p.scheduler.run(this, { quests.refreshBar(p) }, null) }
            } catch (e: Exception) {
                logger.warning("Reload failed: ${e.message}")
                tellText(sender, "admin.reload.failed", "error" to e.message)
            }
        }
        return Command.SINGLE_SUCCESS
    }

    private fun list(sender: CommandSender): Int {
        sender.sendMessage(Msg.text("admin.list.title", tone = Msg.Tone.INFO))
        if (registry.questlines.isEmpty()) sender.sendMessage(Msg.detailText("admin.list.none"))
        for (line in registry.questlines.values) {
            val npc = when {
                line.npc.fancyNpcs != null -> Msg.plain(if (fancyNpcs) "admin.list.fancynpcs" else "admin.list.fancynpcs-missing", "id" to line.npc.fancyNpcs)
                else -> Msg.plain("admin.list.entity-tag", "tag" to "${Npcs.TAG_PREFIX}${line.id}")
            }
            sender.sendMessage(Msg.detailText("admin.list.entry", "id" to line.id, "name" to Text.plain(line.name), "quests" to line.quests.size,
                "npc-name" to Text.plain(line.npc.name), "npc" to npc))
        }
        loadErrors.forEach { sender.sendMessage(Msg.line(it, Msg.Tone.ERROR)) }
        return Command.SINGLE_SUCCESS
    }

    /** An online player, or a known offline one, by name. */
    private fun findPlayer(name: String): OfflinePlayer? =
        Bukkit.getPlayerExact(name) ?: Bukkit.getOfflinePlayerIfCached(name)?.takeIf { it.hasPlayedBefore() }

    private fun info(sender: CommandSender, name: String): Int {
        val target = findPlayer(name) ?: run { sender.reply("admin.unknown-player", "player" to name); return 0 }
        Bukkit.getAsyncScheduler().runNow(this) {
            val data = store.peek(target.uniqueId)
            val records = synchronized(data) { data.records.mapValues { it.value.copy() } }
            val active = records.filter { it.value.active }
            val finished = records.filter { it.value.completions > 0 }
            val lines = mutableListOf(Msg.text("admin.info.title", "player" to (target.name ?: name), "active" to active.size, "finished" to finished.size,
                "command" to "/femquests view ${target.name ?: name}", tone = Msg.Tone.INFO))
            for ((id, record) in active) {
                val quest = registry.quests[id]
                val progress = quest?.objectives?.joinToString(", ") { "${Text.plain(it.label)} ${record.progress[it.id] ?: 0}/${it.amount}" } ?: Msg.plain("admin.info.quest-gone")
                val where = quest?.let { " · ${Text.plain(registry.questline(it).name)}" } ?: ""
                lines += Msg.detailText("admin.info.active", "quest" to (quest?.let { Text.plain(it.name) } ?: id), "where" to where, "progress" to progress)
            }
            // Finished quests by questline, in book order: "Timber (Jack) 2/3: Apprentice Lumberjack, Forester".
            for (line in registry.questlines.values) {
                val done = line.quests.filter { (finished[it.id]?.completions ?: 0) > 0 }
                if (done.isEmpty()) continue
                val names = done.joinToString(", ") { q ->
                    val n = finished.getValue(q.id).completions
                    Text.plain(q.name) + if (n > 1) " ×$n" else ""
                }
                val count = if (line.daily != null) "" else " ${done.size}/${line.quests.size}"
                lines += Msg.detail("${Text.plain(line.name)} (${Text.plain(line.npc.name)})$count: $names")
            }
            val gone = finished.keys.filter { it !in registry.quests }
            if (gone.isNotEmpty()) lines += Msg.detailText("admin.info.gone", "quests" to gone.joinToString(", "))
            if (finished.isEmpty()) lines += Msg.detailText("admin.info.none-finished")
            if (sender is Player) sender.scheduler.run(this, { lines.forEach(sender::sendMessage) }, null) else lines.forEach(sender::sendMessage)
        }
        return Command.SINGLE_SUCCESS
    }

    /** Opens [name]'s quest book for a staff member, read-only. */
    private fun view(sender: CommandSender, name: String, questline: String?): Int {
        if (sender !is Player) { sender.reply("admin.view-only-players", "command" to "/femquests info $name"); return 0 }
        val target = findPlayer(name) ?: run { sender.reply("admin.unknown-player", "player" to name); return 0 }
        val line = questline?.let { registry.questlines[it.lowercase()] ?: run { sender.reply("admin.unknown-questline", "questline" to it); return 0 } }
        Bukkit.getAsyncScheduler().runNow(this) {
            val data = store.peek(target.uniqueId)
            sender.scheduler.run(this, {
                val view = QuestBook.View(sender, target.uniqueId, target.name ?: name, data)
                if (line != null) book.openQuestline(view, line) else book.open(view)
            }, null)
        }
        return Command.SINGLE_SUCCESS
    }

    private fun start(sender: CommandSender, name: String, questId: String): Int {
        val target = Bukkit.getPlayerExact(name) ?: run { sender.reply("admin.player-offline", "player" to name); return 0 }
        val quest = registry.quests[questId.lowercase()] ?: run { sender.reply("admin.unknown-quest", "quest" to questId); return 0 }
        target.scheduler.run(this, {
            if (store.get(target.uniqueId).isActive(quest.id)) tellText(sender, "admin.start.already", "player" to target.name, "quest" to quest.id)
            else { quests.start(target, quest); tellText(sender, "admin.start.done", "quest" to quest.id, "player" to target.name) }
        }, null)
        return Command.SINGLE_SUCCESS
    }

    private fun complete(sender: CommandSender, name: String, questId: String): Int {
        val target = findPlayer(name) ?: run { sender.reply("admin.unknown-player", "player" to name); return 0 }
        val quest = registry.quests[questId.lowercase()] ?: run { sender.reply("admin.unknown-quest", "quest" to questId); return 0 }
        Bukkit.getAsyncScheduler().runNow(this) {
            store.edit(target.uniqueId) { data ->
                val record = data.record(quest.id)
                record.active = false; record.progress.clear(); record.completions++; record.lastCompleted = System.currentTimeMillis()
                if (data.tracked == quest.id) data.tracked = null
            }
            tellText(sender, "admin.complete.done", "quest" to quest.id, "player" to (target.name ?: name))
            target.player?.let { p -> p.scheduler.run(this, { quests.refreshBar(p) }, null) }
        }
        return Command.SINGLE_SUCCESS
    }

    private fun reset(sender: CommandSender, name: String, what: String): Int {
        val target = findPlayer(name) ?: run { sender.reply("admin.unknown-player", "player" to name); return 0 }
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
            if (removed == 0) tellText(sender, "admin.reset.nothing", "player" to (target.name ?: name), "what" to what)
            else tellText(sender, "admin.reset.done", "count" to removed, "player" to (target.name ?: name))
            target.player?.let { p -> p.scheduler.run(this, { quests.refreshBar(p) }, null) }
        }
        return Command.SINGLE_SUCCESS
    }

    // ------------------------------------------------------------------ FemMobs NPCs

    // FemMobs calls these by reflection when a player clicks one of its NPCs (no compile-time dependency either
    // way), so keep their names and signatures. Any thread.

    /** The player talked to a FemMobs NPC known by [refs] (its id, plain name and questline): `talk` objectives. */
    fun femMobsNpcTalk(player: Player, refs: Set<String>) {
        player.scheduler.run(this, {
            quests.progress(player, ObjectiveType.TALK) { o -> refs.any { it.equals(o.npc, ignoreCase = true) } }
        }, null)
    }

    /** Opens [questline]'s conversation for [player]; false if there's no such questline. */
    fun femMobsOpenQuestline(player: Player, questline: String): Boolean {
        val line = registry.questlines[questline] ?: registry.questlines.values.firstOrNull { it.id.equals(questline, ignoreCase = true) }
            ?: return false
        player.scheduler.run(this, { conversations.open(player, line) }, null)
        return true
    }

    /**
     * Every questline's NPC for `/femmobs npc import quests`: `questline`, `name`, `locationText` (the quest
     * file's `npc.location`), plus the FancyNpcs NPC's `location`, `skin`, `slim`, `glowing`, `glowColor`,
     * `lookAtPlayers` and `scale` when FancyNpcs has it.
     */
    fun femMobsQuestNpcs(): List<Map<String, Any?>> = registry.questlines.values.map { line ->
        val fancy = line.npc.fancyNpcs?.let { fancyNpcsHook?.describe(it) } ?: emptyMap()
        mapOf("questline" to line.id, "name" to line.npc.name, "locationText" to line.npc.location) + fancy
    }

    /** Questline ids, for FemMobs' tab completion. */
    fun femMobsQuestlines(): List<String> = registry.questlines.keys.sorted()

    /**
     * Questlines where [player] has a quest ready to turn in (every objective done; deliveries are brought along),
     * so FemMobs can make those NPCs glow for them. Daily questlines finish by themselves and are left out.
     * Any thread; never blocks (empty until the player's data has loaded).
     */
    fun femMobsReadyQuestlines(player: Player): Set<String> {
        val data = store.cached(player.uniqueId) ?: return emptySet()
        return registry.questlines.values.filter { line ->
            line.daily == null && line.quests.any { quest -> synchronized(data) { data.isActive(quest.id) } && quests.objectivesDone(data, quest) }
        }.mapTo(HashSet()) { it.id }
    }

    private fun talk(sender: CommandSender, name: String, questline: String): Int {
        val target = Bukkit.getPlayerExact(name) ?: run { sender.reply("admin.player-offline", "player" to name); return 0 }
        val line = registry.questlines[questline.lowercase()] ?: run { sender.reply("admin.unknown-questline", "questline" to questline); return 0 }
        npcs.interact(target, line, setOf(line.id))
        return Command.SINGLE_SUCCESS
    }

    private fun npcList(sender: CommandSender): Int {
        sender.sendMessage(Msg.text("admin.npcs.title", tone = Msg.Tone.INFO))
        registry.questlines.values.forEach { line -> sender.sendMessage(Msg.detail("${line.id} (${Text.plain(line.npc.name)}): ${npcs.describe(line)}")) }
        return Command.SINGLE_SUCCESS
    }

    private fun import(sender: CommandSender, mode: String): Int {
        tellText(sender, "admin.import.starting", "mode" to if (mode.isEmpty()) "" else " ($mode)")
        Bukkit.getAsyncScheduler().runNow(this) { BetonQuestImport(this).run(sender, mode) }
        return Command.SINGLE_SUCCESS
    }

    /** Replies on the sender's own thread (players) or directly (console). */
    fun tell(sender: CommandSender, message: String) {
        if (sender is Player) sender.scheduler.run(this, { sender.say(message) }, null)
        else sender.say(message)
    }

    /** [tell] for a messages.yml text (see [Msg.text]); nothing when the server set it to "". */
    fun tellText(sender: CommandSender, key: String, vararg placeholders: Pair<String, Any?>, tone: Msg.Tone? = null) {
        if (messages.raw(key).isEmpty()) return
        val line = Msg.text(key, *placeholders, tone = tone)
        if (sender is Player) sender.scheduler.run(this, { sender.sendMessage(line) }, null) else sender.sendMessage(line)
    }

    private fun isFolia(): Boolean = runCatching { Class.forName("io.papermc.paper.threadedregions.RegionizedServer") }.isSuccess

    companion object {
        const val ADMIN = "femquests.admin"
        const val USE = "femquests.use"
        const val INFO = "femquests.info"
        /** Quest files copied to plugins/FemQuests/quests/ on first start. */
        val BUNDLED_QUESTS = emptyList<String>()
    }
}
