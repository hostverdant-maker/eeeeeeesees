package com.soulssmp;

final class CooldownManager {
    private final SoulsPlugin plugin;

    CooldownManager(SoulsPlugin plugin) { this.plugin = plugin; }

    long remainingMillis(PlayerData d) {
        return Math.max(0, d.cooldowns.getOrDefault(d.soul, 0L) - System.currentTimeMillis());
    }

    void start(PlayerData d) {
        double base = plugin.getConfig().getDouble("souls." + d.soul.id() + ".cooldown", d.soul.cooldown);
        double reduced = base * (1.0 - plugin.shards.cooldownReduction(d.shards));
        d.cooldowns.put(d.soul, System.currentTimeMillis() + Math.round(reduced * 1000));
    }
}
