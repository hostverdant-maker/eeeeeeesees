package com.soulssmp;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.UUID;

public final class SoulsPlugin extends JavaPlugin {
    PlayerDataManager data;
    CooldownManager cooldowns;
    SoulItemManager items;
    SoulShardManager shards;
    SoulEnergyManager energy;
    SoulParticleManager particles;
    SoulSoundManager sounds;
    SoulPassiveManager passives;
    SoulAbilityManager abilities;
    SoulItemListener itemListener;
    FireballManager fireballs;
    AwakeningManager awakening;
    RecipeManager recipes;
    SoulRecipesGUI recipesGui;
    SoulAdminGUI adminGui;
    FriendManager friends;
    ItemRegistry registry;
    ItemGuard guard;
    FreezeManager freezes;
    GlowManager glow;
    SoulsGUI soulsGui;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        migrateConfig();
        friends = new FriendManager(this);
        registry = new ItemRegistry(this);
        freezes = new FreezeManager(this);
        glow = new GlowManager(this);
        guard = new ItemGuard(this);
        data = new PlayerDataManager(this);
        cooldowns = new CooldownManager(this);
        items = new SoulItemManager(this);
        shards = new SoulShardManager(this);
        energy = new SoulEnergyManager(this);
        particles = new SoulParticleManager(this);
        sounds = new SoulSoundManager(this);
        passives = new SoulPassiveManager(this);
        abilities = new SoulAbilityManager(this);
        itemListener = new SoulItemListener(this);
        fireballs = new FireballManager(this);
        awakening = new AwakeningManager(this);
        recipes = new RecipeManager(this);
        recipesGui = new SoulRecipesGUI(this);
        adminGui = new SoulAdminGUI(this);
        soulsGui = new SoulsGUI(this);

        for (Listener l : new Listener[]{new MenuListener(this), shards, passives, abilities, itemListener,
                fireballs, awakening, recipes, guard, freezes}) {
            Bukkit.getPluginManager().registerEvents(l, this);
        }
        recipes.load();
        for (Player p : Bukkit.getOnlinePlayers()) { join(p); freezes.restoreOnline(p); }
        Bukkit.getScheduler().runTaskTimer(this, new Runnable() {
            long ticks;
            @Override public void run() {
                ticks += 5;
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (!p.isDead()) passives.tick(p, ticks);
                }
                passives.tickGlobal(ticks);
                guard.tick(ticks);
            }
        }, 5L, 5L);
    }

    @Override
    public void onDisable() {
        if (data == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) p.closeInventory();
            awakening.abort(p);
            passives.clear(p);
        }
        awakening.abortAll();
        glow.removeAll();
        freezes.releaseAll();
        fireballs.removeAll();
        recipes.unregisterAll();
        data.saveAll();
    }

    /** Called on join, respawn and enable. */
    void join(Player p) {
        PlayerData d = data.get(p.getUniqueId());
        energy.init(d);
        awakening.restore(p);        // recovers from a crash during an animation
        glow.settle(p);
        items.sync(p);
        passives.refresh(p);
        if (awakening.started() && !d.awakened) {
            // Give the client a moment to load before the animation starts.
            Bukkit.getScheduler().runTaskLater(this, () -> awakening.begin(p), 40L);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName();
        if (name.equals("withdraw")) {
            if (sender instanceof Player p) guard.withdraw(p, args);
            else sender.sendMessage("Only players can withdraw Soul Energy.");
            return true;
        }
        if (name.equals("friend")) {
            if (sender instanceof Player p) friendCommand(p, args);
            else sender.sendMessage("Only players have Soul Friends.");
            return true;
        }
        if (name.equals("souls")) {
            if (sender instanceof Player p) soulsGui.openMain(p);
            return true;
        }
        if (name.equals("soul")) {
            if (sender instanceof Player p) {
                items.sync(p);      // gives back a missing Soul without moving an existing one
                itemListener.openInfo(p);
            }
            return true;
        }
        if (sender instanceof Player p && !isAdmin(p)) {
            p.sendMessage(Text.of("&cYou do not have permission."));
            return true;
        }
        if (name.equals("soulstart")) {
            sender.sendMessage(Text.of("&aSoul awakening is active. Started for " + awakening.startEvent() + " player(s)."));
        } else if (name.equals("soulenergy")) {
            energyCommand(sender, args);
        } else if (sender instanceof Player p) {
            if (name.equals("soulsadmin")) adminGui.openPlayers(p, 0);
            else recipesGui.openMain(p, null);
        }
        return true;
    }

    private void friendCommand(Player p, String[] args) {
        UUID me = p.getUniqueId();
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            var list = friends.list(me);
            if (list.isEmpty()) { p.sendMessage(Text.of("&7You have no Soul Friends. Use &f/friend <player>&7.")); return; }
            String names = list.stream().map(id -> {
                String n = Bukkit.getOfflinePlayer(id).getName();
                return n == null ? id.toString() : n;
            }).sorted().collect(java.util.stream.Collectors.joining(", "));
            p.sendMessage(Text.of("&bSoul Friends: &f" + names));
            return;
        }
        boolean remove = args[0].equalsIgnoreCase("remove");
        if (remove && args.length != 2 || !remove && args.length != 1) {
            p.sendMessage(Text.of("&cUsage: /friend <player>, /friend remove <player> or /friend list"));
            return;
        }
        String name = remove ? args[1] : args[0];
        if (remove) {
            UUID target = null;
            for (UUID id : friends.list(me)) {
                String n = Bukkit.getOfflinePlayer(id).getName();
                if (n != null && n.equalsIgnoreCase(name)) target = id;
            }
            if (target == null || !friends.remove(me, target)) {
                p.sendMessage(Text.of("&c" + name + " is not on your Soul Friend list."));
                return;
            }
            p.sendMessage(Text.of("&7Removed &f" + name + " &7from your Soul Friends."));
            return;
        }
        Player target = Bukkit.getPlayerExact(name);
        if (target == null) { p.sendMessage(Text.of("&cThere is no online player named " + name + ".")); return; }
        if (target.equals(p)) { p.sendMessage(Text.of("&cYou cannot friend yourself.")); return; }
        if (!friends.add(me, target.getUniqueId())) {
            p.sendMessage(Text.of("&e" + target.getName() + " is already your Soul Friend."));
            return;
        }
        p.sendMessage(Text.of("&a" + target.getName() + " is now your Soul Friend. Your Soul will never harm them."));
    }

    @Override
    public java.util.List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equals("friend")) return java.util.List.of();
        java.util.List<String> out = new java.util.ArrayList<>();
        if (args.length == 1) { out.add("remove"); out.add("list"); }
        if (args.length == 1 || args.length == 2 && args[0].equalsIgnoreCase("remove")) {
            for (Player o : Bukkit.getOnlinePlayers()) out.add(o.getName());
        }
        String last = args[args.length - 1].toLowerCase(java.util.Locale.ROOT);
        out.removeIf(s -> !s.toLowerCase(java.util.Locale.ROOT).startsWith(last));
        return out;
    }

    /** Applies value changes from older versions to an existing config.yml (only keys this update changed). */
    private void migrateConfig() {
        var c = getConfig();
        if (c.getInt("config-version", 1) < 4) { c.set("souls.tuft.fall-reduction", 1.0); }
        if (c.getInt("config-version", 1) >= 3) {
            c.set("config-version", 4);
            saveConfig();
            return;
        }
        c.set("souls.tuft.cooldown", 35);
        c.set("souls.tuft.fall-reduction", 0.45);
        c.set("souls.tuft.double-jump-power", 0.9);
        c.set("souls.tuft.dash-power", 1.5);
        c.set("souls.ward.dread", null);
        c.set("souls.ward.dread.trigger-percent", 35);
        c.set("souls.ward.dread.radius", 22);
        c.set("souls.ward.dread.min-seconds", 5);
        c.set("souls.ward.dread.max-seconds", 8);
        c.set("souls.ward.dread.amplifier", 255);
        c.set("souls.ward.dread.cooldown", 120);
        c.set("config-version", 4);
        saveConfig();
    }

    private void energyCommand(CommandSender sender, String[] args) {
        Player target = args.length == 3 ? Bukkit.getPlayerExact(args[0]) : null;
        if (target == null) {
            sender.sendMessage("Usage: /soulenergy <online player> <set|add|remove> <amount>");
            return;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            sender.sendMessage("The amount must be a whole number.");
            return;
        }
        amount = Math.max(0, Math.min(1_000_000, amount));
        PlayerData d = data.get(target.getUniqueId());
        switch (args[1].toLowerCase(java.util.Locale.ROOT)) {
            case "set" -> energy.set(target, amount);
            case "add" -> energy.set(target, d.energy + amount);
            case "remove" -> energy.set(target, d.energy - amount);
            default -> {
                sender.sendMessage("Use set, add or remove.");
                return;
            }
        }
        sender.sendMessage(target.getName() + ": energy " + d.energy + "/" + d.maxEnergy + ", shattered stage " + d.stage);
    }

    static boolean isAdmin(Player p) {
        return p.isOp() || p.hasPermission("soulssmp.admin");
    }
}
