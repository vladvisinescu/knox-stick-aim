# Knox Stick Aim prototype

Knox Stick Aim brings OldPoint-style right-stick aiming to the stock isometric camera. This prototype targets the first local player in single-player Build **42.22.2** with **ZombieBuddy 2.3.4**.

Equip a firearm and click **R3** to show the compact crosshair. Move the right stick to aim, pull **R2** to fire, and click **R3** again to return to stock controls. Switching away from the firearm exits the mode. R2 always uses the game’s configured input bindings.

The reticle aims at half-tile intersections with a small margin between adjacent points. When the stick centers, it holds briefly and then eases back toward your character over about a second. Outward movement responds faster. The crosshair widens and tightens with native aim uncertainty. Teal guides show nearby aim assist, an orange center shows a native valid target, and a brief X confirms a hit. **Options → Mods → Knox Stick Aim** controls stick sensitivity, assist strength, head bias, crosshair size, and the hit marker.

The patch writes the native reticle coordinates after `AimingMode.lerpAiming`. Zomboid uses those coordinates for firearm ballistics and keeps its normal spread, damage, and collision rules. Use stock isometric with Viewpoint and OldPoint disabled.

## Build and check

Run `python3 build.py` from the repository root. The script uses the installed Mac game JVM and cached Eclipse compiler. `--help` lists overrides. The ZIP contains the mod folder laid out for the game's `mods` directory. Enable ZombieBuddy and **Knox Stick Aim (Prototype)** in a disposable single-player test, then approve the prototype JAR when ZombieBuddy asks.

Build 42.22.2 and ZombieBuddy 2.3.4 passed offline checks on Mac and Deck. The probes verified the input and reticle hooks, the stick curve, the half-tile release margin, and the brief hold followed by the slower return.

For the in-game check, click R3 with the stick centered, verify that the crosshair appears, and shoot at two separated targets with R2. Check that the X appears on a hit and the second R3 click returns to the stock reticle. The console logs `[KnoxStickAim] R3 aim on` and `[KnoxStickAim] R3 aim off` on the two transitions. Disable the prototype and restart to remove its runtime patches.

## Deck Project A-Life installation

The Project A-Life shortcut loads ZombieBuddy 2.3.4 through `-javaagent:ZombieBuddy.jar`. The Deck default profile and `Sandbox/2026-12-06_00-31-46` each enable `ZombieBuddy` and `KnoxStickAimPrototype`. Version **0.2.2** passed payload checks and the private Proton JVM patch probe. Launch Project A-Life and approve the updated **Knox Stick Aim (Prototype)** JAR when ZombieBuddy presents it. Gameplay is pending.

Close Project A-Life before rollback. `Rollback/knox-stick-aim-v022-20261206-013015Z-d4u1cgk2` holds prototype 0.2.1, its installation record, and the Deck check for 0.2.2. `Rollback/knox-stick-aim-20261206-001821Z-y10sid2e` holds the pre-install JVM options, default and save mod lists, and installation record. The initial deployment added `Game/ProjectZomboid/ZombieBuddy.jar` and the `ZombieBuddy` and `KnoxStickAimPrototype` folders in `UserHome/Zomboid/mods`.
