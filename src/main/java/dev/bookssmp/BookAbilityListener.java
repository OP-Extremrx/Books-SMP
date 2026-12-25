package dev.bookssmp;

import dev.bookssmp.OwnershipManager.Book;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

public final class BookAbilityListener implements Listener {
    private final BooksSMPPlugin plugin;
    // Protection check: an ability's side effects apply only if its damage event survives all other plugins
    private UUID probing;
    private boolean landed;

    BookAbilityListener(BooksSMPPlugin plugin) { this.plugin = plugin; }

    // Not ignoreCancelled: right-click air arrives pre-cancelled
    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        Action action = e.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (!plugin.manager().isBook(e.getItem())) return;
        Block block = e.getClickedBlock();
        if (block != null) {
            boolean display = block.getType() == Material.DECORATED_POT || block.getType().name().endsWith("_SHELF");
            if (display && !plugin.getConfig().getBoolean("protection.block-displays")) return;
            if (!display && block.getState() instanceof TileState && !p.isSneaking()) return; // open chests normally
        }
        boolean denied = e.useItemInHand() == Event.Result.DENY;
        e.setCancelled(true);
        if (denied || (e.getHand() == EquipmentSlot.OFF_HAND
                && plugin.manager().isBook(p.getInventory().getItemInMainHand()))) return;
        Book book = plugin.manager().usable(p, e.getItem());
        if (book != null) cast(p, book.type, p.isSneaking());
    }

    private void cast(Player p, BookType t, boolean sneak) {
        if (plugin.disabledIn(p)) {
            bar(p, "Books are disabled in this world", t);
            return;
        }
        long left = plugin.cooldowns().left(p.getUniqueId(), t, sneak);
        if (left > 0) {
            bar(p, plugin.ability(t, sneak) + " ready in " + left + "s", t);
            return;
        }
        double power = plugin.stat(t, sneak, "power");
        double range = plugin.stat(t, sneak, "range");
        if (sneak ? secondary(p, t, power, range) : primary(p, t, power, range)) {
            plugin.cooldowns().start(p.getUniqueId(), t, sneak, plugin.stat(t, sneak, "cooldown"));
            bar(p, plugin.ability(t, sneak) + "!", t);
        } else {
            bar(p, "No valid target", t);
        }
    }

    private boolean primary(Player p, BookType t, double power, double range) {
        switch (t) {
            case CRIMSON -> {
                Vector look = p.getEyeLocation().getDirection();
                for (LivingEntity v : near(p, range)) {
                    Vector to = v.getLocation().add(0, 1, 0).subtract(p.getEyeLocation()).toVector();
                    if (to.lengthSquared() > 0.01 && look.angle(to) < 0.7f && hit(p, v, power)) v.setFireTicks(80);
                }
                for (double d = 1; d <= range; d++)
                    p.getWorld().spawnParticle(Particle.FLAME, p.getEyeLocation().add(look.clone().multiply(d)),
                        12, d * 0.15, d * 0.1, d * 0.15, 0.02);
                sound(p, Sound.ENTITY_BLAZE_SHOOT);
            }
            case COBALT -> {
                Vector dir = p.getLocation().getDirection();
                Vector v = dir.clone().multiply(power);
                v.setY(Math.max(dir.getY() * power * 0.6, 0.25));
                p.setVelocity(v);
                p.getWorld().spawnParticle(Particle.SPLASH, p.getLocation(), 80, 0.6, 0.4, 0.6);
                sound(p, Sound.ITEM_TRIDENT_RIPTIDE_1);
            }
            case EMERALD -> {
                effect(p, PotionEffectType.ABSORPTION, 160, 1);
                effect(p, PotionEffectType.RESISTANCE, 120, 0);
                ring(p, Particle.HAPPY_VILLAGER, 1.5);
                sound(p, Sound.ITEM_SHIELD_BLOCK);
            }
            case AMETHYST -> {
                return blink(p, range);
            }
            case SOLAR -> {
                for (LivingEntity v : near(p, range)) {
                    if (!hit(p, v, power)) continue;
                    v.setVelocity(away(p, v).multiply(1.0).setY(0.4));
                    effect(v, PotionEffectType.GLOWING, 100, 0);
                }
                for (double r = 1.5; r <= range; r += 1.5) ring(p, Particle.END_ROD, r);
                sound(p, Sound.BLOCK_BEACON_ACTIVATE);
            }
            case OBSIDIAN -> {
                LivingEntity v = target(p, range);
                if (v == null || !hit(p, v, power)) return false;
                p.heal(power * 0.75);
                trail(p, v, Particle.SOUL);
                sound(p, Sound.ENTITY_WITHER_SHOOT);
            }
            case AETHER -> {
                p.setVelocity(p.getVelocity().setY(power));
                p.setFallDistance(0);
                effect(p, PotionEffectType.SLOW_FALLING, 100, 0);
                p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 50, 0.5, 0.2, 0.5, 0.05);
                sound(p, Sound.ENTITY_BREEZE_SHOOT);
            }
        }
        return true;
    }

    private boolean secondary(Player p, BookType t, double power, double range) {
        switch (t) {
            case CRIMSON -> {
                effect(p, PotionEffectType.STRENGTH, 120, 0);
                ring(p, Particle.FLAME, 2);
                sound(p, Sound.ENTITY_BLAZE_SHOOT);
            }
            case COBALT -> {
                for (LivingEntity v : near(p, range)) {
                    if (!hit(p, v, power)) continue;
                    v.setVelocity(away(p, v).multiply(1.4).setY(0.45));
                    effect(v, PotionEffectType.SLOWNESS, 60, 1);
                }
                ring(p, Particle.SPLASH, range / 2);
                sound(p, Sound.ITEM_TRIDENT_RIPTIDE_1);
            }
            case EMERALD -> {
                for (LivingEntity v : near(p, range))
                    if (hit(p, v, power)) effect(v, PotionEffectType.SLOWNESS, 70, 3);
                ring(p, Particle.HAPPY_VILLAGER, range);
                sound(p, Sound.ITEM_SHIELD_BLOCK);
            }
            case AMETHYST -> {
                LivingEntity v = target(p, range);
                if (v == null || !hit(p, v, power)) return false;
                effect(v, PotionEffectType.DARKNESS, 100, 0);
                effect(v, PotionEffectType.GLOWING, 160, 0);
                trail(p, v, Particle.REVERSE_PORTAL);
                sound(p, Sound.ENTITY_ENDERMAN_TELEPORT);
            }
            case SOLAR -> {
                effect(p, PotionEffectType.RESISTANCE, 80, 1);
                p.heal(power);
                ring(p, Particle.TOTEM_OF_UNDYING, 1.2);
                sound(p, Sound.BLOCK_BEACON_ACTIVATE);
            }
            case OBSIDIAN -> {
                LivingEntity v = target(p, range);
                if (v == null || !hit(p, v, power)) return false;
                v.setVelocity(away(p, v).multiply(-1.3).setY(0.35));
                effect(v, PotionEffectType.WITHER, 60, 0);
                trail(p, v, Particle.SOUL);
                sound(p, Sound.ENTITY_WITHER_SHOOT);
            }
            case AETHER -> {
                for (LivingEntity v : near(p, range))
                    if (hit(p, v, power)) v.setVelocity(away(p, v).multiply(0.5).setY(1.0));
                ring(p, Particle.CLOUD, range / 2);
                sound(p, Sound.ENTITY_BREEZE_SHOOT);
            }
        }
        return true;
    }

    /** Called every 10 ticks; second = true every 20. */
    void tick(boolean second) {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (second) {
                plugin.manager().purge(p);
                plugin.manager().deliver(p);
                if (!plugin.disabledIn(p) && !p.isDead())
                    for (Book b : plugin.manager().active(p)) passive(p, b.type);
            }
            Book held = plugin.manager().held(p);
            if (held == null || !plugin.storage().hud(p.getUniqueId()) || plugin.shuffling.contains(p.getUniqueId())) continue;
            bar(p, status(p, held.type, false) + "  |  " + status(p, held.type, true), held.type);
        }
    }

    private String status(Player p, BookType t, boolean sneak) {
        long left = plugin.cooldowns().left(p.getUniqueId(), t, sneak);
        return plugin.ability(t, sneak) + " " + (left == 0 ? "READY" : left + "s");
    }

    private void passive(Player p, BookType t) {
        switch (t) {
            case CRIMSON -> effect(p, PotionEffectType.FIRE_RESISTANCE, 60, 0);
            case COBALT -> {
                effect(p, PotionEffectType.DOLPHINS_GRACE, 60, 0);
                effect(p, PotionEffectType.WATER_BREATHING, 60, 0);
            }
            case EMERALD -> {
                // don't refresh an active regen, or its heal timer restarts
                if (p.getHealth() < 10 && !p.hasPotionEffect(PotionEffectType.REGENERATION))
                    effect(p, PotionEffectType.REGENERATION, 100, 0);
            }
            case AMETHYST -> effect(p, PotionEffectType.NIGHT_VISION, 300, 0); // flickers under 200
            case SOLAR -> {
                p.removePotionEffect(PotionEffectType.WITHER);
                p.removePotionEffect(PotionEffectType.BLINDNESS);
                p.removePotionEffect(PotionEffectType.DARKNESS);
            }
            case OBSIDIAN, AETHER -> { } // event driven, see onHit / onFall
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (e.getEntity().getUniqueId().equals(probing)) landed = true;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || plugin.disabledIn(p)) return;
        for (Book b : plugin.manager().active(p)) {
            if (b.type == BookType.CRIMSON) v.setFireTicks(Math.max(v.getFireTicks(), 40));
            if (b.type == BookType.OBSIDIAN) p.heal(e.getFinalDamage() * 0.15);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && e.getEntity() instanceof Player p && !plugin.disabledIn(p)
                && plugin.manager().active(p).stream().anyMatch(b -> b.type == BookType.AETHER)) e.setCancelled(true);
    }

    private boolean hit(Player source, LivingEntity victim, double damage) {
        probing = victim.getUniqueId();
        landed = false;
        victim.damage(Math.max(0.5, damage), DamageSource.builder(DamageType.MAGIC)
            .withCausingEntity(source).withDirectEntity(source).build());
        probing = null;
        return landed;
    }

    private List<LivingEntity> near(Player p, double range) {
        return p.getNearbyEntities(range, range, range).stream()
            .filter(en -> en instanceof LivingEntity && !(en instanceof ArmorStand) && p.hasLineOfSight(en)
                && en.getLocation().distanceSquared(p.getLocation()) <= range * range)
            .map(en -> (LivingEntity) en).toList();
    }

    private LivingEntity target(Player p, double range) {
        RayTraceResult r = p.getWorld().rayTrace(p.getEyeLocation(), p.getEyeLocation().getDirection(), range,
            FluidCollisionMode.NEVER, true, 0.4,
            en -> en instanceof LivingEntity && !(en instanceof ArmorStand) && !en.equals(p));
        return r != null && r.getHitEntity() instanceof LivingEntity v ? v : null;
    }

    /** Stops before the first solid block, so it can't pass through walls or claims' borders blindly. */
    private boolean blink(Player p, double range) {
        Vector dir = p.getEyeLocation().getDirection();
        Location best = null;
        for (double d = 0.5; d <= range; d += 0.5) {
            Location l = p.getLocation().add(dir.clone().multiply(d));
            if (!l.getBlock().isPassable() || !l.clone().add(0, 1, 0).getBlock().isPassable()
                    || !l.getWorld().getWorldBorder().isInside(l)) break;
            best = l;
        }
        if (best == null) return false;
        Location from = p.getLocation();
        if (!p.teleport(best, PlayerTeleportEvent.TeleportCause.PLUGIN)) return false;
        p.setFallDistance(0);
        from.getWorld().spawnParticle(Particle.REVERSE_PORTAL, from.add(0, 1, 0), 40, 0.3, 0.6, 0.3);
        sound(p, Sound.ENTITY_ENDERMAN_TELEPORT);
        return true;
    }

    // Horizontal unit vector source -> victim; zero-safe (normalizing zero gives NaN)
    private static Vector away(Player p, LivingEntity v) {
        Vector d = v.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
        return d.lengthSquared() < 0.01 ? new Vector() : d.normalize();
    }

    private static void effect(LivingEntity e, PotionEffectType type, int ticks, int amplifier) {
        e.addPotionEffect(new PotionEffect(type, ticks, amplifier, true, false, true));
    }

    private static void ring(Player p, Particle particle, double radius) {
        for (int i = 0; i < 32; i++) {
            double a = Math.PI * 2 * i / 32;
            p.getWorld().spawnParticle(particle,
                p.getLocation().add(Math.cos(a) * radius, 0.4, Math.sin(a) * radius), 1, 0, 0, 0, 0);
        }
    }

    private static void trail(Player p, LivingEntity v, Particle particle) {
        Location from = p.getEyeLocation().subtract(0, 0.3, 0);
        Vector step = v.getLocation().add(0, 1, 0).toVector().subtract(from.toVector()).multiply(1.0 / 20);
        for (int i = 0; i < 20; i++) p.getWorld().spawnParticle(particle, from.add(step), 1, 0, 0, 0, 0);
    }

    private static void sound(Player p, Sound s) { p.getWorld().playSound(p.getLocation(), s, 1f, 1f); }

    private static void bar(Player p, String text, BookType t) {
        p.sendActionBar(Component.text(t.name() + " ▸ ", t.textColor()).append(Component.text(text, NamedTextColor.WHITE)));
    }
}
