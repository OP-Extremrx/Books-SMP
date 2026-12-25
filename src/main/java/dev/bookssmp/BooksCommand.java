package dev.bookssmp;

import dev.bookssmp.OwnershipManager.Book;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

public final class BooksCommand implements TabExecutor {
    private static final Map<String, String> SUBS = Map.of(
        "give", "bookssmp.admin.give", "revoke", "bookssmp.admin.revoke", "info", "bookssmp.use",
        "reload", "bookssmp.admin.reload", "list", "bookssmp.admin.list", "togglehud", "bookssmp.use");
    private final BooksSMPPlugin plugin;

    BooksCommand(BooksSMPPlugin plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (cmd.getName().equalsIgnoreCase("shufflebooks")) {
            shuffle(s, a.length > 0 && a[0].equalsIgnoreCase("--offline"));
            return true;
        }
        String sub = a.length == 0 ? "info" : a[0].toLowerCase(Locale.ROOT);
        if (!SUBS.containsKey(sub)) return false;
        if (!s.hasPermission(SUBS.get(sub))) {
            BooksSMPPlugin.msg(s, "No permission.");
            return true;
        }
        switch (sub) {
            case "give" -> give(s, a);
            case "revoke" -> revoke(s, a);
            case "reload" -> {
                plugin.reloadAll();
                BooksSMPPlugin.msg(s, "Reloaded.");
            }
            case "list" -> list(s);
            case "info", "togglehud" -> {
                if (!(s instanceof Player p)) {
                    BooksSMPPlugin.msg(s, "Players only.");
                } else if (sub.equals("info")) {
                    info(p);
                } else {
                    boolean on = !plugin.storage().hud(p.getUniqueId());
                    plugin.storage().setHud(p.getUniqueId(), on);
                    BooksSMPPlugin.msg(p, "HUD " + (on ? "on." : "off."));
                }
            }
            default -> { }
        }
        return true;
    }

    private void shuffle(CommandSender s, boolean offline) {
        int count = 0;
        // Revoke everyone first so unique-types sees a free pool
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            plugin.manager().revoke(p.getUniqueId());
            plugin.storage().setAssigned(p.getUniqueId(), false);
        }
        if (offline) {
            for (UUID u : plugin.storage().knownPlayers()) {
                if (plugin.getServer().getPlayer(u) != null) continue;
                plugin.manager().revoke(u);
                plugin.storage().setAssigned(u, false);
            }
        }
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            plugin.startShuffle(p);
            count++;
        }
        BooksSMPPlugin.msg(s, "Shuffling " + count + " online player(s)" + (offline ? "; offline players re-roll on join." : "."));
    }

    private void give(CommandSender s, String[] a) {
        Player p = a.length == 3 ? plugin.getServer().getPlayerExact(a[1]) : null;
        if (p == null) {
            BooksSMPPlugin.msg(s, "Usage: /books give <online player> <book|random>");
            return;
        }
        BookType t = a[2].equalsIgnoreCase("random") ? plugin.manager().roll(p.getUniqueId()) : BookType.parse(a[2]);
        if (t != null && plugin.manager().grant(p, t)) BooksSMPPlugin.msg(s, "Gave " + plugin.bookName(t) + " to " + p.getName());
        else BooksSMPPlugin.msg(s, "Unknown book, or that type is already taken.");
    }

    private void revoke(CommandSender s, String[] a) {
        UUID u = a.length != 2 ? null : plugin.storage().knownPlayers().stream()
            .filter(id -> plugin.storage().name(id).equalsIgnoreCase(a[1])).findFirst().orElse(null);
        if (u == null) {
            BooksSMPPlugin.msg(s, "Usage: /books revoke <known player>");
            return;
        }
        plugin.manager().revoke(u);
        plugin.storage().setAssigned(u, true); // stays bookless on rejoin
        BooksSMPPlugin.msg(s, "Revoked books from " + a[1]);
    }

    private void info(Player p) {
        List<Book> owned = plugin.storage().ownedBy(p.getUniqueId());
        if (owned.isEmpty()) BooksSMPPlugin.msg(p, "You don't own a book.");
        for (Book b : owned) {
            p.sendMessage(BooksSMPPlugin.line(plugin.bookName(b.type), b.type.textColor()));
            plugin.lore(b.type).forEach(p::sendMessage);
            BooksSMPPlugin.msg(p, "Cooldowns: " + plugin.cooldowns().left(p.getUniqueId(), b.type, false) + "s / "
                + plugin.cooldowns().left(p.getUniqueId(), b.type, true) + "s");
        }
    }

    private void list(CommandSender s) {
        Map<UUID, String> holders = plugin.storage().all().stream().collect(Collectors.groupingBy(
            b -> b.owner, Collectors.mapping(b -> b.type.name(), Collectors.joining(", "))));
        if (holders.isEmpty()) BooksSMPPlugin.msg(s, "No books assigned.");
        holders.forEach((u, types) -> BooksSMPPlugin.msg(s, plugin.storage().name(u) + ": " + types));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        Stream<String> options = Stream.empty();
        if (cmd.getName().equalsIgnoreCase("shufflebooks")) {
            if (a.length == 1) options = Stream.of("--offline");
        } else if (a.length == 1) {
            options = SUBS.keySet().stream().filter(k -> s.hasPermission(SUBS.get(k))).sorted();
        } else if (a.length == 2 && a[0].equalsIgnoreCase("give") && s.hasPermission(SUBS.get("give"))) {
            options = plugin.getServer().getOnlinePlayers().stream().map(Player::getName);
        } else if (a.length == 2 && a[0].equalsIgnoreCase("revoke") && s.hasPermission(SUBS.get("revoke"))) {
            options = plugin.storage().knownPlayers().stream().map(plugin.storage()::name);
        } else if (a.length == 3 && a[0].equalsIgnoreCase("give") && s.hasPermission(SUBS.get("give"))) {
            options = Stream.concat(Stream.of("random"), Arrays.stream(BookType.values()).map(BookType::id));
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        return options.filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
