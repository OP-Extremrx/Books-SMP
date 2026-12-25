package dev.bookssmp;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Server registry (players.yml). A book item is valid only while its UUID is listed here. */
public final class OwnershipManager {
    public static final class Book {
        final UUID id;
        final BookType type;
        UUID owner;
        boolean pending; // owed to the owner, not yet in their inventory

        Book(UUID id, BookType type, UUID owner, boolean pending) {
            this.id = id;
            this.type = type;
            this.owner = owner;
            this.pending = pending;
        }
    }

    private final BooksSMPPlugin plugin;
    private final File file;
    private final YamlConfiguration yml;
    private final Map<UUID, Book> books = new LinkedHashMap<>();

    OwnershipManager(BooksSMPPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "players.yml");
        yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection s = yml.getConfigurationSection("books");
        if (s == null) return;
        for (String key : s.getKeys(false)) {
            BookType type = BookType.parse(s.getString(key + ".type", ""));
            String owner = s.getString(key + ".owner");
            if (type == null || owner == null) continue;
            UUID id = UUID.fromString(key);
            books.put(id, new Book(id, type, UUID.fromString(owner), s.getBoolean(key + ".pending")));
        }
    }

    Book get(UUID id) { return books.get(id); }
    List<Book> all() { return new ArrayList<>(books.values()); }
    List<Book> ownedBy(UUID owner) { return books.values().stream().filter(b -> b.owner.equals(owner)).toList(); }

    boolean typeTakenByOther(BookType type, UUID player) {
        return books.values().stream().anyMatch(b -> b.type == type && !b.owner.equals(player));
    }

    void create(BookType type, UUID owner) {
        UUID id = UUID.randomUUID();
        books.put(id, new Book(id, type, owner, true));
        save();
    }

    void removeOwner(UUID owner) {
        if (books.values().removeIf(b -> b.owner.equals(owner))) save();
    }

    boolean assigned(UUID p) { return yml.getBoolean("players." + p + ".assigned"); }
    void setAssigned(UUID p, boolean v) { yml.set("players." + p + ".assigned", v); save(); }
    boolean hud(UUID p) { return yml.getBoolean("players." + p + ".hud", true); }
    void setHud(UUID p, boolean v) { yml.set("players." + p + ".hud", v); save(); }
    String name(UUID p) { return yml.getString("players." + p + ".name", p.toString()); }
    void setName(UUID p, String name) { yml.set("players." + p + ".name", name); save(); }

    List<UUID> knownPlayers() {
        ConfigurationSection s = yml.getConfigurationSection("players");
        return s == null ? List.of() : s.getKeys(false).stream().map(UUID::fromString).toList();
    }

    void save() {
        yml.set("books", null);
        for (Book b : books.values()) {
            yml.set("books." + b.id + ".type", b.type.name());
            yml.set("books." + b.id + ".owner", b.owner.toString());
            yml.set("books." + b.id + ".pending", b.pending);
        }
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save players.yml: " + e.getMessage());
        }
    }
}
