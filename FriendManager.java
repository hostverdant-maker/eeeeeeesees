package com.soulssmp;

import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/**
 * Soul Friend lists. One-way: a player's Soul effects never hurt anyone on THEIR list.
 * Stored in friends.yml and written on every change, so a crash loses nothing.
 */
final class FriendManager {
    private final SoulsPlugin plugin;
    private final File file;
    private final Map<UUID, Set<UUID>> friends = new HashMap<>();

    FriendManager(SoulsPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "friends.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String key : y.getKeys(false)) {
            try {
                Set<UUID> set = new HashSet<>();
                for (String s : y.getStringList(key)) set.add(UUID.fromString(s));
                friends.put(UUID.fromString(key), set);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Ignoring malformed friends entry " + key);
            }
        }
    }

    /** True when {@code owner} listed {@code other} as a Soul Friend. */
    boolean isFriend(UUID owner, UUID other) {
        Set<UUID> set = friends.get(owner);
        return set != null && set.contains(other);
    }

    Set<UUID> list(UUID owner) {
        return Collections.unmodifiableSet(friends.getOrDefault(owner, Set.of()));
    }

    boolean add(UUID owner, UUID friend) {
        if (owner.equals(friend)) return false;
        boolean added = friends.computeIfAbsent(owner, k -> new HashSet<>()).add(friend);
        if (added) save();
        return added;
    }

    boolean remove(UUID owner, UUID friend) {
        Set<UUID> set = friends.get(owner);
        if (set == null || !set.remove(friend)) return false;
        if (set.isEmpty()) friends.remove(owner);
        save();
        return true;
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        friends.forEach((k, v) -> y.set(k.toString(), v.stream().map(UUID::toString).sorted().toList()));
        try {
            File tmp = new File(plugin.getDataFolder(), "friends.tmp");
            y.save(tmp);
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save friends.yml: " + e.getMessage());
        }
    }
}
