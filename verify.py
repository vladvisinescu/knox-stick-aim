#!/usr/bin/env python3
"""Exercise the packaged mod against a supported game without starting Project Zomboid."""

import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZipFile

from build import DEFAULT_APP, DEFAULT_COMPILER, JAR, MOD_ID, ROOT
from sync import SUPPORTED_GAMES

HOOKS = {
    "zombie.input.AimingMode": ["lerpAiming"],
    "zombie.characters.component.CharacterInputComponent": [
        "isPrecisionAimKeyDownInternal", "isCrouchButtonDown"
    ],
    "zombie.iso.sprite.IsoReticle": ["render", "setChance", "hasTarget", "setAimPenalty"],
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--game-app", type=Path, default=DEFAULT_APP)
    parser.add_argument("--compiler", type=Path, default=DEFAULT_COMPILER)
    args = parser.parse_args()
    contents = args.game_app.resolve() / "Contents"
    java = contents / "PlugIns/jre-aarch64/Contents/Home/bin/java"
    game = contents / "Java/projectzomboid.jar"
    loader = contents / "Java/ZombieBuddy.jar"
    version = SUPPORTED_GAMES.get(hashlib.sha256(game.read_bytes()).hexdigest())
    if not version:
        parser.error("Unknown game JAR. Verify the game version and patch targets first.")
    with tempfile.TemporaryDirectory(prefix="knox-check-") as directory:
        tmp = Path(directory)
        mod = tmp / JAR.name
        with ZipFile(ROOT / f"{MOD_ID}.zip") as package:
            mod.write_bytes(package.read(f"{MOD_ID}/{JAR.as_posix()}"))
        cp = f"{game}:{loader}:{mod}"
        jvm = [str(java), f"-Duser.home={tmp}", "-Djava.awt.headless=true", "-Dzomboid.steam=0"]
        subprocess.run(jvm + ["-jar", str(args.compiler.resolve()), "-17", "-proc:none",
            "-cp", cp, "-d", directory, str(ROOT / "tests/CompatibilityProbe.java")],
            cwd=tmp, check=True)
        result = subprocess.run(jvm + [f"-javaagent:{loader}", "-cp", f"{directory}:{cp}",
            "knoxstickaim.CompatibilityProbe"], cwd=tmp, text=True,
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        missing = []
        for cls, methods in HOOKS.items():
            if f"[ZB] Transformed: {cls} (" not in result.stdout:
                missing.append(cls)
            for method in methods:
                if f"[ZB] patching {cls}.{method} with 1 advice" not in result.stdout:
                    missing.append(f"{cls}.{method}")
        if result.returncode or missing or "Knox Stick Aim checks passed" not in result.stdout:
            raise SystemExit(f"{result.stdout}\nMissing hooks: {missing}")
        print(f"{version}: seven hooks applied, stick and lock checks passed")


if __name__ == "__main__":
    main()
