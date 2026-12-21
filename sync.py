#!/usr/bin/env python3
"""Sync the compiled Knox Stick Aim payload to the local game profiles."""

import argparse
from base64 import b64encode
import fcntl
import hashlib
import os
from io import BytesIO
from pathlib import Path
import re
import shlex
import stat
import subprocess
import sys
import tempfile
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parent
MOD = "KnoxStickAimPrototype"
JAR = Path(f"42/media/java/client/{MOD}.jar")
SUPPORTED_GAMES = {
    "3c4a7c5f149d784758c6fb5f8fa85f3a21d572e38bc081400e89035f8120d287": "42.22.2",
    "88987df1947615122ef2e565f16ea61ad8c090e32107efed7511416ca45e436f": "42.23.0",
}
MAC_STEAM = "Library/Application Support/Steam/steamapps/common/ProjectZomboid/Project Zomboid.app"
MAC_KNOX = "PZ-Instances/Knox-Isometric-Mac"
DECK_STEAM = ".local/share/Steam/steamapps"
DECK_KNOX = "PZ-Instances/Knox-Isometric-Deck"
DECK_ALIFE = "PZ-Instances/Project-ALife-Deck"
DECK_LIVING = "PZ-Instances/LivingWorld-42.23"
MAC = {
    "mac-steam": (f"{MAC_STEAM}/Contents/Java", "Zomboid/mods"),
    "mac-knox": (f"{MAC_KNOX}/Game/Knox Isometric.app/Contents/Java", f"{MAC_KNOX}/UserHome/Zomboid/mods"),
    "mac-testing": ("Applications/PZ Testing/Game/PZ Testing.app/Contents/Java", "Applications/PZ Testing/UserData/mods"),
}
DECK = {
    "deck-living-4223": (f"{DECK_LIVING}/Game/ProjectZomboid", f"{DECK_LIVING}/UserHome/Zomboid/mods"),
    "deck-steam": (f"{DECK_STEAM}/common/ProjectZomboid",
                   f"{DECK_STEAM}/compatdata/108600/pfx/drive_c/users/steamuser/Zomboid/mods"),
    "deck-knox": (f"{DECK_KNOX}/Game/ProjectZomboid", f"{DECK_KNOX}/UserHome/Zomboid/mods"),
    "deck-alife": (f"{DECK_ALIFE}/Game/ProjectZomboid", f"{DECK_ALIFE}/UserHome/Zomboid/mods"),
}
CANONICAL = Path.home() / "Zomboid/mods" / MOD


def read_payload(data):
    files = {}
    with ZipFile(BytesIO(data)) as archive:
        for entry in archive.infolist():
            parts = entry.filename.rstrip("/").split("/")
            if (len(parts) < 2 or parts[0] != MOD or parts[1] not in ("42", "common")
                    or any(part in ("", ".", "..") or "\\" in part for part in parts)
                    or stat.S_ISLNK(entry.external_attr >> 16)):
                raise ValueError(f"Unexpected archive member: {entry.filename}")
            if entry.is_dir():
                continue
            if len(parts) < 3:
                raise ValueError(f"Unexpected file: {entry.filename}")
            path = Path(*parts[1:])
            if path in files:
                raise ValueError(f"Duplicate file: {entry.filename}")
            files[path] = archive.read(entry)
    if not {JAR, Path("42/mod.info")} <= files.keys():
        raise ValueError("The package is missing its Java JAR or mod.info.")
    return files


def live_files(folder):
    files = {}
    for branch in ("42", "common"):
        tree = folder / branch
        for path in (tree, *tree.rglob("*")):
            if path.is_symlink():
                raise ValueError(f"Found a symlink in the payload: {path}")
            if path.is_file() and not path.name.startswith("."):
                files[path.relative_to(folder)] = path.read_bytes()
    return files


def game_running():
    processes = subprocess.check_output(["ps", "-ax", "-o", "command="], text=True)
    return re.search(
        r"(?i)(?:zombie\.gameStates\.MainScreenState\b|(?:^|[/\\ ])ProjectZomboid(?:64|32)?(?:\.exe|\b)|"
        r"/Contents/MacOS/[^\n]*(?:Zomboid|Knox Isometric|PZ Testing))",
        processes,
        re.MULTILINE,
    ) is not None


def install(target, files, canonical):
    if canonical:
        destination = target / JAR
        destination.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=destination.parent) as temp:
            staged = Path(temp) / destination.name
            staged.write_bytes(files[JAR])
            staged.replace(destination)
        return

    with tempfile.TemporaryDirectory(prefix=".knox-stick-aim-", dir=target.parent) as temp:
        staged = Path(temp) / "payload"
        for branch in ("42", "common"):
            (staged / branch).mkdir(parents=True)
        for path, data in files.items():
            destination = staged / path
            destination.parent.mkdir(parents=True, exist_ok=True)
            destination.write_bytes(data)
        if live_files(staged) != files:
            raise OSError("Staged payload verification failed.")
        previous = Path(temp) / "previous"
        if target.exists():
            target.rename(previous)
        try:
            staged.rename(target)
            if live_files(target) != files:
                raise OSError("Installed payload verification failed.")
        except (OSError, ValueError):
            if target.exists():
                target.rename(staged)
            if previous.exists():
                previous.rename(target)
            raise


def sync_target(name, settings, files, check):
    game, mods = (Path.home() / path for path in settings)
    target = mods / MOD
    canonical = target == CANONICAL and name == "mac-steam"
    if not (game / "projectzomboid.jar").is_file() or not mods.is_dir():
        return "missing game or mod directory", False
    game_hash = hashlib.sha256()
    with (game / "projectzomboid.jar").open("rb") as native_jar:
        for chunk in iter(lambda: native_jar.read(1024 * 1024), b""):
            game_hash.update(chunk)
    if game_hash.hexdigest() not in SUPPORTED_GAMES:
        return "skipped, unsupported game build", True
    if target.is_symlink() or (target.exists() and not target.is_dir()):
        raise ValueError(f"Expected a real mod directory at {target}")
    if not canonical and (target / ".git").exists():
        raise ValueError(f"Found a Git checkout at the instance destination: {target}")
    if live_files(target) == files:
        return "current (payload verified)", True
    if check:
        return "sync required", False
    # Serialize writers for the same profile and recheck after taking the lock.
    # This leaves no lock file in the mod directory.
    lock = os.open(mods, os.O_RDONLY)
    try:
        fcntl.flock(lock, fcntl.LOCK_EX)
        if live_files(target) == files:
            return "current (payload verified)", True
        if game_running():
            return "pending, close Project Zomboid on this device", False
        install(target, files, canonical)
        if canonical and live_files(target) != files:
            raise OSError("Installed payload verification failed.")
    finally:
        os.close(lock)
    return "synced (payload verified)", True


def sync_profiles(names, profiles, data, check):
    files = read_payload(data)
    failed = False
    for name in names:
        try:
            status, ok = sync_target(name, profiles[name], files, check)
        except (OSError, ValueError, subprocess.SubprocessError) as error:
            status, ok = str(error), False
        print(f"{name}: {status}", flush=True)
        failed |= not ok
    return int(failed)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="compare files without installing")
    parser.add_argument("targets", nargs="*", metavar="PROFILE",
                        help="space-separated profile names, default all: " + ", ".join((*MAC, *DECK)))
    args = parser.parse_args()
    targets = args.targets or list((*MAC, *DECK))
    unknown = set(targets) - MAC.keys() - DECK.keys()
    if unknown:
        parser.error(f"unknown profiles: {', '.join(sorted(unknown))}")

    data = (ROOT / f"{MOD}.zip").read_bytes()
    sources = read_payload(data)
    sources.pop(JAR)
    local_sources = live_files(ROOT)
    local_sources.pop(JAR, None)
    if sources != local_sources:
        parser.error("run build.py first; the archive and the repo's runtime files differ")
    local_names = [name for name in targets if name in MAC]
    if "mac-steam" in local_names and ROOT != CANONICAL:
        parser.error(f"run the Mac Steam sync from the canonical repo at {CANONICAL}")
    status = 0
    if local_names:
        status = sync_profiles(local_names, MAC, data, args.check)
    deck_names = [name for name in targets if name in DECK]
    if deck_names:
        # Send only the ZIP as stdin. Run the exact same verification and install code on Deck.
        script = b64encode(Path(__file__).read_bytes()).decode("ascii")
        remote = (
            "import sys; from base64 import b64decode; "
            f"namespace = {{'__name__': 'remote_sync', '__file__': 'sync.py'}}; "
            f"exec(compile(b64decode({script!r}), '<sync.py>', 'exec'), namespace); "
            f"sys.exit(namespace['sync_profiles']({deck_names!r}, namespace['DECK'], "
            f"sys.stdin.buffer.read(), {args.check!r}))"
        )
        result = subprocess.run(
            ["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=5", "steamdeck",
             shlex.join(["python3", "-c", remote])],
            input=data,
        )
        status |= int(result.returncode != 0)
    return status


if __name__ == "__main__":
    raise SystemExit(main())
