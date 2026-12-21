# Knox Stick Aim

The canonical checkout is `~/Zomboid/mods/KnoxStickAimPrototype` in the Mac Steam profile. Close the regular Steam game before editing the live `42/` or `common/` payload.

For mod updates, validate the change, then run `python3 build.py && python3 sync.py` from this checkout. Report the instance results and identify any sync that is pending. See the [sync workflow](README.md#sync-to-the-game-profiles) for target names, compatibility and runtime checks.
