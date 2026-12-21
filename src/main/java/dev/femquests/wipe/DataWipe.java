package dev.femquests.wipe;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Season wipe of THIS plugin's own data ({@code /<admin command> wipedata}), Leeroy's account only. The same file is
 * in FemCore, FemEconomy, FemSkills, FemAuctionHouse and FemQuests (only the package differs); each plugin wipes only
 * itself. FemProxy has none: its data is permanent.
 *
 * <h2>Armed by two confirm menus, done when the plugin next starts</h2>
 * {@code wipedata} opens "Confirm wipe", then "Are you absolutely sure? This can't be undone!", and only writes
 * {@code armed: true} to {@code plugins/<plugin>/data-wipe.yml}. The plugin calls {@link #atStartup()} in onEnable
 * right before it opens its database, so the wipe happens before any data is loaded (a server start, or a PlugManX
 * reload of that plugin, which saves everything on disable first). It runs once and disarms itself.
 *
 * <h2>Owner only</h2>
 * {@link #OWNER}, compiled in: not a permission, not op, not the console. The subcommand is hidden from everyone else
 * and every menu click is checked again. Texts are plain English here on purpose: nobody else ever sees them.
 *
 * <h2>Nothing is deleted</h2>
 * H2: the database files are moved to {@code plugins/<plugin>/wipe-backups/<date>/}. MySQL/MariaDB: every table with
 * the plugin's prefix is renamed to {@code wiped<yyyyMMddHHmm>_<table>} in one statement (all or none), and
 * {@code restore-mysql.sql} in the backup folder renames them back. If anything fails, nothing is wiped and it stays
 * armed; {@code wipedata status} says why.
 */
public final class DataWipe implements Listener {

    /** Leeroy. Same UUID as FemCore's Owner. */
    public static final UUID OWNER = UUID.fromString("d1368f05-4e73-4d92-814d-67e977beef69");
    public static final String STATE_FILE = "data-wipe.yml";
    public static final String BACKUPS = "wipe-backups";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter FOLDER = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final DateTimeFormatter TABLE_STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    /** What gets wiped: an H2 file ({@link #h2}) or MySQL tables ({@link #mysql}). */
    public interface Wiper {
        /** One line: what this is, for the menus. */
        String describe();

        /** Dry run: what a wipe would do now, changing nothing. Throws when it couldn't look. */
        String preview() throws Exception;

        /** Does it. Returns what was done. Throws (having changed nothing) when it can't. */
        String wipe(Path backup, LocalDateTime now) throws Exception;
    }

    /** Opens a MySQL connection (the plugin's own driver and settings). */
    public interface Connector {
        Connection open() throws SQLException;
    }

    public static boolean isOwner(CommandSender sender) {
        return sender instanceof Player p && OWNER.equals(p.getUniqueId());
    }

    // ---------------------------------------------------------------- state file

    /** plugins/&lt;plugin&gt;/data-wipe.yml. */
    public record State(boolean armed, String armedAt, String armedBy, String lastWipe, String lastResult) {
        public static State read(Path file) {
            if (!Files.isRegularFile(file)) return new State(false, "", "", "", "");
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file.toFile());
            return new State(y.getBoolean("armed", false), y.getString("armed-at", ""), y.getString("armed-by", ""),
                    y.getString("last-wipe", ""), y.getString("last-result", ""));
        }

        public void write(Path file) throws IOException {
            YamlConfiguration y = new YamlConfiguration();
            y.options().setHeader(List.of("Data wipe (wipedata, the owner's account only). Don't edit by hand.",
                    "armed: true = this plugin's data is wiped the next time it starts."));
            y.set("armed", armed);
            y.set("armed-at", armedAt);
            y.set("armed-by", armedBy);
            y.set("last-wipe", lastWipe);
            y.set("last-result", lastResult);
            Files.createDirectories(file.getParent());
            y.save(file.toFile());
        }

        public State arm(LocalDateTime now, String by) {
            return new State(true, WHEN.format(now), by, lastWipe, lastResult);
        }

        public State disarm() {
            return new State(false, "", "", lastWipe, lastResult);
        }
    }

    // ---------------------------------------------------------------- wipers

    /** An H2 database: {@code <folder>/<base>.mv.db} (+ .trace.db, .lock.db), moved into the backup folder. */
    public static Wiper h2(Path folder, String base) {
        return new Wiper() {
            @Override
            public String describe() {
                return "H2 file " + base + ".mv.db";
            }

            @Override
            public String preview() {
                return Files.isRegularFile(folder.resolve(base + ".mv.db"))
                        ? base + ".mv.db is there and will be moved" : base + ".mv.db isn't there (nothing to move)";
            }

            @Override
            public String wipe(Path backup, LocalDateTime now) throws IOException {
                int moved = 0;
                if (Files.isDirectory(folder)) {
                    try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, base + ".*.db")) {
                        for (Path file : files) {
                            String name = file.getFileName().toString();
                            if (!name.equals(base + ".mv.db") && !name.equals(base + ".trace.db") && !name.equals(base + ".lock.db")) continue;
                            Files.createDirectories(backup);
                            Files.move(file, backup.resolve(name));
                            moved++;
                        }
                    }
                }
                return moved == 0 ? "no " + base + ".mv.db, nothing to move" : "moved " + moved + " file(s)";
            }
        };
    }

    /** MySQL/MariaDB: every table starting with {@code prefix} is renamed to {@code wiped<stamp>_<table>}. */
    public static Wiper mysql(String database, String prefix, Connector connector) {
        return new Wiper() {
            @Override
            public String describe() {
                return "MySQL " + database + ", tables " + prefix + "*";
            }

            private List<String> tables() throws SQLException {
                if (prefix.isEmpty()) throw new SQLException("no table prefix: refusing to rename every table in " + database);
                List<String> out = new ArrayList<>();
                try (Connection c = connector.open(); Statement s = c.createStatement();
                     ResultSet r = s.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()")) {
                    while (r.next()) {
                        String name = r.getString(1);
                        if (name.startsWith(prefix) && !name.startsWith("wiped")) out.add(name);
                    }
                }
                return out;
            }

            @Override
            public String preview() throws SQLException {
                List<String> tables = tables();
                return database + " reached, " + tables.size() + " tables to rename: " + String.join(", ", tables);
            }

            @Override
            public String wipe(Path backup, LocalDateTime now) throws Exception {
                String stamp = "wiped" + TABLE_STAMP.format(now) + "_";
                Map<String, String> renames = new LinkedHashMap<>();
                for (String table : tables()) {
                    String to = stamp + table;
                    if (to.length() > 64) throw new SQLException("table name " + to + " would be too long for MySQL");
                    renames.put(table, to);
                }
                if (renames.isEmpty()) return "no " + prefix + "* tables, nothing to rename";
                StringBuilder restore = new StringBuilder("-- Undo the data wipe of " + WHEN.format(now) + " in " + database
                        + ": drop the new (empty) tables, then rename these back.\n");
                StringBuilder sql = new StringBuilder("RENAME TABLE ");
                boolean first = true;
                for (Map.Entry<String, String> e : renames.entrySet()) {
                    restore.append("DROP TABLE IF EXISTS ").append(quote(e.getKey())).append(";\n");
                    restore.append("RENAME TABLE ").append(quote(e.getValue())).append(" TO ").append(quote(e.getKey())).append(";\n");
                    if (!first) sql.append(", ");
                    sql.append(quote(e.getKey())).append(" TO ").append(quote(e.getValue()));
                    first = false;
                }
                Files.createDirectories(backup);
                Files.writeString(backup.resolve("restore-mysql.sql"), restore, StandardCharsets.UTF_8);
                try (Connection c = connector.open(); Statement s = c.createStatement()) {
                    s.execute(sql.toString()); // one statement: MySQL renames all of them or none
                }
                return "renamed " + renames.size() + " tables to " + stamp + "*";
            }
        };
    }

    static String quote(String identifier) {
        return "`" + identifier.replace("`", "``") + "`";
    }

    // ---------------------------------------------------------------- the plugin's side

    private final Plugin plugin;
    private final Wiper wiper;

    public DataWipe(Plugin plugin, Wiper wiper) {
        this.plugin = plugin;
        this.wiper = wiper;
    }

    private Path stateFile() {
        return plugin.getDataFolder().toPath().resolve(STATE_FILE);
    }

    /** Call in onEnable right before the database is opened. Wipes when armed; true when it did. Never throws. */
    public boolean atStartup() {
        return atStartup(plugin.getName(), plugin.getDataFolder().toPath(), wiper, LocalDateTime.now(), plugin.getLogger());
    }

    static boolean atStartup(String name, Path dataFolder, Wiper wiper, LocalDateTime now, java.util.logging.Logger log) {
        Path stateFile = dataFolder.resolve(STATE_FILE);
        State state = State.read(stateFile);
        if (!state.armed()) return false;
        log.warning("DATA WIPE armed (by " + state.armedBy() + " at " + state.armedAt() + "): wiping " + name + "'s data now ("
                + wiper.describe() + ").");
        Path backup = dataFolder.resolve(BACKUPS).resolve(FOLDER.format(now));
        try {
            String done = wiper.wipe(backup, now);
            String result = "OK: " + done + ". Backup: " + dataFolder.relativize(backup);
            new State(false, "", "", WHEN.format(now), result).write(stateFile);
            log.warning("DATA WIPE of " + name + " done. " + result);
            return true;
        } catch (Throwable e) {
            String result = "FAILED at " + WHEN.format(now) + ": " + e.getMessage();
            log.severe("DATA WIPE of " + name + " " + result + " - nothing was wiped, still armed (wipedata cancel stops it).");
            try {
                new State(true, state.armedAt(), state.armedBy(), state.lastWipe(), result).write(stateFile);
            } catch (IOException ignored) {
                // the old file still says armed
            }
            return false;
        }
    }

    /** {@code wipedata [test|status|cancel]} under the plugin's admin command, owner only. */
    public LiteralArgumentBuilder<CommandSourceStack> brigadier() {
        return Commands.literal("wipedata")
                .requires(source -> isOwner(source.getSender()))
                .executes(ctx -> run(ctx.getSource().getSender(), ""))
                .then(Commands.literal("test").executes(ctx -> run(ctx.getSource().getSender(), "test")))
                .then(Commands.literal("status").executes(ctx -> run(ctx.getSource().getSender(), "status")))
                .then(Commands.literal("cancel").executes(ctx -> run(ctx.getSource().getSender(), "cancel")));
    }

    /** {@code wipedata <sub>}; for plugins without Brigadier. Refuses anyone but the owner. */
    public int run(CommandSender sender, String sub) {
        if (!isOwner(sender) || !(sender instanceof Player player)) {
            plugin.getLogger().warning(sender.getName() + " tried wipedata - refused, it's for the owner's account only (not the console).");
            return 0;
        }
        State state = State.read(stateFile());
        switch (sub.toLowerCase(Locale.ROOT)) {
            case "" -> {
                if (state.armed()) {
                    say(player, NamedTextColor.RED, plugin.getName() + "'s wipe is already ARMED (" + state.armedAt() + "). Cancel with wipedata cancel.");
                } else {
                    player.openInventory(new Menu(this, false).getInventory());
                }
            }
            case "cancel" -> {
                if (!state.armed()) {
                    say(player, NamedTextColor.GRAY, plugin.getName() + "'s wipe isn't armed. Nothing to cancel.");
                } else if (write(player, state.disarm())) {
                    plugin.getLogger().warning("DATA WIPE of " + plugin.getName() + " cancelled by " + player.getName() + ".");
                    say(player, NamedTextColor.GREEN, plugin.getName() + "'s wipe cancelled. Nothing will be wiped.");
                }
            }
            case "status" -> status(player, state);
            case "test" -> {
                say(player, NamedTextColor.GRAY, "Dry run for " + plugin.getName() + " (nothing is changed)...");
                Bukkit.getAsyncScheduler().runNow(plugin, t -> {
                    String line;
                    boolean ok;
                    try {
                        line = wiper.preview();
                        ok = true;
                    } catch (Exception e) {
                        line = "can't reach it: " + e.getMessage();
                        ok = false;
                    }
                    String text = (ok ? "OK " : "FAIL ") + plugin.getName() + ": " + line;
                    plugin.getLogger().info("wipedata test: " + text);
                    boolean green = ok;
                    onPlayer(player, () -> say(player, green ? NamedTextColor.GREEN : NamedTextColor.RED, text));
                });
            }
            default -> say(player, NamedTextColor.GRAY, "wipedata, wipedata test, wipedata status, wipedata cancel");
        }
        return 1;
    }

    private void status(Player player, State state) {
        if (state.armed()) {
            say(player, NamedTextColor.RED, plugin.getName() + "'s wipe is ARMED (by " + state.armedBy() + " at " + state.armedAt()
                    + "): it runs the next time " + plugin.getName() + " starts.");
        } else {
            say(player, NamedTextColor.GRAY, plugin.getName() + "'s wipe isn't armed.");
        }
        if (!state.lastResult().isEmpty()) say(player, NamedTextColor.GRAY, "Last: " + state.lastResult());
    }

    private void onPlayer(Player player, Runnable task) {
        player.getScheduler().run(plugin, t -> task.run(), null);
    }

    // ---------------------------------------------------------------- the two menus

    private static final int SIZE = 27;
    private static final int YES = 11;
    private static final int NO = 15;

    private static final class Menu implements InventoryHolder {
        final DataWipe owner;
        final boolean second;
        private final Inventory inventory;

        Menu(DataWipe owner, boolean second) {
            this.owner = owner;
            this.second = second;
            String name = owner.plugin.getName();
            Component title = second
                    ? Component.text("Are you absolutely sure? This can't be undone!", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                    : Component.text("Confirm wipe", NamedTextColor.DARK_RED, TextDecoration.BOLD);
            inventory = Bukkit.createInventory(this, SIZE, title);
            ItemStack filler = item(Material.BLACK_STAINED_GLASS_PANE, Component.text(" "), List.of());
            for (int i = 0; i < SIZE; i++) inventory.setItem(i, filler);
            List<Component> lore = new ArrayList<>();
            lore.add(line("Wipes " + name + "'s data the next time it starts:", NamedTextColor.GRAY));
            lore.add(line(" - " + owner.wiper.describe(), NamedTextColor.WHITE));
            lore.add(line("Only " + name + ". FemProxy is never touched.", NamedTextColor.GREEN));
            if (second) {
                lore.add(Component.empty());
                lore.add(line("This can't be undone!", NamedTextColor.RED));
                inventory.setItem(YES, item(Material.TNT, Component.text("Are you absolutely sure? This can't be undone!",
                        NamedTextColor.DARK_RED, TextDecoration.BOLD), lore));
            } else {
                inventory.setItem(YES, item(Material.RED_CONCRETE, Component.text("Confirm wipe of " + name, NamedTextColor.RED, TextDecoration.BOLD), lore));
            }
            inventory.setItem(NO, item(Material.LIME_CONCRETE, Component.text("Cancel - wipe nothing", NamedTextColor.GREEN, TextDecoration.BOLD), List.of()));
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }

        private static Component line(String text, NamedTextColor color) {
            return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
        }

        private static ItemStack item(Material material, Component name, List<Component> lore) {
            ItemStack item = new ItemStack(material);
            item.editMeta(meta -> {
                meta.displayName(name.decoration(TextDecoration.ITALIC, false));
                meta.lore(lore);
            });
            return item;
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Menu menu && menu.owner == this) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Menu menu) || menu.owner != this) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!isOwner(player)) { // can't happen (only the owner can open it), checked anyway
            onPlayer(player, player::closeInventory);
            return;
        }
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        if (slot == NO) {
            onPlayer(player, () -> {
                player.closeInventory();
                say(player, NamedTextColor.GREEN, "Cancelled. Nothing will be wiped.");
            });
        } else if (slot == YES && !menu.second) {
            onPlayer(player, () -> {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.5f);
                player.openInventory(new Menu(this, true).getInventory());
            });
        } else if (slot == YES) {
            State armed = State.read(stateFile()).arm(LocalDateTime.now(), player.getName() + " (" + player.getUniqueId() + ")");
            onPlayer(player, () -> {
                player.closeInventory();
                if (!write(player, armed)) return;
                plugin.getLogger().warning("DATA WIPE of " + plugin.getName() + " ARMED by " + player.getName()
                        + ": it runs the next time " + plugin.getName() + " starts. wipedata cancel stops it.");
                player.playSound(player.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 1f);
                say(player, NamedTextColor.RED, plugin.getName() + "'s WIPE IS ARMED: its data is wiped the next time it starts. "
                        + "wipedata cancel stops it before then.");
            });
        }
    }

    /** Reminds the owner on join while it's armed. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (!isOwner(event.getPlayer())) return;
        State state = State.read(stateFile());
        if (state.armed()) status(event.getPlayer(), state);
    }

    private boolean write(Player player, State state) {
        try {
            state.write(stateFile());
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("Couldn't write " + STATE_FILE + ": " + e);
            say(player, NamedTextColor.RED, "Couldn't write " + STATE_FILE + " - nothing changed. See the console.");
            return false;
        }
    }

    private void say(CommandSender to, NamedTextColor color, String text) {
        to.sendMessage(Component.text("[" + plugin.getName() + " wipe] ", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                .append(Component.text(text, color).decoration(TextDecoration.BOLD, false)));
    }
}
