package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import java.util.*;

/**
 * The fireball is a gravity-free snowball wearing a fire charge. The explosion is simulated,
 * so there is exactly one hit per target, no fire and no chain explosions.
 */
final class FireballManager implements Listener {
    private record Shot(UUID owner, double power, Snowball ball, int born) {}

    private final SoulsPlugin plugin;
    private final NamespacedKey key;
    private final Map<UUID, Shot> shots = new HashMap<>();
    private BukkitRunnable trail;
    boolean damaging;       // tells the damage handler not to add attacker bonuses past the cap

    FireballManager(SoulsPlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "fireball");
    }

    private double cfg(String path, double def) { return plugin.getConfig().getDouble("souls.flame.fireball." + path, def); }

    void launch(Player p, double power) {
        Snowball ball = p.launchProjectile(Snowball.class,
                p.getEyeLocation().getDirection().normalize().multiply(cfg("speed", 1.4)));
        ball.setItem(new ItemStack(Material.FIRE_CHARGE));
        ball.setGravity(false);
        ball.setPersistent(false);
        ball.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        shots.put(ball.getUniqueId(), new Shot(p.getUniqueId(), power, ball, Bukkit.getCurrentTick()));
        startTrail();
    }

    private void startTrail() {
        if (trail != null) return;
        trail = new BukkitRunnable() {
            @Override
            public void run() {
                for (Iterator<Shot> it = shots.values().iterator(); it.hasNext(); ) {
                    Shot shot = it.next();
                    Snowball ball = shot.ball;
                    if (!ball.isValid() || Bukkit.getCurrentTick() - shot.born > 60) {
                        ball.remove();
                        it.remove();
                        continue;
                    }
                    plugin.particles.fireTrail(ball.getLocation(), Bukkit.getCurrentTick());
                }
                if (shots.isEmpty()) {
                    cancel();
                    trail = null;
                }
            }
        };
        trail.runTaskTimer(plugin, 1L, 1L);
    }

    void removeAll() {
        shots.values().forEach(s -> s.ball.remove());
        shots.clear();
    }

    @EventHandler
    public void hit(ProjectileHitEvent e) {
        Shot shot = shots.remove(e.getEntity().getUniqueId());
        if (shot == null) return;
        Location at = e.getEntity().getLocation();
        if (e.getHitBlock() != null && e.getHitBlockFace() != null) {
            at = e.getHitBlock().getLocation().add(0.5, 0.5, 0.5)
                    .add(e.getHitBlockFace().getDirection().multiply(0.55));
        }
        Entity direct = e.getHitEntity();
        e.getEntity().remove();
        explode(at, direct, shot, e.getHitBlock());
    }

    /** The snowball itself never hurts or knocks back; only the explosion does. */
    @EventHandler(ignoreCancelled = true)
    public void noImpactDamage(EntityDamageByEntityEvent e) {
        if (e.getDamager().getPersistentDataContainer().has(key, PersistentDataType.BYTE)) e.setCancelled(true);
    }

    private void explode(Location at, Entity direct, Shot shot, Block hitBlock) {
        World world = at.getWorld();
        plugin.particles.explosion(at, hitBlock);
        world.playSound(at, "minecraft:entity.generic.explode", 0.7f, 1.0f);
        Player owner = Bukkit.getPlayer(shot.owner);
        if (owner == null) return;

        double radius = cfg("damage-radius", 3.5);
        double cap = 6.0;
        double base = Math.min(cap, Math.max(0, cfg("damage", 6)) * shot.power);
        for (Entity entity : world.getNearbyEntities(at, radius, radius, radius)) {
            if (!(entity instanceof LivingEntity target) || entity instanceof org.bukkit.entity.ArmorStand) continue;
            double distance = target.getLocation().add(0, target.getHeight() / 2, 0).distance(at);
            if (!target.equals(direct)) {
                if (distance > radius) continue;
                // Walls block the blast.
                var toTarget = target.getLocation().add(0, target.getHeight() / 2, 0).toVector().subtract(at.toVector());
                if (distance > 0.5 && world.rayTraceBlocks(at, toTarget.normalize(), distance,
                        org.bukkit.FluidCollisionMode.NEVER, true) != null) continue;
            }
            if (!plugin.abilities.canHarm(owner, target)) continue;
            double damage = target.equals(direct) ? base : base * (1 - 0.4 * Math.min(1, distance / radius));
            damaging = true;
            try {
                target.damage(damage, DamageSource.builder(DamageType.THROWN)
                        .withCausingEntity(owner).withDirectEntity(owner).build());
            } finally {
                damaging = false;
            }
        }
        if (plugin.getConfig().getBoolean("souls.flame.fireball.destroy-blocks", true)) crater(at, owner);
    }

    /** Every block goes through BlockBreakEvent, which protection plugins cancel. */
    private void crater(Location center, Player owner) {
        if (owner.getGameMode() == GameMode.ADVENTURE || !owner.getWorld().equals(center.getWorld())) return;
        World world = center.getWorld();
        double radius = Math.max(0, Math.min(4, cfg("crater-radius", 2)));
        int r = (int) Math.ceil(radius);
        int spawnRadius = Bukkit.getSpawnRadius();
        for (int x = -r; x <= r; x++) for (int y = -r; y <= r; y++) for (int z = -r; z <= r; z++) {
            Block block = center.getBlock().getRelative(x, y, z);
            if (block.getLocation().add(0.5, 0.5, 0.5).distance(center) > radius + 0.3) continue;
            if (block.getType().isAir() || block.isLiquid() || block.getType() == Material.TNT) continue;
            if (block.getType().getHardness() < 0 || block.getType().getBlastResistance() > 6) continue;
            if (block.getState() instanceof TileState || !world.getWorldBorder().isInside(block.getLocation())) continue;
            if (!owner.isOp() && spawnRadius > 0 && world.equals(Bukkit.getWorlds().get(0))) {
                Location spawn = world.getSpawnLocation();
                if (Math.max(Math.abs(block.getX() - spawn.getBlockX()), Math.abs(block.getZ() - spawn.getBlockZ())) <= spawnRadius) continue;
            }
            BlockBreakEvent check = new BlockBreakEvent(block, owner);
            check.setDropItems(false);
            Bukkit.getPluginManager().callEvent(check);
            if (check.isCancelled()) continue;
            if (Math.random() < 0.3) {
                world.spawnParticle(Particle.BLOCK, block.getLocation().add(0.5, 0.8, 0.5), 8, 0.3, 0.3, 0.3, 0.1, block.getBlockData());
            }
            block.setType(Material.AIR, true);
        }
    }
}
