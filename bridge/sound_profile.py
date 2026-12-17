"""List sound IDs or create an opt-in profile. Reads JSON only, never loads mod classes."""
import argparse
import json
from pathlib import Path
import re
import zipfile


def read_ids(path):
    ids = set()
    with zipfile.ZipFile(path) as jar:
        total = 0
        for info in jar.infolist():
            match = re.fullmatch(r"assets/([a-z0-9_.-]+)/sounds\.json", info.filename)
            if not match or match[1] == "minecraft":
                continue
            total += info.file_size
            if total > 2_000_000:
                raise ValueError("Sound manifest size limit")
            entries = json.loads(jar.read(info).decode("utf-8-sig"))
            if not isinstance(entries, dict):
                raise ValueError("Invalid sound manifest")
            for key in entries:
                if re.fullmatch(r"[a-z0-9_./-]{1,160}", key):
                    ids.add(match[1] + ":" + key)
    return ids


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("--save", type=Path, help="New config/tandem-sounds.txt. Refuses to overwrite.")
    parser.add_argument("--allow", nargs="+", help="Exact IDs to include, separated by spaces")
    args = parser.parse_args()
    ids = read_ids(args.jar)
    if args.save:
        if not args.allow or not set(args.allow) <= ids:
            parser.error("Choose exact IDs from the list with --allow")
        if args.save.name != "tandem-sounds.txt":
            parser.error("Target must be tandem-sounds.txt")
        data = "\n".join(sorted(set(args.allow))) + "\n"
        if len(data) >= 32768:
            parser.error("Profile is too large")
        with args.save.open("x", encoding="utf-8", newline="\n") as f:
            f.write(data)
        print("Saved. Restart your game.")
    else:
        print("\n".join(sorted(ids)) if ids else "No selectable sound events found.")
