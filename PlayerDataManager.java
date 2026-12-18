package com.soulssmp;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class PlayerDataManager {
    private final SoulsPlugin plugin;
    private final File dir;
    private final Map<UUID, PlayerData> cache = new HashMap<>();

    PlayerDataManager(SoulsPlugin plugin) {
        this.plugin = plugin;
        dir = new File(plugin.getDataFolder(), "playerdata");
        dir.mkdirs();
    }

    PlayerData get(UUID id) {
        return cache.computeIfAbsent(id, this::load);
    }

    private PlayerData load(UUID id) {
        PlayerData d = new PlayerData(id);
        File file = new File(dir, id + ".yml");
        if (!file.exists()) return d;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        try {
            String soul = y.getString("soul");
            if (soul != null) d.soul = Soul.valueOf(soul);
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Unknown soul in " + file.getName());
        }
        d.shards = Math.max(0, Math.min(5, y.getInt("shards")));
        d.energy = y.getInt("energy", -1);
        d.maxEnergy = y.getInt("max-energy");
        d.stage = Math.max(0, Math.min(5, y.getInt("stage")));
        d.depletions = Math.max(d.stage, Math.min(5, y.getInt("depletions")));
        d.awakened = y.getBoolean("awakened");
        d.rewarded = y.getBoolean("rewarded");
        d.floating = y.getBoolean("floating");
        d.flightBefore = y.getBoolean("flight-before");
        d.soulSlot = y.getInt("soul-slot", -1);
        d.dreadReady = y.getLong("dread-ready");
        d.dreadInside = y.getBoolean("dread-inside");
        d.strikeArmed = y.getBoolean("strike-armed");
        d.wardUntil = y.getLong("ward-until");
        d.surgeLeft = y.getDouble("surge-left");
        d.unbrokenReady = y.getLong("unbroken-ready");
        d.hungerCarry = y.getDouble("hunger-carry");
        d.frozenUntil = y.getLong("frozen-until");
        d.focusReady = y.getLong("focus-ready");
        d.glowTeamBackup = y.getString("glow-team-backup");
        d.glowUntil = y.getLong("glow-until");
        try {
            String pending = y.getString("pending-soul");
            if (pending != null) d.pendingSoul = Soul.valueOf(pending);
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Unknown pending soul in " + file.getName());
        }
        ConfigurationSection cd = y.getConfigurationSection("cooldowns");
        if (cd != null) {
            for (Soul s : Soul.values()) if (cd.contains(s.name())) d.cooldowns.put(s, cd.getLong(s.name()));
        }
        return d;
    }

    void save(PlayerData d) {
        YamlConfiguration y = new YamlConfiguration();
        if (d.soul != null) y.set("soul", d.soul.name());
        y.set("shards", d.shards);
        y.set("energy", d.energy);
        y.set("max-energy", d.maxEnergy);
        y.set("stage", d.stage);
        y.set("depletions", d.depletions);
        y.set("awakened", d.awakened);
        y.set("rewarded", d.rewarded);
        y.set("floating", d.floating);
        y.set("flight-before", d.flightBefore);
        y.set("soul-slot", d.soulSlot);
        y.set("dread-ready", d.dreadReady);
        y.set("dread-inside", d.dreadInside);
        y.set("strike-armed", d.strikeArmed);
        y.set("ward-until", d.wardUntil);
        y.set("surge-left", d.surgeLeft);
        y.set("unbroken-ready", d.unbrokenReady);
        y.set("hunger-carry", d.hungerCarry);
        y.set("frozen-until", d.frozenUntil);
        y.set("focus-ready", d.focusReady);
        y.set("glow-team-backup", d.glowTeamBackup);
        y.set("glow-until", d.glowUntil);
        if (d.pendingSoul != null) y.set("pending-soul", d.pendingSoul.name());
        d.cooldowns.forEach((s, t) -> y.set("cooldowns." + s.name(), t));
        try {
            File tmp = new File(dir, d.id + ".tmp");
            y.save(tmp);
            Files.move(tmp.toPath(), new File(dir, d.id + ".yml").toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save player " + d.id + ": " + e.getMessage());
        }
    }

    void unload(UUID id) {
        PlayerData d = cache.remove(id);
        if (d != null) save(d);
    }

    void saveAll() { cache.values().forEach(this::save); }
}
