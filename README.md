# Souls SMP 2.0 (Paper 1.21.11, Java 21)

**Status:** source only. NOT compiled against Paper and NOT tested on a server (2.1.0 changes were written without a compiler).

## Build and install
1. Build: `gradle build` (JDK 21, Gradle 8.14), or push to GitHub with the hidden `.github` folder and
   run Actions > Build plugin. The jar is in `build/libs/`.
2. Put the jar in `plugins/`. **Upgrading from 1.0: delete `plugins/SoulsSMP/config.yml`** so the new one is created.
3. Give players the new `SoulsSMP_ResourcePack.zip`.
4. Run `/soulstart` once.

## Commands
| Command | Who | Does |
|---|---|---|
| `/soul` | everyone | Soul card; restores a missing Soul item |
| `/soulstart` | admin | Awakening, permanent for later joiners |
| `/soulenergy <player> <set\|add\|remove> <n>` | admin | Change energy |
| `/soulsadmin` | admin | Players, reroll, shards, energy, shattered reset |
| `/soulrecipes` | admin | Soul Shard recipe editor |

Admin means op or `soulssmp.admin`.

## Playing
Hold your Soul in either hand and right-click. Sneak to use it while aiming at a chest or door.
Right-click a Soul Shard to repair one shattered stage, or to store it while whole (max 5).

## Energy: needs your rules
The previous plugin had no energy system, so only the storage and shattering are implemented.
Nothing in gameplay drains energy; only `/soulenergy` and the admin menu do. Ability costs
(`energy-cost`, default 0) never take the last point, so abilities cannot shatter a Soul.
Energy returns to `energy.after-restore` when a Soul becomes whole.

## Textures
The 8 gems are stand-ins. To use your reference image:
`python3 make_textures.py --reference gems.png` (see the script for `--order`), then redistribute the zip.
The glint on the Soul Shard is an animated texture, so it can be cyan. For the real purple glint add
`meta.setEnchantmentGlintOverride(true);` in `SoulItemManager.shard`.

## Changes from 1.0
* Removed: virtual slot, HUD, F activation, death-based shattering, totem and its debuffs.
* Added: energy/shattering, right-click use, awakening, fireball, Dread Presence, new lore and particles.

## Judgment calls to check
* Passives work while the Soul is anywhere in your inventory (`passives.require: held` to change).
* Ward already had Steadfast, so Dread Presence is a fourth passive. `souls.ward.steadfast: false`
  disables Steadfast if you want exactly three.
* Dread Presence only triggers if health lands inside 30-35%; a hit that jumps past it does not.
* After restoring, the next depletion goes one stage deeper than the deepest reached.
* Flame's fireball cooldown is `souls.flame.cooldown` (85s).

## Limits
* Protection plugins are consulted through BlockBreakEvent and damage events. Explosion-specific
  region flags are not read; set `souls.flame.fireball.destroy-blocks: false` if that matters.
* With food or a bow in the main hand, Minecraft may not pass the right-click to the off hand.
* Life Surge bone meal may not be checked by protection plugins (`souls.life.bonemeal`).
* Frost Nova's overlay uses freeze ticks and may slow targets slightly.
* The 5% Aquatic/swim and hunger bonuses are approximations of what vanilla allows.

## Untested: check before going live
Every ability and passive; both hands; no double activation; inventory close leaves the Soul in place;
death and respawn; `/soulenergy` to 0 five times and shard repair; `/soulstart` with several players,
relog mid-animation and server restart; fireball in protected land, in rain and while burning;
Dread Presence through walls; vanilla Ghast Tears look normal; TPS with many players.


## 2.1.0 changes
* New commands (no OP needed): `/withdraw <amount>`, `/friend <player|remove <player>|list>`, `/souls`.
* Soul Energy withdrawn becomes a numbered item; right-click redeems it once. A withdrawal never takes the last point.
* Soul Friends (one-way list) are skipped by every ability, passive bonus and Dread Presence.
* Menus are fully read-only; leaked menu items are deleted.
* Shards: numbered and registered (items.yml); copies and forged ones are removed. Shards are never consumed:
  the number carried (max 5) sets the shard bonus, and right-clicking restores one stage while shattered (3s delay).
  Keep Inventory and shattered deaths return shards/energy to the owner (queued in items.yml if the inventory is full).
  Admin-set shard counts are overwritten by the carried count within a second.
* Frost: Frozen Guard is +2% damage and +1 attack speed in snowy biomes; the active truly freezes players for 3s.
* Ward: Dread Presence gives Darkness 255 within 20-25 blocks for 5-8s (lower health = longer) at 35% health or below.
* Tuft: Wind Charge-height double jump, camera-direction dash (35s), no fall damage, Wind Burst II on Maces, -5% Mace damage, new sounds.
* Awakening: all Souls orbit, one is chosen, the rest vanish, the player floats down, then 1s Blindness and 3s glow in the Soul's team colour.
  Team glow only has 16 colours, so each Soul uses its nearest chat colour. Ward's chat colour is now grey so no two Souls share one.
* Ward: Focus replaces Steadfast: player activity within 16 blocks blinds the Ward player and non-friends nearby (3s) and lights those players up light blue; 30s cooldown.
