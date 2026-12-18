package com.soulssmp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Coloured Glowing for a player. The Glowing potion effect has no colour of its own; the outline
 * colour comes from the scoreboard team the player is in. For the few seconds of the glow the player
 * is moved into a team of the Soul's colour and then put back into whatever team they had before
 * (the previous team name is stored in the player data, so even a crash is repaired on next login).
 */
final class GlowManager {
    private static final String PREFIX = "ssmp_glow_";
    private final SoulsPlugin plugin;
    private final Map<UUID, BukkitTask> tasks = new HashMap<>();

    GlowManager(SoulsPlugin plugin) { this.plugin = plugin; }

    private Scoreboard board() { return Bukkit.getScoreboardManager().getMainScoreboard(); }

    private Team teamFor(String key, NamedTextColor color) {
        Scoreboard sb = board();
        Team t = sb.getTeam(PREFIX + key);
        if (t == null) t = sb.registerNewTeam(PREFIX + key);
        t.color(color);
        return t;
    }

    /** Glowing for exactly {@code ticks} ticks, outlined in the Soul's colour. */
    void apply(Player p, Soul soul, int ticks) { apply(p, soul.id(), soul.glow(), ticks); }

    /** Same, for any of the 16 team colours (used by Ward's Focus). */
    void apply(Player p, String key, NamedTextColor color, int ticks) {
        remove(p);                                    // never two glows at once
        Scoreboard sb = board();
        PlayerData d = plugin.data.get(p.getUniqueId());
        Team prior = sb.getEntryTeam(p.getName());
        if (prior != null && prior.getName().startsWith(PREFIX)) prior = null;
        d.glowTeamBackup = prior == null ? "" : prior.getName();
        d.glowUntil = System.currentTimeMillis() + ticks * 50L;
        plugin.data.save(d);
        teamFor(key, color).addEntry(p.getName());          // leaves the previous team automatically
        PotionEffect cur = p.getPotionEffect(PotionEffectType.GLOWING);
        if (cur == null || cur.getDuration() < ticks) {     // never shorten a longer glow from elsewhere
            p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, ticks, 0, false, false, false));
        }
        tasks.put(p.getUniqueId(), Bukkit.getScheduler().runTaskLater(plugin, () -> {
            tasks.remove(p.getUniqueId());
            if (p.isOnline()) remove(p);
        }, ticks));
    }

    /** Puts the player back in their old team. Safe to call when no glow is active. */
    void remove(Player p) {
        BukkitTask task = tasks.remove(p.getUniqueId());
        if (task != null) task.cancel();
        PlayerData d = plugin.data.get(p.getUniqueId());
        Scoreboard sb = board();
        Team current = sb.getEntryTeam(p.getName());
        if (current != null && current.getName().startsWith(PREFIX)) {
            current.removeEntry(p.getName());
            String backup = d.glowTeamBackup;
            if (backup != null && !backup.isEmpty()) {
                Team old = sb.getTeam(backup);
                if (old != null) old.addEntry(p.getName());
            }
        }
        if (d.glowUntil != 0 || d.glowTeamBackup != null) {
            d.glowUntil = 0;
            d.glowTeamBackup = null;
            plugin.data.save(d);
        }
    }

    /** Login or enable: repairs a glow that never got cleaned up (crash, reload). */
    void settle(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (tasks.containsKey(p.getUniqueId())) return;
        Team current = board().getEntryTeam(p.getName());
        if ((current != null && current.getName().startsWith(PREFIX)) || d.glowUntil != 0) remove(p);
    }

    void removeAll() {
        for (UUID id : new java.util.ArrayList<>(tasks.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) remove(p);
        }
        tasks.clear();
    }
}
