from __future__ import annotations

import argparse
import os
import re
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont


ROOT = Path(__file__).resolve().parent.parent
SYMBOLS_FILE = ROOT / "app/src/main/kotlin/pw/komet/app/frontend/widgets/SymbolIcon.kt"
KOTLIN_ROOT = ROOT / "app/src/main/kotlin"
OUTPUT_FONT = ROOT / "app/src/main/res/font/material_symbols.ttf"


def source_font(argument: str | None) -> Path:
    if argument:
        path = Path(argument).expanduser().resolve()
        if path.is_file():
            return path
        raise SystemExit(f"Font not found: {path}")

    configured = os.environ.get("MATERIAL_SYMBOLS_SOURCE")
    if configured:
        return source_font(configured)

    cache = Path.home() / ".pub-cache/hosted/pub.dev"
    candidates = list(cache.glob("material_symbols_icons-*/lib/fonts/MaterialSymbolsOutlined.ttf"))
    if not candidates:
        raise SystemExit("Pass --source or set MATERIAL_SYMBOLS_SOURCE")
    return max(candidates, key=lambda path: path.stat().st_mtime)


def symbol_definitions() -> dict[str, int]:
    text = SYMBOLS_FILE.read_text()
    return {
        name: int(value, 16)
        for name, value in re.findall(r"const val (\w+)\s*=\s*0x([0-9a-fA-F]+)", text)
    }


def used_symbol_names() -> set[str]:
    used = set()
    for path in KOTLIN_ROOT.rglob("*.kt"):
        used.update(re.findall(r"Symbols\.(\w+)", path.read_text()))
    return used


def subset_font(source: Path, output: Path) -> tuple[int, int, int]:
    definitions = symbol_definitions()
    names = used_symbol_names()
    missing = names - definitions.keys()
    if missing:
        raise SystemExit(f"Missing symbol definitions: {', '.join(sorted(missing))}")

    codepoints = {definitions[name] for name in names}
    font = TTFont(source)
    axes = {axis.axisTag for axis in font["fvar"].axes}
    if "GRAD" in axes:
        instantiateVariableFont(font, {"GRAD": 0.0}, inplace=True)

    options = subset.Options()
    options.layout_features = ["*"]
    options.name_IDs = ["*"]
    options.name_languages = ["*"]
    options.notdef_glyph = True
    options.notdef_outline = True

    worker = subset.Subsetter(options=options)
    worker.populate(unicodes=codepoints)
    worker.subset(font)

    remaining_axes = {axis.axisTag for axis in font["fvar"].axes}
    required_axes = {"FILL", "opsz", "wght"}
    if not required_axes.issubset(remaining_axes):
        raise SystemExit(f"Missing variation axes: {', '.join(sorted(required_axes - remaining_axes))}")

    cmap = font.getBestCmap()
    missing_codepoints = codepoints - cmap.keys()
    if missing_codepoints:
        values = ", ".join(f"U+{value:04X}" for value in sorted(missing_codepoints))
        raise SystemExit(f"Missing codepoints after subsetting: {values}")

    temporary = output.with_suffix(".subset.ttf")
    font.save(temporary)
    original_size = source.stat().st_size
    subset_size = temporary.stat().st_size
    temporary.replace(output)
    return len(names), original_size, subset_size


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source")
    args = parser.parse_args()
    source = source_font(args.source)
    count, original_size, subset_size = subset_font(source, OUTPUT_FONT)
    print(f"source={source}")
    print(f"symbols={count}")
    print(f"font={original_size} -> {subset_size} bytes")


if __name__ == "__main__":
    main()
