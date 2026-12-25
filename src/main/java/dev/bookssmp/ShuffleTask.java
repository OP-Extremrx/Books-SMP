package dev.bookssmp;

import java.time.Duration;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

/** 3.5s slowing roulette. Nothing is saved until the end, so quitting mid-way re-runs it on next join. */
public final class ShuffleTask extends BukkitRunnable {
    private static final int DURATION = 70;
    private final BooksSMPPlugin plugin;
    private final Player player;
    private int tick, next, index;

    ShuffleTask(BooksSMPPlugin plugin, Player player) {
        this.plugin = plugin;
        this.player = player;
    }

    @Override
    public void run() {
        if (!player.isOnline()) {
            finish();
            return;
        }
        if (tick >= DURATION) {
            if (player.isDead()) return; // wait for respawn
            BookType type = plugin.manager().roll(player.getUniqueId());
            if (type != null && plugin.manager().grant(player, type)) {
                show(type, "Your book has chosen you", 2000);
                player.playSound(player, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            } else {
                BooksSMPPlugin.msg(player, "Every book type is already taken.");
            }
            finish();
            return;
        }
        if (tick >= next) {
            BookType type = BookType.values()[index++ % BookType.values().length];
            show(type, "Shuffling...", 600);
            player.sendActionBar(Component.text("◆ " + plugin.bookName(type) + " ◆", type.textColor()));
            player.playSound(player, Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 0.6f + tick / 60f);
            next = tick + 2 + tick / 14;
        }
        tick++;
    }

    private void show(BookType type, String subtitle, int stayMs) {
        player.showTitle(Title.title(
            Component.text(plugin.bookName(type), type.textColor()),
            Component.text(subtitle, NamedTextColor.GRAY),
            Title.Times.times(Duration.ZERO, Duration.ofMillis(stayMs), Duration.ofMillis(200))));
    }

    private void finish() {
        plugin.shuffling.remove(player.getUniqueId());
        cancel();
    }
}
