# Knox Stick Aim prototype

Knox Stick Aim brings OldPoint-style right-stick aiming to the stock isometric camera. This prototype targets the first local player in single-player Builds **42.22.2 and 42.23.0** with **ZombieBuddy 2.3.4**.

Equip a firearm and click **R3** to show the compact crosshair. In **0.2.8**, both movement styles start one tile ahead at vanilla firearm height. With the stick centered, the crosshair stays ahead in your initial facing direction until you steer or lock on. If the stick is already tilted when you click R3, it sets the opening direction. After steering, releasing the stick returns the crosshair to its usual center so you can still aim close up.

Pull **R2** to fire and click **R3** again to return to stock controls. Switching away from the firearm exits the mode. R2 always uses the game’s configured input bindings.

While aiming, click **L3** to lock onto a visible zombie. The lock favors a zombie near the crosshair and otherwise picks the closest visible one in range. Gold brackets indicate a lock. Let the right stick center once after selecting a target, then nudge it for small corrections. Press R2 yourself to fire. Click L3 again or hold the stick fully out for a second to release the lock. The lock also releases when the target leaves sight or range. Outside aim mode, L3 follows the normal binding.

In **0.2.7**, **Options → Mods → Knox Stick Aim → Assist toward the head** makes soft assist and L3 lock follow the animated head, including when a zombie leans or crawls. If the animation is unavailable, the crosshair uses an estimated height that stays low for prone zombies. The option defaults to off for torso aim. Normal weapon spread still applies.

The crosshair widens and tightens with native aim uncertainty. Teal guides show nearby soft aim assist, an orange center shows a native valid target, and a brief X confirms a hit.

Under **Options → Mods → Knox Stick Aim → Crosshair movement**, choose **Stepped** for half-tile aim points and a short hold before returning to center. Choose **OldPoint-style** for a continuous screen-space position around the character's feet. Stick angle sets direction and stick deflection sets distance. [OldPoint free-aim mapping](https://github.com/lxf-sinksky/OldPoint/blob/e0e1acdbb8a406720e91f4e8c63413a5ba81ce12/java/src/oldpoint/viewpoint/GamepadAim.java#L86-L105)

**OldPoint-style** is the default when there is no saved selection. **Outward smoothing** controls the ramp in both styles. In OldPoint-style, the radius accelerates and settles along the current stick direction. Use 0 for immediate outward response. **Turn smoothing**, **Return smoothing**, and **Maximum sweep speed** apply to Stepped. Stick sensitivity, soft assist, crosshair size, and the hit marker apply to both styles.

The patch writes the native reticle coordinates after `AimingMode.lerpAiming`. Zomboid uses those coordinates for firearm ballistics and keeps its normal spread, damage, and collision rules. Use stock isometric with Viewpoint and OldPoint disabled.

## Build and check

Run `python3 build.py` from the repository root. The script uses the regular Mac Steam game JVM and cached Eclipse compiler. `--help` lists overrides. The ZIP contains the mod folder laid out for the game's `mods` directory. Enable ZombieBuddy and **Knox Stick Aim (Prototype)** in a disposable single-player test, then approve the prototype JAR when ZombieBuddy asks.

Version **0.2.6** adds 42.23.0 support. Both builds produce the same Java classes. Run `python3 verify.py` after building to exercise all seven ZombieBuddy hooks, stick travel and target lock math without starting the game. Use `--game-app` with another supported Mac game bundle to check that version. The probe uses a temporary Java home and the JAR inside the release ZIP.

**Gameplay verified.** On 2026-12-29, the player confirmed that aiming works well in 0.2.8 on Steam Deck.

For the in-game check, enable **Assist toward the head**, click R3, then click L3 while aiming near a moving zombie. Let the right stick center and check that the gold brackets follow the head. Nudge the stick to check corrections. Fire with R2, release the lock with L3, then try a manual shot. Disable head assist and check that the lock follows the torso. Click R3 again and check normal L3 crouching. The console logs the R3 toggles and L3 lock transitions. Disable the prototype and restart to remove its runtime patches.

## Sync to the game profiles

Work in `~/Zomboid/mods/KnoxStickAimPrototype` on Mac. This checkout also serves as the regular Steam game's mod folder. Close the game before editing the live `42/` and `common/` files.

Run `python3 build.py && python3 sync.py` after a validated update. The sync installs the generated JAR locally and copies the packaged runtime files to the other profiles. Use `python3 sync.py --check` to compare each installed payload against the built ZIP without writing files. Both commands default to the three profiles listed by `python3 sync.py --help`.

| Device | Profiles |
| --- | --- |
| Mac | `mac-steam`, `mac-testing` |
| Steam Deck via the `steamdeck` SSH alias | `deck-living-4223` |

The regular Steam Deck game is excluded from Stick Aim sync. Use `deck-living-4223` for Living World.

Sync verifies the game's stable 42.22.2 or 42.23.0 JAR and confirms the installed mod files match the ZIP. A profile that needs new files waits until its device is out of Project Zomboid. Profiles on other builds, including unrecognized release candidates, are skipped. Mod lists, saves, and launcher settings stay in place.

## Living World 42.23 on Steam Deck

Use `python3 sync.py deck-living-4223` to update only **Living World 42.23**, the active Living World instance. Its mod order starts with ZombieBuddy and KnoxStickAimPrototype.

## Project A-Life on Steam Deck (historical)

The original Project A-Life instance was retired on December 22, 2026. Version **0.2.5** had passed payload checks and the private Proton JVM patch probe there. The `deck-alife` target has been removed. Other profiles running stable 42.22.2 remain supported.
