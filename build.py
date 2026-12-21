#!/usr/bin/env python3
"""Package the local-only Knox Stick Aim prototype."""

import argparse
from io import BytesIO
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile


ROOT = Path(__file__).resolve().parent
DEFAULT_APP = Path.home() / ("Library/Application Support/Steam/steamapps/common/"
                             "ProjectZomboid/Project Zomboid.app")
DEFAULT_COMPILER = Path.home() / "Zomboid/mods/RVInteriorRepair/.local/bridge-prototype/ecj-3.44.0.jar"
MOD_ID = "KnoxStickAimPrototype"
JAR = Path(f"42/media/java/client/{MOD_ID}.jar")


def entries(archive):
    return {entry.filename: archive.read(entry) for entry in archive.infolist()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--game-app", type=Path, default=DEFAULT_APP)
    parser.add_argument("--compiler", type=Path, default=DEFAULT_COMPILER)
    options = parser.parse_args()
    contents = options.game_app.resolve() / "Contents"
    java = contents / "PlugIns/jre-aarch64/Contents/Home/bin/java"
    game = contents / "Java/projectzomboid.jar"
    loader = contents / "Java/ZombieBuddy.jar"
    classpath = f"{game}:{loader}"
    sources = sorted((ROOT / "src").rglob("*.java"))

    with tempfile.TemporaryDirectory(prefix="knox-stick-aim-") as temporary:
        scratch = Path(temporary)
        classes = scratch / "classes"
        subprocess.run([
            str(java), f"-Duser.home={scratch}", "-jar", str(options.compiler.resolve()),
            "-proc:none", "-source", "17", "-target", "17", "-encoding", "UTF-8",
            "-cp", classpath, "-d", str(classes), *map(str, sources),
        ], cwd=scratch, check=True)

        jar = BytesIO()
        with ZipFile(jar, "w", ZIP_DEFLATED) as archive:
            for class_file in sorted(classes.rglob("*.class")):
                archive.writestr(class_file.relative_to(classes).as_posix(), class_file.read_bytes())

        zip_file = ROOT / f"{MOD_ID}.zip"
        previous = {}
        if zip_file.is_file():
            with ZipFile(zip_file) as archive:
                previous = entries(archive)
        jar_name = f"{MOD_ID}/{JAR.as_posix()}"
        jar_bytes = jar.getvalue()
        if jar_name in previous:
            with ZipFile(BytesIO(previous[jar_name])) as old, ZipFile(jar) as new:
                if entries(old) == entries(new):
                    jar_bytes = previous[jar_name]

        payload = {f"{MOD_ID}/common/": b"", jar_name: jar_bytes}
        for folder in ("42", "common"):
            for path in sorted((ROOT / folder).rglob("*")):
                relative = path.relative_to(ROOT)
                if path.is_file() and relative != JAR and not path.name.startswith("."):
                    payload[f"{MOD_ID}/{relative.as_posix()}"] = path.read_bytes()
        if payload != previous:
            with tempfile.NamedTemporaryFile(dir=ROOT, delete=False) as temporary_zip:
                staged = Path(temporary_zip.name)
            try:
                with ZipFile(staged, "w", ZIP_DEFLATED) as archive:
                    for name, data in payload.items():
                        archive.writestr(name, data)
                staged.chmod(0o644)
                staged.replace(zip_file)
            finally:
                staged.unlink(missing_ok=True)
        print(zip_file)


if __name__ == "__main__":
    main()
