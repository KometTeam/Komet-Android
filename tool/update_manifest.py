#!/usr/bin/env python3
"""Writes latest.json for the in-app updater: the version, the build number, the notes and
every APK in a directory with its address, length and SHA-256 (the original's update manifest).

    update_manifest.py --dir dist --version 0.2.0 --build 61 --base-url https://host/prefix \
        [--notes-file notes.txt] --out dist/latest.json

Each APK is expected under <base-url>/<version>/<file name>. Use --github instead of
--base-url for update.json under a GitHub release. The published timestamp is UTC epoch
milliseconds, defaulting to the time of generation.

    update_manifest.py --newer new.json --than current.json

exits 0 when new.json's version is not older than current.json's (a tag published again, with a
later build, counts as not older) and 1 otherwise — so a fix for an older line never takes the
manifest back from a newer one."""
import argparse
import hashlib
import json
import os
import re
import sys
import time


def version_key(manifest):
    numbers = [int(part) for part in re.findall(r"\d+", str(manifest.get("version", "")).split("-")[0])]
    return numbers, int(manifest.get("build") or 0)


def not_older(new_path, current_path):
    with open(new_path, encoding="utf-8") as handle:
        new = json.load(handle)
    with open(current_path, encoding="utf-8") as handle:
        current = json.load(handle)
    new_numbers, new_build = version_key(new)
    old_numbers, old_build = version_key(current)
    width = max(len(new_numbers), len(old_numbers))
    new_numbers += [0] * (width - len(new_numbers))
    old_numbers += [0] * (width - len(old_numbers))
    if new_numbers != old_numbers:
        return new_numbers > old_numbers
    return new_build >= old_build


def main():
    if "--newer" in sys.argv:
        compare = argparse.ArgumentParser()
        compare.add_argument("--newer", required=True)
        compare.add_argument("--than", required=True)
        paths = compare.parse_args()
        raise SystemExit(0 if not_older(paths.newer, paths.than) else 1)

    parser = argparse.ArgumentParser()
    parser.add_argument("--dir", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--build", type=int, required=True)
    target = parser.add_mutually_exclusive_group(required=True)
    target.add_argument("--base-url")
    target.add_argument("--github", action="store_true")
    parser.add_argument("--published", type=int, default=time.time_ns() // 1_000_000)
    parser.add_argument("--notes-file")
    parser.add_argument("--out", required=True)
    args = parser.parse_args()

    if args.github:
        base = f"https://github.com/KometTeam/Komet-Android/releases/download/v{args.version}"
    else:
        base = f"{args.base_url.rstrip('/')}/{args.version}"
    assets = []
    for name in sorted(os.listdir(args.dir)):
        if not name.endswith(".apk"):
            continue
        path = os.path.join(args.dir, name)
        digest = hashlib.sha256()
        with open(path, "rb") as handle:
            for block in iter(lambda: handle.read(1 << 20), b""):
                digest.update(block)
        assets.append({
            "name": name,
            "url": f"{base}/{name}",
            "size": os.path.getsize(path),
            "sha256": digest.hexdigest(),
        })
    if not assets:
        raise SystemExit("no APKs in " + args.dir)

    notes = ""
    if args.notes_file and os.path.exists(args.notes_file):
        with open(args.notes_file, encoding="utf-8") as handle:
            notes = handle.read().strip()

    manifest = {
        "version": args.version,
        "build": args.build,
        "tag": f"v{args.version}",
        "published": args.published,
        "notes": notes,
        "assets": assets,
    }
    with open(args.out, "w", encoding="utf-8") as handle:
        json.dump(manifest, handle, ensure_ascii=False, indent=2)
    print(f"{args.out}: {len(assets)} APKs, version {args.version} ({args.build})")


if __name__ == "__main__":
    main()
