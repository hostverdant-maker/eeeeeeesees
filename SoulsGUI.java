package com.soulssmp;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.ArrayList;
import java.util.List;

/** /souls: a read-only encyclopedia of every Soul. Clicking only navigates; it never grants anything. */
final class SoulsGUI {
    private static final int[] SLOTS = {10, 12, 14, 16, 28, 30, 32, 34};
    private final SoulsPlugin plugin;

    SoulsGUI(SoulsPlugin plugin) { this.plugin = plugin; }

    private double cfg(String path, double def) { return plugin.getConfig().getDouble(path, def); }

    private static ItemStack pane(Material m) { return SoulItemManager.icon(m, " "); }

    private static String[] wrap(String color, String text, int width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() + word.length() + 1 > width && line.length() > 0) {
                lines.add(color + line);
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) lines.add(color + line);
        return lines.toArray(String[]::new);
    }

    private static String[] join(String[]... parts) {
        List<String> all = new ArrayList<>();
        for (String[] part : parts) all.addAll(List.of(part));
        return all.toArray(String[]::new);
    }

    void openMain(Player p) {
        Menu menu = new Menu(45, "&8Souls");
        Material[] border = {Material.PURPLE_STAINED_GLASS_PANE, Material.MAGENTA_STAINED_GLASS_PANE};
        for (int i = 0; i < 45; i++) {
            if (i < 9 || i >= 36 || i % 9 == 0 || i % 9 == 8) menu.set(i, pane(border[(i / 9 + i % 9) % 2]));
        }
        menu.set(4, SoulItemManager.icon(Material.BOOK, "&d&lThe Souls", "&7Every Soul in the world.", "&7Click one to learn how it works."));
        Soul[] souls = Soul.values();
        for (int i = 0; i < souls.length && i < SLOTS.length; i++) {
            Soul s = souls[i];
            ItemStack icon = plugin.items.guiIcon(s, "&8Passives: &7" + s.passives.size(),
                    "&8Active: " + s.colorCode.replace("&l", "") + s.active, "", "&eClick for details");
            menu.set(SLOTS[i], icon, c -> openInfo(p, s));
        }
        menu.set(40, SoulItemManager.icon(Material.BARRIER, "&c&lClose"), c -> p.closeInventory());
        menu.open(p);
    }

    void openInfo(Player p, Soul s) {
        Menu menu = new Menu(54, "&8" + s.plain);
        Material glass = switch (s) {
            case FROST -> Material.LIGHT_BLUE_STAINED_GLASS_PANE;
            case TUFT -> Material.WHITE_STAINED_GLASS_PANE;
            case DETERMINATION -> Material.RED_STAINED_GLASS_PANE;
            case SPEED -> Material.BLUE_STAINED_GLASS_PANE;
            case LIFE -> Material.LIME_STAINED_GLASS_PANE;
            case TIDE -> Material.CYAN_STAINED_GLASS_PANE;
            case FLAME -> Material.ORANGE_STAINED_GLASS_PANE;
            case WARD -> Material.LIGHT_GRAY_STAINED_GLASS_PANE;
        };
        for (int i = 0; i < 54; i++) if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) menu.set(i, pane(glass));

        menu.set(4, plugin.items.guiIcon(s));

        int[] passiveSlots = {19, 20, 21, 22};
        for (int i = 0; i < s.passives.size() && i < passiveSlots.length; i++) {
            String[] parts = s.passives.get(i).split(": ", 2);
            menu.set(passiveSlots[i], SoulItemManager.icon(Material.PAPER, s.colorCode + parts[0],
                    join(new String[]{"&8&lPassive"}, wrap("&7", parts.length > 1 ? parts[1] : "", 34))));
        }

        double cooldown = cfg("souls." + s.id() + ".cooldown", s.cooldown);
        List<String> effects = new ArrayList<>(List.of(effectLines(s)));
        menu.set(24, SoulItemManager.icon(Material.NETHER_STAR, s.colorCode + s.active,
                join(new String[]{"&8&lActive ability"}, wrap("&7", s.activeText, 34), new String[]{""},
                        new String[]{"&f&lEffects"}, effects.stream().map(l -> "&7" + l).toArray(String[]::new), new String[]{""},
                        new String[]{"&f&lCooldown: &7" + (int) cooldown + "s", "&f&lControl: &7Right-click your Soul"})));

        menu.set(31, SoulItemManager.icon(Material.BOOK, "&e&lSpecial mechanics",
                s.mechanics().stream().map(l -> "&7" + l).toArray(String[]::new)));

        menu.set(33, SoulItemManager.icon(Material.GHAST_TEAR, "&b&lBonuses and restrictions",
                "&7+1% active strength per stored Soul Shard (max 5).",
                "&7Shards also cut the cooldown by up to 6%.",
                "&7Passives work while you carry your Soul.",
                "&cA shattered Soul loses all powers until",
                "&crestored with Soul Shards.",
                "&7Your Soul Friends (/friend) are never hurt",
                "&7or affected by your Soul."));

        menu.set(45, SoulItemManager.icon(Material.ARROW, "&e&lBack", "&7Return to all Souls."), c -> openMain(p));
        menu.set(49, SoulItemManager.icon(Material.BARRIER, "&c&lClose"), c -> p.closeInventory());
        menu.open(p);
    }

    private String[] effectLines(Soul s) {
        String id = "souls." + s.id() + ".";
        return switch (s) {
            case FROST -> new String[]{"Radius: " + (int) cfg(id + "nova-radius", 6) + " blocks",
                    "Freezes players solid for " + (int) cfg(id + "freeze-seconds", 3) + "s",
                    "Mobs are rooted for the same time"};
            case TUFT -> new String[]{"Dash in the direction you look",
                    "Slow Falling for " + (int) cfg(id + "slow-falling-seconds", 2) + "s afterwards"};
            case DETERMINATION -> new String[]{"Next melee hit: +" + (int) (cfg(id + "strike-bonus", 0.10) * 100) + "% damage"};
            case SPEED -> new String[]{"Speed II and Haste III for " + (int) cfg(id + "duration", 10) + "s"};
            case LIFE -> new String[]{"Heals " + (int) (cfg(id + "surge-health", 6) / 2) + " hearts over 3s",
                    "Blooms grass within " + (int) cfg(id + "bloom-radius", 5) + " blocks"};
            case TIDE -> new String[]{"Range: " + (int) cfg(id + "range", 12) + " blocks",
                    (cfg(id + "undertow-damage", 3) / 2) + " hearts, ignores armor, cannot kill"};
            case FLAME -> new String[]{"Explosive fireball, up to " + (int) cfg(id + "fireball.damage", 6) + " damage",
                    "Fails in rain or while burning"};
            case WARD -> new String[]{"-" + (int) (cfg(id + "shield-reduction", 0.15) * 100) + "% damage taken for "
                    + (int) cfg(id + "shield-duration", 5) + "s"};
        };
    }
}
