# PvP Trainer (Minecraft Java 26.2, Fabric)

**Status: not compiled against Minecraft and not tested in game.** Only the scoring logic has been run.

## Build and install
1. Easiest: push this folder to a GitHub repository. The `build` workflow produces the jar as an artifact.
2. Or locally with JDK 25: `./gradlew build`. The jar is in `build/libs/`.
3. Install Fabric Loader 0.19.3+ for 26.2, then put Fabric API and the mod jar in `mods/`.

If the build fails, send me the whole log. To try it from the project: `./gradlew runClient`.

Back up any world you care about, or make a new test world.

## Commands
- `/pvptrain start [drill] [difficulty] [kit]` (difficulty: dummy, easy, medium, hard)
- `/pvptrain stop` restores inventory, position, game mode, health and food.

Status effects are **not** restored.

## Controls
- **P**: menu (rebind in Controls). Everything else is your normal Minecraft controls.

## How it works
- The arena is in its own dimension (`pvptrainer:arena`), so your terrain is never edited.
- Before your inventory is touched, it is saved to `pvptrainer-restore.json` in the world folder. It is restored on stop, or on your next join after a crash.
- Lethal hits are cancelled, so neither side drops items.
- Singleplayer only. Opening to LAN ends the round.
- The mod reads your input for timing. It never aims, clicks, switches or moves for you.

## Drills
A round ends when you reach the target or run out of attempts.

| ID | Drill | Goal | Pass | Tip |
|---|---|---|---|---|
| `sword_timing` | Timing | Hit only at full charge | 16 of 20 | Wait for the meter to fill |
| `sword_spacing` | Spacing | Land hits from far away without being hit | 10 of 13 | Step in, swing, step out |
| `sword_crits` | Crits | Land critical hits | 7 of 10 | Jump, hit on the way down, stop sprinting |
| `sword_reset` | Sprint reset | Sprint hits in a row (W-tap or S-tap) | 9 of 15 | Release W, press again, sprint |
| `sword_fight` | Full fight | Beat the bot | 1 of 1 | Charge, space, combo |
| `axe_block` | Block timing | Block the bot's attacks | 8 of 10 | Raise the shield early |
| `axe_disable` | Shield disable | Disable a raised shield | 7 of 10 | Use the axe |
| `axe_swap` | Axe to sword | Disable, then hit with the sword quickly | 6 of 10 | Disable then press your sword key |
| `axe_bait` | Bait | Draw a block, hit after the shield drops | 5 of 10 | Step in, hold back, then strike |
| `axe_fight` | Full fight | Beat the bot | 1 of 1 | Axe their shield |
| `mace_basic` | Smash | Smash from the ledge | 7 of 10 | Drop off the ledge onto the bot |
| `mace_wind` | Wind charge smash | Launch with a wind charge and smash | 6 of 10 | Throw down, then aim at the bot |
| `mace_land` | Safe landing | Fall without taking damage | 7 of 10 | Use a wind charge just before landing |
| `mace_elytra` | Elytra smash | Glide in, swap off elytra, smash | 4 of 10 | Climb, stop gliding above the bot |
| `mace_fight` | Full fight | Win using your mace variants | 1 of 1 | Density when high, Breach when low |
| `spear_jab` | Jab spacing | Jab from the far end of reach | 8 of 10 | Keep the bot at 3 to 4.5 blocks |
| `spear_charge` | Charge | Hold use and run into the bot | 6 of 10 | Sprint first, then hold use |
| `spear_lunge` | Lunge | Connect a lunge | 7 of 10 | Keep hunger at 7 or more |
| `spear_fight` | Full fight | Beat the bot | 1 of 1 | Keep your distance |
| `cart_order` | Order | Rail, TNT minecart, then ignite | 10 of 15 | Rail first |
| `cart_speed` | Speed | Set the cart quickly | 5 of 10 | Practise the hotbar rhythm |
| `cart_arrow` | Flaming arrow | Explode the cart with a flame arrow | 7 of 10 | Back off before shooting |
| `cart_fight` | Full fight | Cart the bot and survive | 1 of 1 | Watch your distance |

## Tuning
Edit `config/pvptrainer/drills.json`, `kits.json` and `bots.json`. They are re-read when a round starts.
After updating the mod, delete them to get new defaults. History is in `config/pvptrainer/history.json`.

## Limits
- Crits are detected from damage being above the weapon's attack value, so Strength effects would confuse it.
- "Bait" means hitting within a second after the bot lowers its shield.
- Cart timing is measured from your clicks. A click that places nothing still counts as a step.
- Bots walk, strafe, jump at walls, block, attack and eat. They do not use maces, spears, bows or carts.
- Crystal, UHC, bow/crossbow, pearl and totem drills are not included.

## Check in game, in this order
1. The game starts with the mod and P opens the menu.
2. Start Sword > Timing: after about 2 seconds you are in the arena with a kit and a bot.
3. `/pvptrain stop`: items, armor, offhand and position are exactly as before. Test this with junk items first.
4. Start a round, force-close the game, rejoin: items come back.
5. The bot moves, takes knockback and attacks on medium.
6. The HUD charge matches the crosshair indicator.
7. One drill per module records both a success and a failure with a sensible reason.
