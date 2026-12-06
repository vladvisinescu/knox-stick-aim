#!/usr/bin/env python3
"""Package the local-only Knox Stick Aim prototype."""

import argparse
from pathlib import Path
import subprocess
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile


ROOT = Path(__file__).resolve().parent
DEFAULT_APP = Path.home() / "PZ-Instances/Knox-Isometric-Mac/Game/Knox Isometric.app"
DEFAULT_COMPILER = Path.home() / "Zomboid/mods/RVInteriorRepair/.local/bridge-prototype/ecj-3.44.0.jar"
MOD_ID = "KnoxStickAimPrototype"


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

        jar = scratch / f"{MOD_ID}.jar"
        with ZipFile(jar, "w", ZIP_DEFLATED) as archive:
            for class_file in sorted(classes.rglob("*.class")):
                archive.write(class_file, class_file.relative_to(classes).as_posix())

        zip_file = ROOT / f"{MOD_ID}.zip"
        with ZipFile(zip_file, "w", ZIP_DEFLATED) as archive:
            archive.writestr(f"{MOD_ID}/common/", "")
            for path in sorted((ROOT / "mod").rglob("*")):
                if path.is_file():
                    archive.write(path, f"{MOD_ID}/{path.relative_to(ROOT / 'mod').as_posix()}")
            archive.write(jar, f"{MOD_ID}/42/media/java/client/{jar.name}")
        print(zip_file)


if __name__ == "__main__":
    main()
