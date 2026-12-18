package com.soulssmp;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class PlayerData {
    final UUID id;
    Soul soul;
    int shards;
    int energy = -1;          // -1 = not initialised yet
    int maxEnergy;
    int stage;                // current shattered stage, 0 = whole
    int depletions;           // deepest stage reached by running out of energy
    boolean awakened;
    boolean rewarded;
    boolean floating;         // gravity/flight must be restored after a crash or disconnect
    boolean flightBefore;
    int soulSlot = -1;        // slot the Soul occupied when the player died
    boolean strikeArmed;
    long wardUntil;
    double surgeLeft;
    long unbrokenReady;
    long dreadReady;
    boolean dreadInside;      // health is currently inside the Dread Presence band
    double hungerCarry;
    long frozenUntil;         // epoch millis; survives relogs so reconnecting never ends a freeze
    Soul pendingSoul;         // rolled for the awakening, only becomes d.soul once the selection is confirmed
    String glowTeamBackup;    // team the player was in before the awakening glow ("" = none)
    long glowUntil;
    long focusReady;          // Ward Focus cooldown; per player, so switching Souls or relogging never resets it
    final Map<Soul, Long> cooldowns = new HashMap<>();

    PlayerData(UUID id) { this.id = id; }
}
