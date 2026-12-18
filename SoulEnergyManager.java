package com.soulssmp;

import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

/** Energy and shattering. A Soul shatters only when energy drops from above 0 to exactly 0. */
final class SoulEnergyManager {
    private final SoulsPlugin plugin;

    SoulEnergyManager(SoulsPlugin plugin) { this.plugin = plugin; }

    void init(PlayerData d) {
        if (d.maxEnergy <= 0) d.maxEnergy = Math.max(1, plugin.getConfig().getInt("energy.max", 100));
        if (d.energy < 0) d.energy = d.maxEnergy;
    }

    void set(Player p, int value) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        init(d);
        int before = d.energy;
        d.energy = Math.max(0, Math.min(d.maxEnergy, value));
        if (before > 0 && d.energy == 0 && d.soul != null && d.awakened) shatter(p, d);
        plugin.data.save(d);
    }

    private void shatter(Player p, PlayerData d) {
        if (!plugin.getConfig().getBoolean("shattered.enabled", true)) return;
        int max = Math.max(1, Math.min(5, plugin.getConfig().getInt("shattered.max-stage", 5)));
        d.depletions = Math.min(max, d.depletions + 1);
        d.stage = Math.max(d.depletions, Math.min(max, d.stage + 1));
        d.strikeArmed = false;
        d.wardUntil = 0;
        d.surgeLeft = 0;
        if (d.soul == Soul.SPEED) { p.removePotionEffect(PotionEffectType.SPEED); p.removePotionEffect(PotionEffectType.HASTE); }
        if (d.soul == Soul.DETERMINATION) p.removePotionEffect(PotionEffectType.RESISTANCE);
        plugin.passives.clear(p);
        plugin.items.sync(p);
        plugin.particles.shattered(p);
        plugin.sounds.play(p, "block.glass.break", 0.5f);
        p.sendMessage(Text.of("&7&lYour Soul has shattered. &7Stage " + d.stage + "/5. Use Soul Shards to restore it."));
    }

    /** The caller has already consumed exactly one shard. */
    void restoreStage(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d.stage <= 0) return;
        d.stage--;
        if (d.stage == 0) {
            d.energy = Math.max(1, Math.min(d.maxEnergy, plugin.getConfig().getInt("energy.after-restore", d.maxEnergy)));
        }
        plugin.data.save(d);
        plugin.items.sync(p);
        plugin.passives.refresh(p);
        plugin.particles.absorb(p, d.soul);
        plugin.sounds.play(p, "block.amethyst_block.resonate", 1.2f);
        p.sendMessage(Text.of(d.stage == 0 ? "&a&lYour Soul is whole again." : "&7Soul restored to stage " + d.stage + "."));
    }
}
