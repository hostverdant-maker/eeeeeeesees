package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;

final class SoulAbilityManager implements Listener {
    private final SoulsPlugin plugin;
    boolean probing;              // true while testing whether a target may be hurt
    private UUID probeTarget;
    private boolean probeAllowed;

    SoulAbilityManager(SoulsPlugin plugin) { this.plugin = plugin; }

    private double cfg(String path, double def) { return plugin.getConfig().getDouble(path, def); }

    private final Map<UUID, Integer> lastClick = new HashMap<>();

    /** One click can fire events for both hands; only the first one counts. */
    void forget(UUID id) { lastClick.remove(id); dashing.remove(id); }

    private final java.util.Set<UUID> dashing = new java.util.HashSet<>();

    boolean claimClick(Player p) {
        int now = Bukkit.getCurrentTick();
        Integer last = lastClick.put(p.getUniqueId(), now);
        return last == null || now - last > 2;
    }

    void activate(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.soul == null || !d.awakened || p.isDead() || p.getGameMode() == GameMode.SPECTATOR
                || plugin.awakening.isAwakening(p)) return;
        if (d.stage > 0) {
            p.sendActionBar(Text.of("&7Your Soul is shattered. Right-click a Soul Shard to restore it."));
            return;
        }
        long left = plugin.cooldowns.remainingMillis(d);
        if (left > 0) {
            p.sendActionBar(Text.of(d.soul.colorCode + d.soul.active + " &7ready in &f" + (left + 999) / 1000 + "s"));
            return;
        }
        if (d.soul == Soul.FLAME && (p.isInRain() || p.getFireTicks() > 0)) {
            p.sendActionBar(Text.of(p.getFireTicks() > 0 ? "&cYou cannot cast while burning." : "&cThe rain smothers your flame."));
            return;
        }
        if (d.soul == Soul.DETERMINATION && d.strikeArmed) {
            p.sendActionBar(Text.of("&cDetermined Strike is already charged."));
            return;
        }
        if (d.soul == Soul.TUFT && (p.isInsideVehicle() || p.isGliding() || dashing.contains(p.getUniqueId()))) return;
        if (d.soul == Soul.TUFT && plugin.freezes.isFrozen(p)) {
            p.sendActionBar(Text.of("&bYou are frozen and cannot dash."));
            return;
        }
        int cost = (int) cfg("souls." + d.soul.id() + ".energy-cost", 0);
        // Abilities may spend energy but can never take the last point (only depletion shatters).
        if (cost > 0 && d.energy <= cost) {
            p.sendActionBar(Text.of("&cNot enough Soul energy."));
            return;
        }
        LivingEntity target = null;
        if (d.soul == Soul.TIDE) {
            target = lookTarget(p, cfg("souls.tide.range", 12));
            if (target == null || !canHarm(p, target)) {
                p.sendActionBar(Text.of("&3No target for Undertow."));
                return;
            }
        }
        plugin.cooldowns.start(d);      // set first so nothing can trigger twice
        d.energy -= Math.max(0, cost);
        plugin.sounds.activate(p, d.soul);
        plugin.particles.activate(p, d.soul);
        double power = plugin.shards.power(d);
        switch (d.soul) {
            case FROST -> frostNova(p, power);
            case TUFT -> tuftDash(p, power);
            case DETERMINATION -> d.strikeArmed = true;
            case SPEED -> {
                int ticks = (int) Math.round(cfg("souls.speed.duration", 10) * 20 * power);
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, ticks, 1));
                p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, ticks, 2));
                for (int i = 10; i < ticks; i += 10) {
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (p.isOnline() && !p.isDead()) plugin.particles.passive(p, Soul.SPEED);
                    }, i);
                }
            }
            case LIFE -> { d.surgeLeft = cfg("souls.life.surge-health", 6) * power; bloom(p); }
            case TIDE -> undertow(p, target, power);
            case FLAME -> plugin.fireballs.launch(p, power);
            case WARD -> d.wardUntil = System.currentTimeMillis() + (long) (cfg("souls.ward.shield-duration", 5) * 1000);
        }
        plugin.data.save(d);
        p.sendActionBar(Text.of(d.soul.colorCode + d.soul.active + "&f!"));
    }

    /**
     * Fires a tiny damage event so PvP settings, teams and protection plugins can veto
     * before an ability affects someone.
     */
    boolean canHarm(Player attacker, LivingEntity target) {
        if (target.equals(attacker) || target.isDead() || target.isInvulnerable()) return false;
        // Soul Friends are never hurt or affected by the attacker's Soul abilities.
        if (plugin.friends.isFriend(attacker.getUniqueId(), target.getUniqueId())) return false;
        int noDamage = target.getNoDamageTicks();
        probing = true;
        probeTarget = target.getUniqueId();
        probeAllowed = false;
        try {
            target.setNoDamageTicks(0);
            target.damage(0.001, DamageSource.builder(DamageType.MAGIC)
                    .withCausingEntity(attacker).withDirectEntity(attacker).build());
        } finally {
            probing = false;
            target.setNoDamageTicks(noDamage);
        }
        return probeAllowed;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void probeResult(EntityDamageEvent e) {
        if (probing && e.getEntity().getUniqueId().equals(probeTarget)) probeAllowed = !e.isCancelled();
    }

    private List<LivingEntity> targets(Player p, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        for (var e : p.getNearbyEntities(radius, radius, radius)) {
            if (e instanceof LivingEntity l && !(l instanceof org.bukkit.entity.ArmorStand)
                    && l.getLocation().distanceSquared(p.getLocation()) <= radius * radius
                    && p.hasLineOfSight(l) && canHarm(p, l)) out.add(l);
        }
        return out;
    }

    /** Freezes everything in range for exactly the configured time (3s). Friends are skipped by canHarm. */
    private void frostNova(Player p, double power) {
        long millis = Math.round(cfg("souls.frost.freeze-seconds", 3) * 1000);
        for (LivingEntity t : targets(p, cfg("souls.frost.nova-radius", 6))) {
            plugin.freezes.freezeEntity(t, millis);
            plugin.particles.targetHit(t, Soul.FROST);
        }
    }

    /**
     * Dash along the camera direction for a few ticks (so it stays smooth and follows where you look,
     * including diagonally and straight up). Every tick the path is ray-traced against blocks at feet,
     * waist and head height and the speed is cut so the player is never pushed into a wall.
     */
    private void tuftDash(Player p, double power) {
        UUID id = p.getUniqueId();
        dashing.add(id);
        double strength = cfg("souls.tuft.dash-power", 1.5) * power;
        int ticks = (int) Math.max(3, Math.min(20, cfg("souls.tuft.dash-ticks", 8)));
        p.setFallDistance(0);
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING,
                (int) (cfg("souls.tuft.slow-falling-seconds", 2) * 20), 0));
        plugin.passives.airborne(p);
        double damage = cfg("souls.tuft.dash-damage", 0);
        if (damage > 0) {
            for (LivingEntity t : targets(p, 2)) {
                t.damage(damage, DamageSource.builder(DamageType.MAGIC).withCausingEntity(p).withDirectEntity(p).build());
            }
        }
        new org.bukkit.scheduler.BukkitRunnable() {
            int t;
            Location lastSafe = p.getLocation();

            @Override public void run() {
                if (!p.isOnline() || p.isDead() || t >= ticks || plugin.freezes.isFrozen(p)) { end(); return; }
                Vector dir = p.getEyeLocation().getDirection().normalize();
                double speed = strength * (1.0 - 0.5 * t / ticks);
                // Never move further than the nearest wall on the way.
                double allowed = speed;
                for (double height : new double[]{0.2, 0.9, 1.6}) {
                    Location from = p.getLocation().add(0, height, 0);
                    RayTraceResult wall = p.getWorld().rayTraceBlocks(from, dir, speed + 0.5, FluidCollisionMode.NEVER, true);
                    if (wall != null) allowed = Math.min(allowed, Math.max(0, wall.getHitPosition().distance(from.toVector()) - 0.45));
                }
                if (allowed < 0.12) { end(); return; }
                Vector v = dir.multiply(allowed);
                v.setY(v.getY() + 0.0784);          // cancels this tick's gravity so a level dash stays level
                p.setVelocity(v);
                p.setFallDistance(0);
                if (t == 0 || t == ticks / 2) plugin.particles.dashTrail(p, Soul.TUFT);
                if (t == 2) plugin.sounds.play(p, "entity.parrot.fly", 1.1f);
                Location now = p.getLocation();
                if (!p.getEyeLocation().getBlock().isPassable() || !now.getBlock().isPassable()) {
                    p.teleport(lastSafe);
                    end();
                    return;
                }
                lastSafe = now;
                t++;
            }

            private void end() {
                cancel();
                dashing.remove(id);
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private LivingEntity lookTarget(Player p, double range) {
        Location eye = p.getEyeLocation();
        RayTraceResult wall = p.getWorld().rayTraceBlocks(eye, eye.getDirection(), range, FluidCollisionMode.NEVER, true);
        double reach = wall == null ? range : wall.getHitPosition().distance(eye.toVector());
        RayTraceResult hit = p.getWorld().rayTraceEntities(eye, eye.getDirection(), reach, 0.5,
                e -> e != p && e instanceof LivingEntity && !(e instanceof org.bukkit.entity.ArmorStand)
                        && !(e instanceof Player o && o.getGameMode() == GameMode.SPECTATOR));
        return hit == null ? null : (LivingEntity) hit.getHitEntity();
    }

    /** Armor-piercing damage that always leaves at least half a heart. */
    private void undertow(Player p, LivingEntity target, double power) {
        plugin.particles.wave(p.getEyeLocation(), target.getLocation().add(0, target.getHeight() / 2, 0), Soul.TIDE);
        double damage = cfg("souls.tide.undertow-damage", 3) * power;
        double absorbed = Math.min(damage, target.getAbsorptionAmount());
        target.setAbsorptionAmount(target.getAbsorptionAmount() - absorbed);
        damage -= absorbed;
        double health = target.getHealth();
        double result = health <= 4 ? Math.min(health, 1) : Math.max(1, health - damage);
        target.setHealth(result);
        plugin.particles.targetHit(target, Soul.TIDE);
    }

    /** Bone meals nearby grass. Elsewhere shows client-side moss that disappears again. */
    private void bloom(Player p) {
        int radius = (int) cfg("souls.life.bloom-radius", 5);
        Block center = p.getLocation().getBlock();
        List<Block> grass = new ArrayList<>(), other = new ArrayList<>();
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            if (x * x + z * z > radius * radius) continue;
            for (int y = 1; y >= -2; y--) {
                Block ground = center.getRelative(x, y, z);
                if (!ground.getType().isSolid() || !ground.getRelative(BlockFace.UP).getType().isAir()) continue;
                (ground.getType() == Material.GRASS_BLOCK ? grass : other).add(ground);
                break;
            }
        }
        Collections.shuffle(grass);
        Collections.shuffle(other);
        if (plugin.getConfig().getBoolean("souls.life.bonemeal", true) && p.getGameMode() != GameMode.ADVENTURE) {
            grass.stream().limit((int) cfg("souls.life.bonemeal-blocks", 8)).forEach(b -> b.applyBoneMeal(BlockFace.UP));
        }
        List<Location> fake = other.stream().limit(24).map(b -> b.getRelative(BlockFace.UP).getLocation()).toList();
        var viewers = p.getWorld().getNearbyPlayers(center.getLocation(), 24);
        fake.forEach(l -> viewers.forEach(v -> v.sendBlockChange(l, Material.MOSS_CARPET.createBlockData())));
        Bukkit.getScheduler().runTaskLater(plugin, () -> fake.forEach(l -> viewers.forEach(v -> {
            if (v.isOnline() && v.getWorld().equals(l.getWorld())) v.sendBlockChange(l, l.getBlock().getBlockData());
        })), 80L);
    }
}
