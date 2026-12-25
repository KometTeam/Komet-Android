#!/usr/bin/env python3
"""Cuts the Unbounded heading font down to the scripts the app actually renders.

    python3 tool/subset_unbounded.py [--source ~/Komet/assets/fonts/Unbounded.ttf]

Unbounded is used for static screen and sheet titles only (never user content), and the
UI ships English and Russian, so Latin plus Cyrillic plus punctuation is enough. The
variable weight axis is kept — the app animates weights.
"""

from __future__ import annotations

import argparse
import os
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont

ROOT = Path(__file__).resolve().parent.parent
OUTPUT_FONT = ROOT / "app/src/main/res/font/unbounded.ttf"
DEFAULT_SOURCE = Path.home() / "Komet/assets/fonts/Unbounded.ttf"

# Profile headers render contact names straight from the server, so this has to cover
# more than the two UI languages: everything Latin- or Cyrillic-written stays in.
RANGES = [
    (0x0020, 0x007E),  # basic latin
    (0x00A0, 0x00FF),  # latin-1 supplement
    (0x0100, 0x017F),  # latin extended-a: polish, czech, turkish, baltic
    (0x0180, 0x024F),  # latin extended-b
    (0x0300, 0x036F),  # combining diacritics
    (0x0370, 0x03FF),  # greek
    (0x0400, 0x04FF),  # cyrillic
    (0x0500, 0x052F),  # cyrillic supplement
    (0x1E00, 0x1EFF),  # latin extended additional: vietnamese
    (0x2010, 0x2027),  # dashes, quotes, ellipsis
    (0x2030, 0x203A),  # per mille, guillemets
    (0x20AC, 0x20AC),  # euro
    (0x2116, 0x2116),  # numero
    (0x2212, 0x2212),  # minus
]


def codepoints() -> set[int]:
    result: set[int] = set()
    for start, end in RANGES:
        result.update(range(start, end + 1))
    return result


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", default=str(DEFAULT_SOURCE))
    parser.add_argument("--output", default=str(OUTPUT_FONT))
    args = parser.parse_args()

    source = Path(args.source).expanduser()
    if not source.is_file():
        raise SystemExit("Font not found: %s" % source)

    font = TTFont(str(source))
    before_glyphs = font["maxp"].numGlyphs

    options = subset.Options()
    options.retain_gids = False
    options.drop_tables += ["DSIG"]
    options.layout_features = ["kern", "liga", "calt", "ccmp", "locl", "mark", "mkmk"]
    options.name_IDs = ["*"]
    options.notdef_outline = True
    options.recalc_bounds = True

    subsetter = subset.Subsetter(options=options)
    subsetter.populate(unicodes=codepoints())
    subsetter.subset(font)

    os.makedirs(os.path.dirname(args.output), exist_ok=True)
    font.save(args.output)

    print("source=%s" % source)
    print("glyphs=%d -> %d" % (before_glyphs, font["maxp"].numGlyphs))
    print("font=%d -> %d bytes" % (source.stat().st_size, os.path.getsize(args.output)))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
