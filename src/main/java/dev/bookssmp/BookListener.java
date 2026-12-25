package dev.bookssmp;

import dev.bookssmp.OwnershipManager.Book;
import java.util.UUID;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/** Lifecycle and anti-loss / anti-dupe protection. */
public final class BookListener implements Listener {
    private final BooksSMPPlugin plugin;

    BookListener(BooksSMPPlugin plugin) { this.plugin = plugin; }

    private boolean book(ItemStack s) { return plugin.manager().isBook(s); }
    private boolean protect(String key) { return plugin.getConfig().getBoolean("protection." + key); }
    private boolean dropMode() { return plugin.getConfig().getString("death-mode", "KEEP").equalsIgnoreCase("DROP"); }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID u = p.getUniqueId();
        plugin.storage().setName(u, p.getName());
        plugin.manager().purge(p);
        plugin.manager().deliver(p);
        if (plugin.storage().assigned(u) || !plugin.getConfig().getBoolean("assign-on-first-join")) return;
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !plugin.storage().assigned(u)) plugin.startShuffle(p);
        }, 40L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        plugin.getServer().getScheduler().runTask(plugin, () -> plugin.manager().deliver(e.getPlayer()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        if (dropMode()) return;
        e.getDrops().removeIf(s -> {
            if (plugin.manager().usable(e.getEntity(), s) == null) return false;
            e.getItemsToKeep().add(s);
            return true;
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (protect("block-drop") && book(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent e) {
        Item item = e.getEntity();
        if (!book(item.getItemStack())) return;
        item.setInvulnerable(true);
        item.setUnlimitedLifetime(true);
        item.setGlowing(true);
    }

    // Void, despawn or destruction: the book goes back to its owner
    @EventHandler
    public void onRemove(EntityRemoveEvent e) {
        if (!(e.getEntity() instanceof Item item)) return;
        switch (e.getCause()) {
            case OUT_OF_WORLD, DESPAWN, DEATH, EXPLODE -> {
                UUID id = plugin.manager().idOf(item.getItemStack());
                Book b = id == null ? null : plugin.storage().get(id);
                if (b == null) return;
                b.pending = true; // the 1s tick delivers it
                plugin.storage().save();
            }
            default -> { }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        UUID id = plugin.manager().idOf(e.getItem().getItemStack());
        if (id == null) return;
        if (!(e.getEntity() instanceof Player p)) {
            e.setCancelled(true);
            return;
        }
        Book b = plugin.storage().get(id);
        if (b == null) { // revoked
            e.setCancelled(true);
            e.getItem().remove();
            return;
        }
        if (plugin.allowDuplicates() || b.owner.equals(p.getUniqueId())) return;
        int cap = plugin.getConfig().getInt("max-books-per-player", 2);
        if (!dropMode() || plugin.storage().ownedBy(p.getUniqueId()).size() >= cap) {
            e.setCancelled(true);
            return;
        }
        b.owner = p.getUniqueId();
        plugin.storage().save();
        BooksSMPPlugin.msg(p, "You claimed the " + plugin.bookName(b.type) + ".");
    }

    @EventHandler(ignoreCancelled = true)
    public void onHopper(InventoryPickupItemEvent e) {
        if (protect("block-containers") && book(e.getItem().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!protect("block-containers") || !(e.getWhoClicked() instanceof Player p)) return;
        ItemStack current = e.getCurrentItem(), cursor = e.getCursor();
        PlayerInventory inv = p.getInventory();
        ItemStack swapped = e.getHotbarButton() >= 0 ? inv.getItem(e.getHotbarButton())
            : e.getClick() == ClickType.SWAP_OFFHAND ? inv.getItemInOffHand() : null;
        boolean bundled = (bundle(current) && book(cursor)) || (bundle(cursor) && book(current));
        InventoryType top = e.getView().getTopInventory().getType();
        boolean external = top != InventoryType.CRAFTING && top != InventoryType.CREATIVE;
        boolean intoTop = e.getClickedInventory() == e.getView().getTopInventory() && (book(cursor) || book(swapped));
        if (bundled || (external && (intoTop || (e.isShiftClick() && book(current))))) e.setCancelled(true);
    }

    private static boolean bundle(ItemStack s) { return s != null && s.getType().name().endsWith("BUNDLE"); }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        InventoryType top = e.getView().getTopInventory().getType();
        if (!protect("block-containers") || top == InventoryType.CRAFTING || !book(e.getOldCursor())) return;
        int size = e.getView().getTopInventory().getSize();
        if (e.getRawSlots().stream().anyMatch(slot -> slot < size)) e.setCancelled(true);
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack s : e.getInventory().getMatrix())
            if (book(s)) {
                e.getInventory().setResult(null);
                return;
            }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityUse(PlayerInteractEntityEvent e) {
        if (protect("block-displays") && (e.getRightClicked() instanceof ItemFrame || e.getRightClicked() instanceof Allay)
                && book(e.getPlayer().getInventory().getItem(e.getHand()))) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (protect("block-displays") && book(e.getPlayerItem())) e.setCancelled(true);
    }
}
