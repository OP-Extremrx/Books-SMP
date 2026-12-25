package dev.bookssmp;

import dev.bookssmp.OwnershipManager.Book;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

public final class BookManager {
    private final BooksSMPPlugin plugin;
    private final NamespacedKey typeKey; // PDC bookssmp:book_type
    private final NamespacedKey idKey;   // PDC bookssmp:book_id

    BookManager(BooksSMPPlugin plugin) {
        this.plugin = plugin;
        typeKey = new NamespacedKey(plugin, "book_type");
        idKey = new NamespacedKey(plugin, "book_id");
    }

    UUID idOf(ItemStack s) {
        if (s == null || !s.hasItemMeta()) return null;
        String v = s.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
        return v == null ? null : UUID.fromString(v);
    }

    boolean isBook(ItemStack s) { return idOf(s) != null; }

    ItemStack create(Book b) {
        ItemStack s = new ItemStack(Material.PAPER);
        ItemMeta m = s.getItemMeta();
        m.displayName(BooksSMPPlugin.line(plugin.bookName(b.type), b.type.textColor()).decorate(TextDecoration.BOLD));
        m.lore(plugin.lore(b.type));
        m.setItemModel(b.type.model());
        m.setMaxStackSize(1);
        m.setEnchantmentGlintOverride(true);
        m.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, b.type.name());
        m.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, b.id.toString());
        s.setItemMeta(m);
        return s;
    }

    /** Registry entry this player may use through this stack, else null. */
    Book usable(Player p, ItemStack s) {
        UUID id = idOf(s);
        Book b = id == null ? null : plugin.storage().get(id);
        if (b == null) return null;
        return plugin.allowDuplicates() || b.owner.equals(p.getUniqueId()) ? b : null;
    }

    Book held(Player p) {
        Book b = usable(p, p.getInventory().getItemInMainHand());
        return b != null ? b : usable(p, p.getInventory().getItemInOffHand());
    }

    /** Books whose passives apply right now. */
    List<Book> active(Player p) {
        List<Book> out = new ArrayList<>();
        if (plugin.getConfig().getString("passive-requires", "HELD").equalsIgnoreCase("INVENTORY")) {
            for (ItemStack s : p.getInventory().getContents()) {
                Book b = usable(p, s);
                if (b != null) out.add(b);
            }
        } else {
            Book b = held(p);
            if (b != null) out.add(b);
        }
        return out;
    }

    BookType roll(UUID player) {
        List<BookType> pool = new ArrayList<>(List.of(BookType.values()));
        if (plugin.getConfig().getBoolean("unique-types"))
            pool.removeIf(t -> plugin.storage().typeTakenByOther(t, player));
        return pool.isEmpty() ? null : pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    boolean grant(Player p, BookType type) {
        UUID u = p.getUniqueId();
        if (plugin.getConfig().getBoolean("unique-types") && plugin.storage().typeTakenByOther(type, u)) return false;
        if (!plugin.allowDuplicates()) revoke(u);
        plugin.storage().create(type, u);
        plugin.storage().setAssigned(u, true);
        deliver(p);
        if (plugin.storage().ownedBy(u).stream().anyMatch(b -> b.pending))
            BooksSMPPlugin.msg(p, "Free an inventory slot to receive your book.");
        return true;
    }

    void deliver(Player p) {
        if (p.isDead()) return;
        boolean changed = false;
        for (Book b : plugin.storage().ownedBy(p.getUniqueId())) {
            if (b.pending && p.getInventory().addItem(create(b)).isEmpty()) {
                b.pending = false;
                changed = true;
            }
        }
        if (changed) plugin.storage().save();
    }

    void revoke(UUID owner) {
        plugin.storage().removeOwner(owner);
        plugin.getServer().getOnlinePlayers().forEach(this::purge);
    }

    /** Removes revoked, foreign and copied books. */
    void purge(Player p) {
        Set<UUID> seen = new HashSet<>();
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack s = inv.getItem(i);
            UUID id = idOf(s);
            if (id == null) continue;
            if (usable(p, s) == null || (!plugin.allowDuplicates() && !seen.add(id))) inv.setItem(i, null);
        }
        ItemStack cursor = p.getItemOnCursor();
        UUID id = idOf(cursor);
        if (id != null && (usable(p, cursor) == null || (!plugin.allowDuplicates() && seen.contains(id))))
            p.setItemOnCursor(null);
    }
}
