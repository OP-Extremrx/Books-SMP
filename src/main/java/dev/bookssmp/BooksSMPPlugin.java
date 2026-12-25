package dev.bookssmp;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class BooksSMPPlugin extends JavaPlugin {
    final Set<UUID> shuffling = new HashSet<>();
    private YamlConfiguration books;
    private OwnershipManager storage;
    private BookManager manager;
    private final CooldownManager cooldowns = new CooldownManager();
    private int ticks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "books.yml").exists()) saveResource("books.yml", false);
        reloadAll();
        storage = new OwnershipManager(this);
        manager = new BookManager(this);
        BookAbilityListener abilities = new BookAbilityListener(this);
        getServer().getPluginManager().registerEvents(abilities, this);
        getServer().getPluginManager().registerEvents(new BookListener(this), this);
        BooksCommand command = new BooksCommand(this);
        for (String name : List.of("books", "shufflebooks")) {
            getCommand(name).setExecutor(command);
            getCommand(name).setTabCompleter(command);
        }
        // HUD every 10 ticks; passives, purge and pending delivery every 20
        getServer().getScheduler().runTaskTimer(this, () -> abilities.tick(++ticks % 2 == 0), 20L, 10L);
    }

    @Override
    public void onDisable() {
        if (storage != null) storage.save();
    }

    void reloadAll() {
        reloadConfig();
        books = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "books.yml"));
    }

    void startShuffle(Player p) {
        if (shuffling.add(p.getUniqueId())) new ShuffleTask(this, p).runTaskTimer(this, 0L, 1L);
    }

    OwnershipManager storage() { return storage; }
    BookManager manager() { return manager; }
    CooldownManager cooldowns() { return cooldowns; }

    boolean allowDuplicates() { return getConfig().getBoolean("allow-duplicates"); }
    boolean disabledIn(Player p) { return getConfig().getStringList("disabled-worlds").contains(p.getWorld().getName()); }

    String bookName(BookType t) { return books.getString(t.name() + ".name", t.name()); }
    private String slot(BookType t, boolean sneak) { return t.name() + (sneak ? ".secondary." : ".primary."); }
    String ability(BookType t, boolean sneak) { return books.getString(slot(t, sneak) + "name", "Ability"); }
    double stat(BookType t, boolean sneak, String key) { return books.getDouble(slot(t, sneak) + key); }

    List<Component> lore(BookType t) {
        return List.of(
            line("Passive: " + books.getString(t.name() + ".passive", ""), NamedTextColor.GRAY),
            line("Right-click: " + ability(t, false) + " (" + (int) stat(t, false, "cooldown") + "s)", NamedTextColor.WHITE),
            line("Sneak + Right-click: " + ability(t, true) + " (" + (int) stat(t, true, "cooldown") + "s)", NamedTextColor.WHITE));
    }

    static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    static void msg(CommandSender to, String text) {
        to.sendMessage(Component.text("[BooksSMP] ", NamedTextColor.GOLD).append(Component.text(text, NamedTextColor.GRAY)));
    }
}
