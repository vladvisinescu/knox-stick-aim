# Knox Stick Aim prototype

Knox Stick Aim brings OldPoint-style right-stick aiming to the stock isometric camera. This prototype targets the first local player in single-player Builds **42.22.2 and 42.23.0** with **ZombieBuddy 2.3.4**.

Equip a firearm and click **R3** to show the compact crosshair. Move the right stick to aim, pull **R2** to fire, and click **R3** again to return to stock controls. Switching away from the firearm exits the mode. R2 always uses the game’s configured input bindings.

While aiming, click **L3** to lock onto a visible zombie. The lock favors a zombie near the crosshair and otherwise picks the closest visible one in range. Gold brackets show that the crosshair is tracking its torso. Use the right stick to make small corrections and press R2 yourself to fire. Click L3 again or hold the stick fully out for a second to release the lock. The lock also releases when the target leaves sight or range. Outside aim mode, L3 follows the normal binding.

The crosshair widens and tightens with native aim uncertainty. Teal guides show nearby soft aim assist, an orange center shows a native valid target, and a brief X confirms a hit.

Under **Options → Mods → Knox Stick Aim → Crosshair movement**, choose **Stepped** for half-tile aim points and a short hold before returning to center. Choose **OldPoint-style** for a continuous screen-space position around the character's feet. Stick angle sets direction and stick deflection sets distance. [OldPoint free-aim mapping](https://github.com/lxf-sinksky/OldPoint/blob/e0e1acdbb8a406720e91f4e8c63413a5ba81ce12/java/src/oldpoint/viewpoint/GamepadAim.java#L86-L105)

**OldPoint-style** is the default when there is no saved selection. **Outward smoothing** controls the ramp in both styles. In OldPoint-style, the radius accelerates and settles along the current stick direction. Use 0 for immediate outward response. **Turn smoothing**, **Return smoothing**, and **Maximum sweep speed** apply to Stepped. Stick sensitivity, soft assist, crosshair size, and the hit marker apply to both styles.

The patch writes the native reticle coordinates after `AimingMode.lerpAiming`. Zomboid uses those coordinates for firearm ballistics and keeps its normal spread, damage, and collision rules. Use stock isometric with Viewpoint and OldPoint disabled.

## Build and check

Run `python3 build.py` from the repository root. The script uses the regular Mac Steam game JVM and cached Eclipse compiler. `--help` lists overrides. The ZIP contains the mod folder laid out for the game's `mods` directory. Enable ZombieBuddy and **Knox Stick Aim (Prototype)** in a disposable single-player test, then approve the prototype JAR when ZombieBuddy asks.

Version **0.2.6** adds 42.23.0 support. Both builds produce the same Java classes. Run `python3 verify.py` after building to exercise all seven ZombieBuddy hooks, stick travel and target lock math without starting the game. Use `--game-app` with another supported Mac game bundle to check that version. The probe uses a temporary Java home and the JAR inside the release ZIP.

For the in-game check, click R3, then click L3 with a zombie near the crosshair. Check for gold brackets and confirm that the crosshair tracks as the zombie moves. Fire with R2, release the lock with L3, then try a manual shot. Click R3 again and check normal L3 crouching. The console logs the R3 toggles and L3 lock transitions. Disable the prototype and restart to remove its runtime patches.

## Sync to the game profiles

Work in `~/Zomboid/mods/KnoxStickAimPrototype` on Mac. This checkout also serves as the regular Steam game's mod folder. Close the game before editing the live `42/` and `common/` files.

Run `python3 build.py && python3 sync.py` after a validated update. The sync installs the generated JAR locally and copies the packaged runtime files to the other profiles. Use `python3 sync.py --help` for profile names and `python3 sync.py --check` to compare each installed payload against the built ZIP. Deck targets connect through the `steamdeck` SSH alias.

The regular Steam Deck game is excluded from Stick Aim sync. Use `deck-living-4223` for Living World.

Sync verifies the game's stable 42.22.2 or 42.23.0 JAR and confirms the installed mod files match the ZIP. A profile that needs new files waits until its device is out of Project Zomboid. Profiles on other builds, including unrecognized release candidates, are skipped. Mod lists, saves, and launcher settings stay in place. The Knox Isometric profiles use Viewpoint and OldPoint, so keep this mod disabled there while those are active.

## Living World 42.23 on Steam Deck

Use `python3 sync.py deck-living-4223` for the separate 42.23 instance. The active mod order starts with ZombieBuddy and KnoxStickAimPrototype. The original Living World entry still targets Project-ALife-Deck. Keep the two shortcuts and controller profiles independent.

## Original Deck Project A-Life installation

The Project A-Life shortcut loads ZombieBuddy 2.3.4 through `-javaagent:ZombieBuddy.jar`. The Deck default profile and `Sandbox/2026-12-06_00-31-46` each enable `ZombieBuddy` and `KnoxStickAimPrototype`. Version **0.2.5** passed payload checks and the private Proton JVM patch probe. Launch Project A-Life and approve the updated **Knox Stick Aim (Prototype)** JAR when ZombieBuddy presents it. Gameplay is pending.

Close Project A-Life before rollback. `Rollback/knox-stick-aim-v025-20261206-190012Z-5f8uetbn` holds prototype 0.2.4, its installation record, and the Deck check for 0.2.5. `Rollback/knox-stick-aim-20261206-001821Z-y10sid2e` holds the pre-install JVM options, default and save mod lists, and installation record. The initial deployment added `Game/ProjectZomboid/ZombieBuddy.jar` and the `ZombieBuddy` and `KnoxStickAimPrototype` folders in `UserHome/Zomboid/mods`.
