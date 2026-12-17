"""Run from the checkout with a JDK 21, Gson and the packaged JARs."""
import argparse
import hashlib
import json
import io
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.4.0"
MODULES = ("haptics", "legacy", "paper", "neoforge")
PACKAGE = "io/github/ttxstm/tandem/"


def verify_classes(jar, major):
    assert jar.testzip() is None
    names = jar.namelist()
    assert len(set(names)) == len(names)
    assert "LICENSE" in names
    classes = [name for name in names if name.endswith(".class")]
    assert classes
    for name in classes:
        assert name.startswith(PACKAGE), name
        data = jar.read(name)
        assert data[:4] == b"\xca\xfe\xba\xbe" and int.from_bytes(data[6:8], "big") == major, name


def verify_fabric(jar, identifier):
    metadata = json.loads(jar.read("fabric.mod.json"))
    assert metadata["id"] == identifier and metadata["version"] == VERSION
    assert metadata["depends"]["minecraft"] == "1.21.4"
    assert metadata["entrypoints"]
    for entries in metadata["entrypoints"].values():
        for entry in entries:
            assert entry.replace(".", "/") + ".class" in jar.namelist(), entry
    return metadata


def verify_mixins(jar, configs, filename, required):
    assert filename in [item["config"] for item in configs]
    for item in configs:
        config = json.loads(jar.read(item["config"]))
        assert config["compatibilityLevel"] == "JAVA_21"
        prefix = config["package"].replace(".", "/") + "/"
        if item["config"] == filename:
            assert required <= set(config["client"])
        for side in ("client", "mixins", "server"):
            for name in config.get(side, []):
                assert prefix + name + ".class" in jar.namelist(), name


def verify_neoforge(jar):
    meta = tomllib.loads(jar.read("META-INF/neoforge.mods.toml").decode())
    assert meta["modLoader"] == "javafml"
    mod, = meta["mods"]
    assert mod["modId"] == "tandem_haptics" and mod["version"] == VERSION
    deps = {d["modId"]: d for d in meta["dependencies"][mod["modId"]]}
    for name, version in (("minecraft", "[1.21.1]"), ("neoforge", "[21.1,21.2)")):
        dep = deps[name]
        assert dep["versionRange"] == version and dep["type"] == "required" and dep["side"] == "CLIENT"
    names = jar.namelist()
    assert "fabric.mod.json" not in names and not any(n.endswith(".jar") for n in names)
    for name in ("NeoClient", "NeoScreen", "EarnedState", "Feedback", "Library", "LocalLink",
                 "Motion", "Protocol", "Session", "Studio"):
        assert PACKAGE + name + ".class" in names, name
    verify_mixins(jar, meta["mixins"], "tandem-neo.mixins.json", {"EarnedMixin","MiningMixin","PlaybackMixin"})


def inspect(directory):
    jars = []
    for mod in MODULES:
        path = directory / f"tandem-{mod}-{VERSION}.jar"
        jars.append(path)
        with zipfile.ZipFile(path) as jar:
            verify_classes(jar, 52 if mod == "legacy" else 65)
            if mod == "haptics":
                metadata = verify_fabric(jar, "tandem_haptics")
                verify_mixins(jar, metadata["mixins"], "tandem-earned.mixins.json", {"EarnedMixin","PlaybackMixin"})
                wire = f"META-INF/jars/tandem-wire-{VERSION}.jar"
                assert metadata["jars"] == [{"file": wire}]
                assert metadata["depends"]["tandem_wire"] == VERSION
                with zipfile.ZipFile(io.BytesIO(jar.read(wire))) as inner:
                    verify_classes(inner, 65)
                    verify_fabric(inner, "tandem_wire")
            if mod == "neoforge":
                verify_neoforge(jar)
            if mod in ("haptics", "neoforge"):
                en,ru = (json.loads(jar.read(f"assets/tandem_haptics/lang/{lang}.json"))
                         for lang in ("en_us", "ru_ru"))
                assert en.keys() == ru.keys()
                assert all(en[k].count("%s") == ru[k].count("%s") for k in en)
            if mod == "legacy":
                legacy, = json.loads(jar.read("mcmod.info"))
                assert legacy["modid"] == "tandem_legacy" and legacy["version"] == VERSION
                assert legacy["mcversion"] == "1.12.2" and PACKAGE + "legacy/Legacy.class" in jar.namelist()
                assert PACKAGE + "legacy/VibrationSeries.class" in jar.namelist()
            if mod == "paper":
                plugin = jar.read("plugin.yml").decode().splitlines()
                assert "name: TandemRelay" in plugin
                assert any(line.startswith("version:") and line.split(":", 1)[1].strip(" '\"") == VERSION
                           for line in plugin)
                assert PACKAGE + "paper/TandemRelay.class" in jar.namelist()
        print(hashlib.sha256(path.read_bytes()).hexdigest(), path.name)
    return jars


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jars", type=Path, default=ROOT/"build/distributions")
    parser.add_argument("--gson", type=Path, required=True)
    parser.add_argument("--java", default="java")
    parser.add_argument("--javac", default="javac")
    parser.add_argument("--ecj", type=Path, help="Optional Eclipse compiler JAR for a Java 21 runtime")
    args = parser.parse_args()
    jars = inspect(args.jars)
    def run(*cmd):
        subprocess.run(list(map(str,cmd)),check=True)
    run(sys.executable,"-m","unittest","discover","-s",ROOT/"bridge","-v")
    # Isolate the loaders so one client's shared classes cannot mask another's.
    for mod, jar in zip(MODULES, jars, strict=True):
        if mod not in ("haptics", "neoforge"):
            continue
        print("Testing", jar.name, flush=True)
        with tempfile.TemporaryDirectory() as folder:
            cp = os.pathsep.join(map(str, [folder, jar, args.gson]))
            compiler = ([args.java, "-jar", args.ecj, "-21"] if args.ecj else [args.javac, "--release", "21"])
            run(*compiler, "-proc:none", "-encoding", "UTF-8",
                "-cp", cp, "-d", folder, ROOT/"tests/FeedbackTest.java", ROOT/"tests/LinkProbe.java",
                ROOT/"tests/StudioTest.java", ROOT/"tests/PresetTest.java")
            run(args.java, "-ea", "-cp", cp, "io.github.ttxstm.tandem.FeedbackTest")
            run(args.java, "-ea", "-cp", cp, "io.github.ttxstm.tandem.StudioTest")
            run(args.java, "-ea", "-cp", cp, "io.github.ttxstm.tandem.PresetTest", ROOT/"presets")
            run(sys.executable, ROOT/"tests/loopback.py", args.java, cp)


if __name__=="__main__":
    main()
