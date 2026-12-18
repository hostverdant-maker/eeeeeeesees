package com.soulssmp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

enum Soul {
    FROST("&b&l", "Frost Soul", "Ice, freezing and crowd control.", "Frost Nova", 75, 0x55EFFF, 0xB9F7FF,
            List.of("Frozen Touch: 5% chance to slow on melee", "Absolute Zero: immune to freezing", "Frozen Guard: +2% damage and +1 attack speed in snowy or icy biomes"),
            "Freezes nearby players solid for 3s: no moving or turning, but they can still fight and eat"),
    TUFT("&f&l", "Tuft Soul", "Wind, feathers and aerial movement.", "Tuft Dash", 35, 0xA5E9FF, 0xF5FCFF,
            List.of("Featherfall: no fall damage", "Double Jump: one extra jump per airtime, about a Wind Charge high", "Windrunner: +5% speed while sprinting", "Wind Burst: Maces you carry gain Wind Burst II (but deal 5% less damage)"),
            "Powerful dash in the direction you look, then brief Slow Falling"),
    DETERMINATION("&c&l", "Determination Soul", "Endurance and crimson energy.", "Determined Strike", 75, 0xD92745, 0xFF5365,
            List.of("Unbroken Will: Resistance I below 5 hearts", "Last Stand: -5% damage below 30% health"),
            "Your next melee hit deals +10% damage"),
    SPEED("&9&l", "Speed Soul", "Electricity and movement.", "Velocity Burst", 80, 0x347BFF, 0x77E8FF,
            List.of("Quickstep: Speed I", "Aquatic Momentum: about 7% faster in water", "Haste: Haste I"),
            "Speed II and Haste III for 10s"),
    LIFE("&a&l", "Life Soul", "Nature, healing and life energy.", "Life Surge", 90, 0x25D878, 0xA5FF78,
            List.of("Living Essence: half a heart every 16s below 6 hearts", "Vitality: +1 heart", "Natural Recovery: 5% more hunger restored"),
            "Restores 3 hearts over 3s and blooms nearby grass"),
    TIDE("&3&l", "Tide Soul", "Water movement and water attacks.", "Undertow", 85, 0x20BFC1, 0x8FF0EA,
            List.of("Ocean's Grace: Dolphin's Grace I in water", "Deep Breathing: Water Breathing underwater", "Tidal Rhythm: +10% attack speed near water"),
            "1.5 heart armor-piercing pulse that cannot kill"),
    FLAME("&6&l", "Flame Soul", "Fire, heat and offense.", "Fireball", 85, 0xFF9638, 0xFFC94D,
            List.of("Heat Resistance: Fire Resistance", "Ember Touch: 5% chance to ignite for 5s, +3% damage", "Burning Spirit: embers near burning foes", "Volcanic Presence: +5% damage in the Nether or near fire"),
            "Exploding fireball; fails in rain or while burning"),
    WARD("&7&l", "Ward Soul", "Defense, shields and stability.", "Protective Ward", 90, 0x8CB9FF, 0xDCE8F5,
            List.of("Guardian: -5% projectile damage", "Reinforced Spirit: -5% explosion damage", "Focus: sensing a player within 16 blocks blinds you and them for 3s and lights them up (30s cooldown)", "Dread Presence: below 35% health, plunge foes within 22 blocks into Darkness for 5-8s (lower health = longer)"),
            "-15% incoming damage for 5s");

    final String colorCode, plain, display, description, active, activeText;
    final int cooldown;
    final Color main, light;
    final List<String> passives;

    Soul(String code, String name, String description, String active, int cooldown, int main, int light,
         List<String> passives, String activeText) {
        this.colorCode = code;
        this.plain = name;
        this.display = code + name;
        this.description = description;
        this.active = active;
        this.cooldown = cooldown;
        this.main = Color.fromRGB(main);
        this.light = Color.fromRGB(light);
        this.passives = passives;
        this.activeText = activeText;
    }

    /** Closest scoreboard team colour; teams only support the 16 chat colours. */
    NamedTextColor glow() {
        return switch (this) {
            case FROST -> NamedTextColor.AQUA;
            case TUFT -> NamedTextColor.WHITE;
            case DETERMINATION -> NamedTextColor.RED;
            case SPEED -> NamedTextColor.BLUE;
            case LIFE -> NamedTextColor.GREEN;
            case TIDE -> NamedTextColor.DARK_AQUA;
            case FLAME -> NamedTextColor.GOLD;
            case WARD -> NamedTextColor.GRAY;
        };
    }

    /** Extra lines for the information menu: mechanics, bonuses and restrictions. */
    List<String> mechanics() {
        return switch (this) {
            case FROST -> List.of("Frozen targets cannot move, turn, use Ender Pearls,",
                    "Chorus Fruit or movement abilities. They can still",
                    "attack and eat. Other Frost Souls are immune.");
            case TUFT -> List.of("Double jump resets when you land.",
                    "Dash cannot pass through solid blocks.",
                    "Maces are enchanted with Wind Burst II automatically.");
            case DETERMINATION -> List.of("The charged strike stays armed until it lands.",
                    "Cannot recharge while already charged.");
            case SPEED -> List.of("Speed II and Haste III on top of your passives.");
            case LIFE -> List.of("Bloom only affects grass you could normally bone meal.");
            case TIDE -> List.of("Needs a target in line of sight within 12 blocks.",
                    "Armor-piercing but can never kill.");
            case FLAME -> List.of("Fails in rain or while you are burning.",
                    "Fireball damage is capped and respects protection plugins.");
            case WARD -> List.of("Protective Ward never stacks with Resistance.",
                    "Focus: works like a Sculk Sensor within 16 blocks. When it",
                    "senses a player (steps, blocks, chests, combat) a vibration",
                    "marks the spot, you get Blindness I for 3s, and every",
                    "non-friend within 16 blocks gets Blindness I and a",
                    "light-blue Glowing for 3s. 30s cooldown, kept across relogs.",
                    "Dread Presence has a 120s cooldown and ignores Soul Friends.");
        };
    }

    String id() { return name().toLowerCase(java.util.Locale.ROOT); }

    static Soul random(Soul not) {
        Soul s;
        do { s = values()[ThreadLocalRandom.current().nextInt(values().length)]; } while (s == not);
        return s;
    }
}
