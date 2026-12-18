package com.soulssmp;

import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Each Soul has its own sound identity: Frost = glass and amethyst, Tuft = soft wings and wool,
 * Determination = heartbeat and anchors, Speed = sparks and rockets, Life = leaves and moss,
 * Tide = water, Flame = fire and blazes, Ward = shields and chains. Nothing is windy, loud or
 * repeated more than the callers' rate limits allow.
 */
final class SoulSoundManager {
    private final SoulsPlugin plugin;

    SoulSoundManager(SoulsPlugin plugin) { this.plugin = plugin; }

    void play(Player source, String key, float pitch) { play(source, key, pitch, 1.0f); }

    /** Heard only within the configured radius (10 blocks); the source always hears it. */
    void play(Player source, String key, float pitch, float volumeScale) {
        float volume = (float) plugin.getConfig().getDouble("sounds.volume", 0.8) * volumeScale;
        double radius = plugin.getConfig().getDouble("sounds.radius", 10);
        for (Player other : source.getWorld().getPlayers()) {
            if (other.equals(source) || (other.canSee(source)
                    && other.getLocation().distanceSquared(source.getLocation()) <= radius * radius)) {
                other.playSound(source.getLocation(), "minecraft:" + key, SoundCategory.PLAYERS, volume, pitch);
            }
        }
    }

    /** Sound at a place (impacts), same range and volume rules. */
    void at(Location where, String key, float pitch, float volumeScale) {
        if (where.getWorld() == null) return;
        float volume = (float) plugin.getConfig().getDouble("sounds.volume", 0.8) * volumeScale;
        double radius = plugin.getConfig().getDouble("sounds.radius", 10);
        for (Player other : where.getWorld().getPlayers()) {
            if (other.getLocation().distanceSquared(where) <= radius * radius) {
                other.playSound(where, "minecraft:" + key, SoundCategory.PLAYERS, volume, pitch);
            }
        }
    }

    void activate(Player p, Soul soul) {
        switch (soul) {
            case FROST -> { play(p, "block.glass.break", 1.1f, 0.8f); play(p, "block.amethyst_block.chime", 0.7f, 0.9f); }
            case TUFT -> { play(p, "entity.player.attack.sweep", 1.5f, 0.6f); play(p, "entity.parrot.fly", 1.3f, 0.8f); }
            case DETERMINATION -> { play(p, "block.respawn_anchor.charge", 0.7f, 0.8f); play(p, "entity.warden.heartbeat", 1.0f, 0.6f); }
            case SPEED -> { play(p, "entity.firework_rocket.launch", 1.5f, 0.5f); play(p, "block.lever.click", 2.0f, 0.8f); }
            case LIFE -> { play(p, "block.beacon.activate", 1.7f, 0.7f); play(p, "block.azalea_leaves.place", 1.0f, 0.9f); }
            case TIDE -> { play(p, "entity.player.splash.high_speed", 0.9f, 0.8f); play(p, "ambient.underwater.enter", 1.1f, 0.8f); }
            case FLAME -> { play(p, "item.firecharge.use", 0.8f, 0.8f); play(p, "entity.blaze.shoot", 1.0f, 0.6f); }
            case WARD -> { play(p, "item.shield.block", 0.9f, 0.9f); play(p, "block.chain.place", 0.8f, 0.9f); }
        }
    }

    /** Short impact sound where a Soul effect lands on something. */
    void impact(Entity target, Soul soul) {
        Location at = target.getLocation().add(0, target.getHeight() / 2, 0);
        switch (soul) {
            case FROST -> at(at, "block.amethyst_block.hit", 1.6f, 0.7f);
            case TUFT -> at(at, "block.wool.break", 1.4f, 0.7f);
            case DETERMINATION -> at(at, "entity.player.attack.crit", 0.9f, 0.6f);
            case SPEED -> at(at, "entity.firework_rocket.twinkle", 1.8f, 0.5f);
            case LIFE -> at(at, "block.moss.break", 1.1f, 0.7f);
            case TIDE -> at(at, "entity.player.splash", 1.3f, 0.5f);
            case FLAME -> at(at, "block.lava.pop", 1.2f, 0.7f);
            case WARD -> at(at, "item.shield.block", 1.1f, 0.6f);
        }
    }
}
