package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import java.util.function.BiConsumer;

/** Every effect is finite. Player effects re-read the player's position each tick. */
final class SoulParticleManager {
    private final SoulsPlugin plugin;

    SoulParticleManager(SoulsPlugin plugin) { this.plugin = plugin; }

    private int n(int base) {
        double density = Math.max(0, Math.min(2, plugin.getConfig().getDouble("particles.density", 1.0)));
        return (int) Math.max(1, Math.round(base * density));
    }

    private void dust(Location l, Color c, float size) {
        l.getWorld().spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, new Particle.DustOptions(c, size));
    }

    private void puff(Location l, Particle type, int count, double spread, double speed) {
        l.getWorld().spawnParticle(type, l, n(count), spread, spread, spread, speed);
    }

    /** A point on a horizontal circle around a base position. */
    private static Location around(Location base, double angle, double radius, double y) {
        return base.clone().add(Math.cos(angle) * radius, y, Math.sin(angle) * radius);
    }

    private void ring(Location c, double radius, int points, Color color, float size) {
        int total = n(points);
        for (int i = 0; i < total; i++) dust(around(c, Math.PI * 2 * i / total, radius, 0), color, size);
    }

    private void follow(Player p, int ticks, BiConsumer<Location, Integer> frame) {
        World world = p.getWorld();
        new BukkitRunnable() {
            int t;
            @Override public void run() {
                if (t >= ticks || !p.isOnline() || p.isDead() || !p.getWorld().equals(world)) { cancel(); return; }
                frame.accept(p.getLocation(), t++);
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void snowflake(Location c, double radius, double turn, Color color) {
        for (int arm = 0; arm < 6; arm++) {
            double a = turn + Math.PI / 3 * arm;
            for (int i = 1; i <= n(5); i++) dust(around(c, a, radius * i / n(5), 0), color, 0.9f);
            dust(around(c, a + 0.22, radius * 0.7, 0), Color.WHITE, 0.8f);
            dust(around(c, a - 0.22, radius * 0.7, 0), Color.WHITE, 0.8f);
        }
    }

    void ambient(Player p, Soul s, long ticks) {
        if (p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR) return;
        Location feet = p.getLocation();
        double a = ticks / 12.0;
        Location one = around(feet, a, 0.85, 0.9);
        Location two = around(feet, a + Math.PI, 0.85, 1.3);
        switch (s) {
            case FROST -> { dust(one, s.main, 1f); puff(two, Particle.SNOWFLAKE, 2, 0.05, 0); }
            case TUFT -> { dust(one, Color.WHITE, 0.9f); puff(two, Particle.WHITE_ASH, 4, 0.15, 0); }
            case DETERMINATION -> { dust(one, s.main, 1.2f); dust(two, s.light, 0.8f); }
            case SPEED -> puff(around(feet, a * 3, 0.4, 0.4), Particle.ELECTRIC_SPARK, 3, 0.15, 0.02);
            case LIFE -> { dust(one, s.main, 1f); dust(two, s.light, 0.8f); }
            case TIDE -> { dust(one, s.main, 0.9f); dust(two, s.light, 0.7f); puff(feet, Particle.SPLASH, 3, 0.25, 0); }
            case FLAME -> { puff(one, Particle.SMALL_FLAME, 1, 0.02, 0.005); dust(two, s.main, 0.9f); }
            case WARD -> { dust(one, s.main, 1f); dust(two, s.light, 0.8f); }
        }
    }

    void activate(Player p, Soul s) {
        switch (s) {
            case FROST -> follow(p, 16, (feet, t) -> {
                double r = 0.5 + t * 0.36;
                ring(feet.clone().add(0, 0.2, 0), r, (int) (r * 9), t % 2 == 0 ? s.main : s.light, 1.1f);
                if (t % 5 == 0) snowflake(feet.clone().add(0, 0.3 + t * 0.08, 0), 2.2, t * 0.2, s.light);
                if (t == 15) puff(feet.add(0, 1, 0), Particle.SNOWFLAKE, 60, 0.5, 0.2);
            });
            case TUFT -> follow(p, 12, (feet, t) -> {
                for (int k = 0; k < 2; k++) dust(around(feet, t * 0.8 + k * Math.PI, 1.1 - t * 0.04, t * 0.17),
                        k == 0 ? Color.WHITE : s.main, 1.2f);
                if (t == 0) puff(feet, Particle.GUST, 2, 0.2, 0);
            });
            case DETERMINATION -> follow(p, 20, (feet, t) -> {
                for (int k = 0; k < 3; k++) dust(around(feet, t * 0.5 + k * Math.PI * 2 / 3, 0.8, t * 0.1),
                        k == 0 ? s.light : s.main, 1.3f);
                if (t % 7 == 0) ring(feet.clone().add(0, 0.15, 0), 1 + t * 0.1, 30, s.main, 1.4f);
            });
            case SPEED -> follow(p, 14, (feet, t) -> {
                for (int bolt = 0; bolt < 3; bolt++) {
                    double a = t * 0.9 + bolt * Math.PI * 2 / 3;
                    for (int i = 0; i < n(5); i++) dust(around(feet, a + (i % 2) * 0.35, 0.9, i * 0.4), i % 2 == 0 ? s.light : s.main, 0.9f);
                }
                puff(feet.add(0, 1, 0), Particle.ELECTRIC_SPARK, 8, 0.4, 0.2);
            });
            case LIFE -> follow(p, 30, (feet, t) -> {
                for (int k = 0; k < 2; k++) dust(around(feet, t * 0.4 + k * Math.PI, 0.9, (t % 22) * 0.1),
                        k == 0 ? s.main : s.light, 1.2f);
                if (t % 3 == 0 && t < 18) ring(feet.clone().add(0, 0.15, 0), 0.5 + t * 0.27, (int) (8 + t * 2), s.main, 1.1f);
                if (t % 6 == 0) puff(feet.add(0, 1, 0), Particle.HAPPY_VILLAGER, 8, 0.6, 0);
            });
            case TIDE -> follow(p, 18, (feet, t) -> {
                double y = 1.0 + Math.sin(t * 0.5) * 0.7;
                ring(feet.clone().add(0, y, 0), 1.1, 24, t % 2 == 0 ? s.main : s.light, 1f);
                puff(feet.add(0, y, 0), Particle.BUBBLE_POP, 6, 0.6, 0.03);
            });
            case FLAME -> follow(p, 10, (feet, t) -> {
                for (int k = 0; k < 2; k++) puff(around(feet, t * 0.9 + k * Math.PI, 0.8, 0.3 + t * 0.14), Particle.FLAME, 2, 0.03, 0.01);
                if (t == 0) puff(feet.add(0, 1.2, 0), Particle.LAVA, 8, 0.3, 0);
            });
            case WARD -> follow(p, 24, (feet, t) -> {
                for (int i = 0; i < 6; i++) {
                    double a = t * 0.18 + i * Math.PI / 3;
                    Location from = around(feet, a, 1.4, 1.0), to = around(feet, a + Math.PI / 3, 1.4, 1.0);
                    Vector step = to.toVector().subtract(from.toVector()).multiply(0.25);
                    for (int k = 0; k < 4; k++) dust(from.clone().add(step.clone().multiply(k)), k == 0 ? s.light : s.main, 1f);
                }
                if (t % 8 == 0) ring(feet.clone().add(0, 0.15, 0), 1.6, 30, s.main, 1.2f);
            });
        }
    }

    void passive(Player p, Soul s) {
        Location feet = p.getLocation().add(0, 0.15, 0);
        switch (s) {
            case FROST -> snowflake(feet, 1.2, 0, s.light);
            case TUFT -> { ring(feet, 0.8, 14, s.main, 1f); puff(feet, Particle.WHITE_ASH, 12, 0.3, 0); }
            case DETERMINATION -> ring(feet, 1.2, 24, s.main, 1.3f);
            case SPEED -> puff(feet.clone().add(0, 0.8, 0), Particle.ELECTRIC_SPARK, 10, 0.35, 0.05);
            case LIFE -> { ring(feet, 0.8, 14, s.light, 1f); puff(feet.clone().add(0, 1, 0), Particle.HAPPY_VILLAGER, 8, 0.4, 0); }
            case TIDE -> puff(p.getEyeLocation(), Particle.BUBBLE_POP, 10, 0.25, 0.02);
            case FLAME -> { ring(feet, 0.8, 16, s.main, 1f); puff(feet, Particle.SMALL_FLAME, 6, 0.3, 0.02); }
            case WARD -> { ring(feet.clone().add(0, 0.9, 0), 0.9, 18, s.main, 1f); puff(feet.clone().add(0, 1, 0), Particle.END_ROD, 3, 0.3, 0.02); }
        }
    }

    /** Wind Charge style burst under the feet, with a short upward streak. */
    void doubleJump(Player p) {
        Location under = p.getLocation().add(0, -0.1, 0);
        under.getWorld().spawnParticle(Particle.GUST_EMITTER_SMALL, under, 1);
        puff(under, Particle.GUST, 3, 0.5, 0);
        for (int i = 0; i < n(20); i++) {
            double a = Math.PI * 2 * i / n(20);
            // A count of 0 turns the offsets into a direction, so these fly outward.
            under.getWorld().spawnParticle(Particle.CLOUD, under, 0, Math.cos(a), 0.05, Math.sin(a), 0.3);
        }
        follow(p, 8, (feet, t) -> {
            for (int k = 0; k < 3; k++) dust(around(feet, t * 0.7 + k * Math.PI * 2 / 3, 0.45, -0.2), Color.WHITE, 1.1f);
        });
    }

    void dashTrail(Player p, Soul s) {
        follow(p, 12, (feet, t) -> {
            Location c = feet.add(0, 1, 0);
            Vector f = p.getVelocity().lengthSquared() > 0.01 ? p.getVelocity().normalize() : c.getDirection();
            Vector right = f.getCrossProduct(Math.abs(f.getY()) > 0.95 ? new Vector(1, 0, 0) : new Vector(0, 1, 0)).normalize();
            Vector up = right.getCrossProduct(f).normalize();
            for (int i = 0; i < n(8); i++) {
                double a = Math.PI * 2 * i / n(8) + t * 0.5;
                dust(c.clone().add(right.clone().multiply(Math.cos(a) * 0.9)).add(up.clone().multiply(Math.sin(a) * 0.9)),
                        i % 2 == 0 ? Color.WHITE : s.main, 0.9f);
            }
            puff(c, Particle.CLOUD, 3, 0.15, 0.01);
        });
    }

    void targetHit(Entity target, Soul s) {
        plugin.sounds.impact(target, s);
        Location chest = target.getLocation().add(0, target.getHeight() * 0.6, 0);
        switch (s) {
            case FROST -> { snowflake(chest, 0.9, 0, s.main); puff(chest, Particle.SNOWFLAKE, 12, 0.3, 0.03); }
            case DETERMINATION -> { for (int i = 0; i < n(24); i++) dust(chest.clone().add(Math.random() - .5, Math.random() - .5, Math.random() - .5), s.light, 1.3f); }
            case TIDE -> { ring(chest, 0.9, 20, s.main, 1.1f); ring(chest, 1.5, 28, s.light, 0.9f); puff(chest, Particle.SPLASH, 40, 0.5, 0.1); }
            case FLAME -> puff(chest, Particle.FLAME, 12, 0.2, 0.04);
            default -> puff(chest, Particle.CRIT, 8, 0.2, 0.05);
        }
    }

    void wave(Location from, Location to, Soul s) {
        Vector step = to.toVector().subtract(from.toVector()).multiply(1.0 / 8);
        for (int i = 1; i <= 8; i++) {
            Location at = from.clone().add(step.clone().multiply(i));
            Bukkit.getScheduler().runTaskLater(plugin, () -> { ring(at, 0.55, 14, s.main, 1f); puff(at, Particle.SPLASH, 6, 0.2, 0); }, i);
        }
    }

    void fireTrail(Location at, int tick) {
        puff(at, Particle.FLAME, 6, 0.12, 0.01);
        puff(at, Particle.SMOKE, 3, 0.1, 0.01);
        dust(at.clone().add(0, Math.sin(tick * 0.9) * 0.3, Math.cos(tick * 0.9) * 0.3), Color.fromRGB(0xFFC94D), 1.3f);
    }

    void explosion(Location at, Block hit) {
        at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
        puff(at, Particle.FLAME, 60, 0.3, 0.22);
        puff(at, Particle.LARGE_SMOKE, 30, 0.9, 0.05);
        puff(at, Particle.LAVA, 12, 0.8, 0);
        if (hit != null && !hit.getType().isAir()) {
            at.getWorld().spawnParticle(Particle.BLOCK, at, n(50), 1, 0.5, 1, 0.2, hit.getBlockData());
        }
        for (int i = 1; i <= 5; i++) {
            double r = i * 0.7;
            Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, r, (int) (r * 10), Color.fromRGB(0xFF9638), 1.4f), i);
        }
    }

    /** Dark wave that travels out to the edge of the Dread Presence area. */
    void dread(Player p, double radius) {
        Color dark = Color.fromRGB(0x14202B), sick = Color.fromRGB(0x0E5A66);
        follow(p, 20, (feet, t) -> {
            double r = radius * (t + 1) / 20.0;
            int points = n((int) Math.min(120, 20 + r * 4));
            for (int i = 0; i < points; i++) {
                Location l = around(feet, Math.PI * 2 * i / points + t * 0.05, r, 0.4);
                l.getWorld().spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0,
                        new Particle.DustOptions(i % 3 == 0 ? sick : dark, 2.0f), true);
            }
            for (int k = 0; k < 4; k++) dust(around(feet, t * 0.45 + k * Math.PI / 2, 1.5 - t * 0.04, t * 0.14), dark, 1.8f);
            puff(feet.add(0, 1, 0), Particle.SCULK_SOUL, 2, 0.5, 0.02);
        });
    }

    /** Orbiting gem: coloured trail, plus a few motes streaming towards the player. */
    void orbitTrail(Location gem, Location chest, Soul s, int tick) {
        dust(gem, s.main, 1.3f);
        dust(gem.clone().add(0, 0.2, 0), s.light, 0.8f);
        dust(around(gem, tick * 0.6, 0.45, 0), s.light, 0.8f);
        if (tick % 3 == 0) {
            Vector step = chest.toVector().subtract(gem.toVector()).multiply(0.2);
            for (int i = 1; i < 5; i++) dust(gem.clone().add(step.clone().multiply(i)), s.main, 0.6f);
        }
        if (tick % 4 == 0) dust(around(chest, tick * 0.15, 1.2, -1.0 + (tick % 40) * 0.05), s.light, 1f);
    }

    private static Particle signature(Soul s) {
        return switch (s) {
            case FROST -> Particle.SNOWFLAKE;
            case TUFT -> Particle.CLOUD;
            case DETERMINATION -> Particle.CRIMSON_SPORE;
            case SPEED -> Particle.ELECTRIC_SPARK;
            case LIFE -> Particle.HAPPY_VILLAGER;
            case TIDE -> Particle.BUBBLE_POP;
            case FLAME -> Particle.FLAME;
            case WARD -> Particle.END_ROD;
        };
    }

    /** One floating Soul during the awakening: a coloured core, a small swirl and its own signature particle. */
    void soulOrb(Location at, Soul s, int tick, boolean selected) {
        dust(at, s.main, selected ? 1.9f : 1.3f);
        dust(at.clone().add(0, 0.22, 0), s.light, selected ? 1.1f : 0.8f);
        dust(around(at, tick * 0.5, selected ? 0.55 : 0.4, 0), s.light, 0.7f);
        if (tick % 3 == 0) at.getWorld().spawnParticle(signature(s), at, selected ? 3 : 1, 0.12, 0.12, 0.12, 0.01);
        if (selected && tick % 2 == 0) {
            at.getWorld().spawnParticle(Particle.END_ROD, at, 1, 0.2, 0.2, 0.2, 0.02);
            dust(around(at, -tick * 0.35, 0.8, 0.1), s.main, 1.0f);
        }
    }

    /** A Soul that was not chosen: it bursts into its own colour and disappears. */
    void vanish(Location at, Soul s) {
        ring(at, 0.6, 18, s.main, 1.4f);
        for (int i = 0; i < n(14); i++) dust(at.clone().add(Math.random() - .5, Math.random() - .5, Math.random() - .5), s.light, 1.2f);
        puff(at, Particle.POOF, 6, 0.25, 0.03);
        puff(at, signature(s), 6, 0.3, 0.04);
    }

    /** Gentle sparkle while the player floats down. */
    void descent(Location feet, Soul s, int tick) {
        double y = 1.6 - (tick % 24) * 0.07;
        ring(feet.clone().add(0, Math.max(0.1, y), 0), 0.9, 14, tick % 2 == 0 ? s.main : s.light, 1.0f);
        if (tick % 4 == 0) puff(feet.clone().add(0, 1.0, 0), Particle.END_ROD, 2, 0.5, 0.01);
    }

    /** A landing flash. */
    void landing(Location feet, Soul s) {
        ring(feet.clone().add(0, 0.1, 0), 1.2, 24, s.main, 1.3f);
        ring(feet.clone().add(0, 0.15, 0), 0.6, 14, s.light, 1.0f);
        puff(feet.clone().add(0, 0.5, 0), Particle.END_ROD, 12, 0.4, 0.08);
    }

    void absorb(Player p, Soul s) {
        follow(p, 14, (feet, t) -> {
            Location chest = feet.add(0, 1, 0);
            double r = 0.2 + t * 0.16;
            ring(chest, r, (int) (12 + r * 8), t % 2 == 0 ? s.main : s.light, 1.3f);
            if (t == 0) {
                puff(chest, Particle.END_ROD, 30, 0.2, 0.15);
                for (int i = 0; i < n(60); i++) dust(chest.clone().add(Math.random() * 2 - 1, Math.random() * 2 - 1, Math.random() * 2 - 1), s.main, 1.4f);
            }
        });
    }

    void wardBreak(Player p) {
        Location c = p.getLocation().add(0, 1, 0);
        ring(c, 1.5, 32, Color.SILVER, 1f);
        puff(c, Particle.FIREWORK, 12, 0.7, 0.08);
    }

    void shattered(Player p) {
        Location c = p.getLocation().add(0, 1, 0);
        for (int i = 0; i < n(60); i++) dust(c.clone().add(Math.random() * 2 - 1, Math.random() * 2 - 1, Math.random() * 2 - 1),
                i % 2 == 0 ? Color.GRAY : Color.WHITE, 1.3f);
    }
}
