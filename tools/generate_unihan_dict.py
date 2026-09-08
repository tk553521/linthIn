#!/usr/bin/env python3
"""Rebuild the supplementary character dictionary from pinned Unicode data.

Only Python's standard library is needed. Pass --unihan-zip for an offline
copy of the official archive; its SHA-256 is verified before parsing.
"""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import re
import unicodedata
import urllib.request
import zipfile
from collections import defaultdict
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
UNICODE_VERSION = "17.0.0"
SOURCE_URL = f"https://www.unicode.org/Public/{UNICODE_VERSION}/ucd/Unihan.zip"
SOURCE_SHA256 = "f7a48b2b545acfaa77b2d607ae28747404ce02baefee16396c5d2d7a8ef34b5e"
READINGS_SHA256 = "575e69c9ad85a4737a889a4f94cbd987042a90a1a6cc16dd3f4ed995c715b17c"
READING_FIELDS = ("kMandarin", "kTGHZ2013", "kXHC1983")
FIELD_FREQUENCIES = {"kMandarin": 1, "kTGHZ2013": 40, "kXHC1983": 20}
FREQUENCY_FIELD = "kHanyuPinlu"
OUTPUT = ROOT / "app/src/main/assets/dict/unihan_chars.txt"
STANDARD_INVENTORY = ROOT / "app/src/test/resources/dict/unihan_standard_chars.txt"
MANIFEST = ROOT / "docs/dictionary-sources.json"
LICENSE_SOURCE = ROOT / "docs/licenses/Unicode-3.0.txt"
LICENSE_ASSET = ROOT / "app/src/main/assets/dict/UNICODE-LICENSE.txt"

# Unihan records the syllabic nasal n/ng and the common en keyboard spelling.
# Keep that practical alias and its minimum frequency explicit and audited.
KEYBOARD_ALIASES = {("en", "嗯"): 80}


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def normalize_reading(reading: str) -> str:
    decomposed = unicodedata.normalize("NFD", reading.lower())
    decomposed = decomposed.replace("u\u0308", "v")
    result = "".join(c for c in decomposed if unicodedata.category(c) != "Mn")
    result = result.replace("lue", "lve").replace("nue", "nve")
    if not re.fullmatch("[a-z]+", result):
        raise ValueError(f"Unsupported Unihan reading: {reading!r}")
    return result


def field_readings(field: str, value: str) -> list[str]:
    if field == "kMandarin":
        return [normalize_reading(part) for part in value.split()]
    readings = []
    for reference in value.split():
        _, separator, pronunciation = reference.partition(":")
        if not separator:
            raise ValueError(f"Malformed {field} value: {value!r}")
        readings.extend(normalize_reading(part) for part in pronunciation.split(","))
    return readings


def read_archive(local_path: Path | None) -> bytes:
    if local_path is not None:
        archive = local_path.read_bytes()
    else:
        with urllib.request.urlopen(SOURCE_URL, timeout=60) as response:
            archive = response.read()
    actual = sha256(archive)
    if actual != SOURCE_SHA256:
        raise ValueError(f"Unihan archive SHA-256 mismatch: {actual}")
    with zipfile.ZipFile(io.BytesIO(archive)) as source:
        readings = source.read("Unihan_Readings.txt")
    if sha256(readings) != READINGS_SHA256:
        raise ValueError("Unihan_Readings.txt SHA-256 mismatch")
    return readings


def build(readings: bytes) -> tuple[bytes, bytes, bytes]:
    fields_by_character: dict[str, dict[str, str]] = defaultdict(dict)
    source_counts: dict[str, int] = defaultdict(int)
    for line in readings.decode("utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        codepoint, field, value = line.split("\t")
        if field in READING_FIELDS or field == FREQUENCY_FIELD:
            character = chr(int(codepoint[2:], 16))
            fields_by_character[character][field] = value
            source_counts[field] += 1

    entries: dict[tuple[str, str], int] = {}
    standard_characters = set()
    for character, fields in fields_by_character.items():
        for field in READING_FIELDS:
            if field not in fields:
                continue
            if field == "kTGHZ2013":
                standard_characters.add(character)
            for pinyin in field_readings(field, fields[field]):
                key = (pinyin, character)
                entries[key] = max(entries.get(key, 0), FIELD_FREQUENCIES[field])

        # This corpus contains the suffix r; use the field only to rank readings
        # already attested by the three dictionaries, not to add suffix tokens.
        if FREQUENCY_FIELD in fields:
            for raw_pinyin, raw_frequency in re.findall(
                r"([^ ()]+)\(([0-9]+)\)", fields[FREQUENCY_FIELD]
            ):
                key = (normalize_reading(raw_pinyin), character)
                if key in entries:
                    frequency = int(raw_frequency)
                    score = 60 + min(39, (frequency + 1).bit_length() - 1)
                    entries[key] = max(entries[key], score)

    source_reading_pairs = len(entries)
    for key, frequency in KEYBOARD_ALIASES.items():
        entries[key] = max(entries.get(key, 0), frequency)

    characters = {character for _, character in entries}
    syllables = sorted({pinyin for pinyin, _ in entries})
    declared_syllables = set(
        re.findall(
            r'"([a-z]+)"',
            (ROOT / "app/src/main/java/com/linthin/pinyinime/engine/PinyinSyllables.kt")
            .read_text(encoding="utf-8"),
        )
    )
    unsupported = set(syllables) - declared_syllables
    if unsupported:
        raise ValueError(f"Add these syllables to PinyinSyllables first: {sorted(unsupported)}")
    if len(standard_characters) != 8105 or not standard_characters <= characters:
        raise ValueError("The complete 8,105-character standard inventory must be covered")
    if not all(1 <= frequency < 100 for frequency in entries.values()):
        raise ValueError("Supplementary frequencies must stay below the original dictionary")

    header = (
        "# Generated by tools/generate_unihan_dict.py; do not edit by hand.\n"
        f"# Unicode {UNICODE_VERSION} Unihan_Readings.txt\n"
        "# Copyright © 2025 Unicode®, Inc. Unicode License V3; see UNICODE-LICENSE.txt.\n"
        f"# Source: {SOURCE_URL}\n"
        f"# Source archive SHA-256: {SOURCE_SHA256}\n"
        "# Readings: kMandarin, kTGHZ2013, kXHC1983; frequency: kHanyuPinlu.\n"
        "# Keyboard compatibility alias: en 嗯. Tones removed; ü spelled v.\n"
        "# format: pinyin word frequency\n"
    )
    ordered = sorted(entries, key=lambda key: (key[0], -entries[key], ord(key[1])))
    dictionary = (
        header + "".join(f"{pinyin} {character} {entries[pinyin, character]}\n"
                         for pinyin, character in ordered)
    ).encode("utf-8")
    inventory = (
        f"# Unicode {UNICODE_VERSION} kTGHZ2013: all 8,105 standard characters.\n"
        "# Copyright © 2025 Unicode®, Inc. See docs/licenses/Unicode-3.0.txt.\n"
        + "".join(character + "\n" for character in sorted(standard_characters))
    ).encode("utf-8")
    license_bytes = LICENSE_SOURCE.read_bytes()
    manifest = {
        "unicode_version": UNICODE_VERSION,
        "source_url": SOURCE_URL,
        "source_archive_sha256": SOURCE_SHA256,
        "source_readings_sha256": READINGS_SHA256,
        "reading_fields": list(READING_FIELDS),
        "frequency_field": FREQUENCY_FIELD,
        "source_field_character_counts": dict(sorted(source_counts.items())),
        "generator": "tools/generate_unihan_dict.py",
        "license": {
            "name": "Unicode License V3",
            "source_url": "https://www.unicode.org/license.txt",
            "notice": "Copyright © 1991-2026 Unicode, Inc.",
            "path": LICENSE_ASSET.relative_to(ROOT).as_posix(),
            "sha256": sha256(license_bytes),
        },
        "normalization": "Remove tone/diacritic marks; ü -> v; lue/nue -> lve/nve",
        "keyboard_aliases": [
            {"pinyin": pinyin, "word": word, "frequency": frequency}
            for (pinyin, word), frequency in sorted(KEYBOARD_ALIASES.items())
        ],
        "statistics": {
            "characters": len(characters),
            "source_reading_pairs": source_reading_pairs,
            "reading_pairs_including_aliases": len(entries),
            "standard_characters": len(standard_characters),
            "supplementary_plane_characters": sum(ord(character) > 0xFFFF for character in characters),
            "syllable_count": len(syllables),
            "minimum_frequency": min(entries.values()),
            "maximum_frequency": max(entries.values()),
        },
        "asset": {
            "path": OUTPUT.relative_to(ROOT).as_posix(),
            "sha256": sha256(dictionary),
            "bytes": len(dictionary),
        },
        "standard_inventory": {
            "path": STANDARD_INVENTORY.relative_to(ROOT).as_posix(),
            "sha256": sha256(inventory),
        },
        "syllables": syllables,
    }
    manifest_bytes = (json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    return dictionary, inventory, manifest_bytes


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--unihan-zip", type=Path, help="Use a downloaded, SHA-256-verified archive")
    parser.add_argument("--check", action="store_true", help="Verify generated files without modifying them")
    args = parser.parse_args()
    dictionary, inventory, manifest = build(read_archive(args.unihan_zip))
    outputs = {
        OUTPUT: dictionary,
        STANDARD_INVENTORY: inventory,
        MANIFEST: manifest,
        LICENSE_ASSET: LICENSE_SOURCE.read_bytes(),
    }
    for path, data in outputs.items():
        if args.check:
            if not path.exists() or path.read_bytes() != data:
                raise SystemExit(f"Generated file differs: {path.relative_to(ROOT)}")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
    print(json.dumps(json.loads(manifest)["statistics"], ensure_ascii=True, sort_keys=True))


if __name__ == "__main__":
    main()
