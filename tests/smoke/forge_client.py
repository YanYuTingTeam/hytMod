"""Launch the packaged mod in a fresh, offline single-player Forge instance."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from urllib.request import Request, urlopen
import zipfile

from minecraft_launcher_lib import command, install
from requests.exceptions import ConnectionError, Timeout


# These installer JARs contain the exact Forge binary and launcher metadata.
FORGE = {
    "1.8.9": ("1.8.9-11.15.1.2318-1.8.9", "f9fdf4945ca02d73ec6cc46300942f4e199e4add068877d517157b3677563656"),
    "1.12.2": ("1.12.2-14.23.5.2855", "1e22349946622ef18fc8eb4ad544efdb3a8cc9b708be35b06c902c3f89142d9b"),
}
VANILLA_METADATA = {
    "1.8.9": "d546f1707a3f2b7d034eece5ea2e311eda875787",
    "1.12.2": "832d95b9f40699d4961394dcf6cf549e65f15dc5",
}


def prepare_vanilla(version, cache):
    digest = VANILLA_METADATA[version]
    original = cache / f"{version}-{digest}.json"
    if not original.is_file() or hashlib.sha1(original.read_bytes()).hexdigest() != digest:
        url = f"https://piston-meta.mojang.com/v1/packages/{digest}/{version}.json"
        with urlopen(Request(url, headers={"User-Agent": "hytMod-smoke/1.0"}), timeout=60) as response:
            data = response.read()
        if hashlib.sha1(data).hexdigest() != digest:
            raise RuntimeError(f"Unexpected vanilla metadata for {version}")
        original.write_bytes(data)
    metadata = json.loads(original.read_bytes())
    # The smoke client uses JAVA_HOME. Avoid installing a second, unused Java runtime.
    metadata.pop("javaVersion", None)
    directory = cache / "versions" / version
    directory.mkdir(parents=True, exist_ok=True)
    (directory / f"{version}.json").write_text(json.dumps(metadata), encoding="utf-8")


def install_forge(version, cache):
    prepare_vanilla(version, cache)
    coordinate, digest = FORGE[version]
    filename = f"forge-{coordinate}-installer.jar"
    installer = cache / filename
    if not installer.is_file() or hashlib.sha256(installer.read_bytes()).hexdigest() != digest:
        url = f"https://maven.minecraftforge.net/net/minecraftforge/forge/{coordinate}/{filename}"
        with urlopen(Request(url, headers={"User-Agent": "hytMod-smoke/1.0"}), timeout=90) as response:
            data = response.read()
        if hashlib.sha256(data).hexdigest() != digest:
            raise RuntimeError(f"Unexpected checksum for {filename}")
        installer.write_bytes(data)

    library = Path(f"net/minecraftforge/forge/{coordinate}/forge-{coordinate}.jar")
    with zipfile.ZipFile(installer) as archive:
        profile = json.loads(archive.read("install_profile.json"))
        if "versionInfo" in profile:
            metadata = profile["versionInfo"]
            entry = profile["install"]["filePath"]
        else:
            if profile["processors"]:
                raise RuntimeError("This test installer needs additional binary patching")
            metadata = json.loads(archive.read("version.json"))
            entry = "maven/" + library.as_posix()
        destination = cache / "libraries" / library
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(archive.read(entry))
    version_id = metadata["id"]
    version_dir = cache / "versions" / version_id
    version_dir.mkdir(parents=True, exist_ok=True)
    (version_dir / f"{version_id}.json").write_text(json.dumps(metadata), encoding="utf-8")
    for attempt in range(3):
        try:
            install.install_minecraft_version(version_id, cache)
            break
        except (ConnectionError, Timeout):
            if attempt == 2:
                raise
    return version_id


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version", choices=FORGE)
    parser.add_argument("jar", type=Path)
    parser.add_argument("--cache", type=Path, required=True, help="Dedicated test download cache")
    parser.add_argument("--output", type=Path, required=True, help="Directory for test logs")
    args = parser.parse_args()
    java_home = Path(os.environ["JAVA_HOME"])
    java = str(java_home / "bin" / "java")
    cache = args.cache.resolve()
    cache.mkdir(parents=True, exist_ok=True)
    args.output.mkdir(parents=True, exist_ok=True)
    args.output = args.output.resolve()
    version_id = install_forge(args.version, cache)

    with tempfile.TemporaryDirectory(prefix=f"hyt-smoke-{args.version}-") as tmp:
        game = Path(tmp)
        mods = game / "mods"
        mods.mkdir()
        shutil.copyfile(args.jar, mods / "hytMod.jar")
        report = game / "smoke-result.txt"
        options = {
            "username": "HytSmoke", "uuid": "a424d74cbfca36d4b52861564061a267", "token": "0",
            "gameDirectory": str(game), "executablePath": java,
            "customResolution": True, "resolutionWidth": "854", "resolutionHeight": "480",
            "jvmArguments": ["-Xmx1500m", "-Djava.net.preferIPv4Stack=true",
                             "-Dlog4j2.formatMsgNoLookups=true", f"-Dhyt.smoke.result={report}",
                             f"-Dhyt.smoke.version={args.version}"],
        }
        (game / "options.txt").write_text(
            "guiScale:3\nsoundCategory_master:0.37\nsoundCategory_music:0.23\n"
            "autoJump:true\nattackIndicator:1\nkey_key.advancements:38\nrenderDistance:2\n",
            encoding="utf-8",
        )
        launch = command.get_minecraft_command(version_id, cache, options)
        classpath = launch[launch.index("-cp") + 1]
        classes = game / "observer-classes"
        classes.mkdir()
        source = Path(__file__).with_name("SmokeObserver.java")
        subprocess.run([str(java_home / "bin" / "javac"), "-proc:none", "-encoding", "UTF-8",
                        "-cp", classpath, "-d", str(classes), str(source)], check=True)
        with zipfile.ZipFile(mods / "smoke-observer.jar", "w") as archive:
            for item in classes.rglob("*.class"):
                archive.write(item, item.relative_to(classes))

        log = args.output / f"forge-{args.version}.log"
        try:
            with log.open("wb") as stream:
                process = subprocess.Popen(launch, cwd=game, stdout=stream, stderr=subprocess.STDOUT)
                try:
                    process.wait(timeout=240)
                finally:
                    if process.poll() is None:
                        process.kill()
                        process.wait()
        finally:
            if (game / "crash-reports").is_dir():
                shutil.copytree(game / "crash-reports", args.output / f"crash-{args.version}", dirs_exist_ok=True)
        result = report.read_text() if report.is_file() else "Observer did not finish"
        if process.returncode or result != "PASS":
            print(log.read_text(errors="replace")[-8000:])
            raise SystemExit(f"Forge {args.version}: {result} (exit {process.returncode})")
        print(f"PASS: packaged mod joined a fresh Forge {args.version} world. Log: {log}")


if __name__ == "__main__":
    main()
