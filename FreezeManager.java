package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import java.util.*;

/**
 * Real freezing for players (not Slowness): no movement, no camera rotation, no pearls, chorus fruit
 * or movement abilities. Attacking and eating stay possible. The end time is stored in the player
 * data, so logging out and back in never shortens it.
 */
final class FreezeManager implements Listener {
    private final SoulsPlugin plugin;
    private final Map<UUID, Long> until = new HashMap<>();   // online players only
    private final NamespacedKey speedKey, jumpKey;
    private BukkitRunnable task;

    FreezeManager(SoulsPlugin plugin) {
        this.plugin = plugin;
        speedKey = new NamespacedKey(plugin, "freeze_speed");
        jumpKey = new NamespacedKey(plugin, "freeze_jump");
    }

    boolean isFrozen(Player p) {
        Long t = until.get(p.getUniqueId());
        return t != null && t > System.currentTimeMillis();
    }

    /** Freezes a player. A second attempt never stacks; it can only keep the later end time. */
    boolean freeze(Player target, long millis) {
        if (target.isDead() || !target.isOnline() || target.getGameMode() == GameMode.SPECTATOR) return false;
        if (plugin.passives.active(target) == Soul.FROST) return false;       // Absolute Zero
        long end = System.currentTimeMillis() + Math.max(50, millis);
        boolean already = isFrozen(target);
        until.merge(target.getUniqueId(), end, Math::max);
        PlayerData d = plugin.data.get(target.getUniqueId());
        d.frozenUntil = until.get(target.getUniqueId());
        plugin.data.save(d);
        if (!already) apply(target);
        ensureTask();
        return true;
    }

    /** Freezes any living thing. Mobs get maximum slowness for the duration since they have no camera. */
    void freezeEntity(LivingEntity target, long millis) {
        if (target instanceof Player p) { freeze(p, millis); return; }
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, (int) (millis / 50), 6, false, true, true));
    }

    private void apply(Player p) {
        modifier(p, Attribute.MOVEMENT_SPEED, speedKey, true);
        modifier(p, Attribute.JUMP_STRENGTH, jumpKey, true);
        if (p.isInsideVehicle()) p.leaveVehicle();
        p.setSprinting(false);
        if (p.isGliding()) p.setGliding(false);
        p.setVelocity(new org.bukkit.util.Vector());
        p.lockFreezeTicks(false);
        p.setFreezeTicks(p.getMaxFreezeTicks() - 1);      // full ice overlay but never freeze damage
        p.lockFreezeTicks(true);
        plugin.particles.targetHit(p, Soul.FROST);
        plugin.sounds.play(p, "block.glass.break", 1.2f);
        p.sendActionBar(Text.of("&b&lFrozen!"));
    }

    private void modifier(Player p, Attribute attribute, NamespacedKey key, boolean wanted) {
        AttributeInstance inst = p.getAttribute(attribute);
        if (inst == null) return;
        AttributeModifier existing = null;
        for (AttributeModifier m : inst.getModifiers()) if (m.getKey().equals(key)) existing = m;
        if (wanted && existing == null) {
            inst.addTransientModifier(new AttributeModifier(key, -1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
        } else if (!wanted && existing != null) {
            inst.removeModifier(existing);
        }
    }

    /** Restores normal movement immediately. */
    void release(Player p) {
        until.remove(p.getUniqueId());
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.frozenUntil != 0) { d.frozenUntil = 0; plugin.data.save(d); }
        strip(p);
    }

    private void strip(Player p) {
        modifier(p, Attribute.MOVEMENT_SPEED, speedKey, false);
        modifier(p, Attribute.JUMP_STRENGTH, jumpKey, false);
        p.lockFreezeTicks(false);
        p.setFreezeTicks(0);
        // The Frost Soul's own passive keeps its freeze-ticks lock; it re-applies on the next tick.
    }

    /** Plugin shutdown: movement is restored, but the stored end time stays so a restart does not free anyone. */
    void releaseAll() {
        for (UUID id : new ArrayList<>(until.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) strip(p);
        }
        until.clear();
        if (task != null) { task.cancel(); task = null; }
    }

    private void ensureTask() {
        if (task != null) return;
        task = new BukkitRunnable() {
            int t;
            @Override public void run() {
                t++;
                long now = System.currentTimeMillis();
                for (Iterator<Map.Entry<UUID, Long>> it = until.entrySet().iterator(); it.hasNext(); ) {
                    var entry = it.next();
                    Player p = Bukkit.getPlayer(entry.getKey());
                    if (p == null || !p.isOnline() || p.isDead()) { it.remove(); continue; }
                    if (entry.getValue() <= now) {
                        it.remove();
                        PlayerData d = plugin.data.get(entry.getKey());
                        d.frozenUntil = 0;
                        plugin.data.save(d);
                        strip(p);
                        p.sendActionBar(Text.of("&7You can move again."));
                        plugin.sounds.play(p, "block.glass.hit", 1.4f);
                        continue;
                    }
                    p.setFreezeTicks(p.getMaxFreezeTicks() - 1);
                    if (t % 5 == 0) {
                        Location c = p.getLocation().add(0, 1, 0);
                        p.getWorld().spawnParticle(Particle.SNOWFLAKE, c, 4, 0.35, 0.6, 0.35, 0.0);
                    }
                }
                if (until.isEmpty()) { cancel(); task = null; }
            }
        };
        task.runTaskTimer(plugin, 1L, 1L);
    }

    // ---------------------------------------------------------------- locks

    @EventHandler(priority = EventPriority.HIGHEST)
    public void move(PlayerMoveEvent e) {
        if (!isFrozen(e.getPlayer())) return;
        Location from = e.getFrom(), to = e.getTo();
        if (to == null) return;
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()
                || from.getYaw() != to.getYaw() || from.getPitch() != to.getPitch()) {
            e.setTo(from.clone());       // position AND camera are put back
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) {
        if (!isFrozen(e.getPlayer())) return;
        var cause = e.getCause();
        if (cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL || cause == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void consume(PlayerItemConsumeEvent e) {
        // Food, golden apples and enchanted golden apples stay allowed.
        if (isFrozen(e.getPlayer()) && e.getItem().getType() == Material.CHORUS_FRUIT) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void use(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getItem() == null || !isFrozen(p)) return;
        switch (e.getItem().getType()) {
            case ENDER_PEARL, CHORUS_FRUIT, WIND_CHARGE, TRIDENT, FIREWORK_ROCKET -> e.setUseItemInHand(Event.Result.DENY);
            default -> { }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void glide(EntityToggleGlideEvent e) {
        if (e.isGliding() && e.getEntity() instanceof Player p && isFrozen(p)) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- sessions

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data.get(p.getUniqueId());
        long now = System.currentTimeMillis();
        if (d.frozenUntil > now) {
            // Reconnecting never ends a freeze early.
            until.put(p.getUniqueId(), d.frozenUntil);
            apply(p);
            ensureTask();
        } else {
            if (d.frozenUntil != 0) { d.frozenUntil = 0; plugin.data.save(d); }
            strip(p);
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        until.remove(e.getPlayer().getUniqueId());   // d.frozenUntil stays and is saved with the player
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void death(PlayerDeathEvent e) {
        release(e.getEntity());
    }

    /** Used on plugin enable for players already online. */
    void restoreOnline(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.frozenUntil > System.currentTimeMillis()) {
            until.put(p.getUniqueId(), d.frozenUntil);
            apply(p);
            ensureTask();
        }
    }
}
