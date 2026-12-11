#!/usr/bin/env python3
"""Checks Play store listing text against Google Play's character limits.

Usage: python3 store/check_listing.py   (exits non-zero if a limit is exceeded)
"""
import pathlib
import re
import sys

LIMITS = {
    "title.txt": 30,
    "short_description.txt": 80,
    "full_description.txt": 4000,
    "release_notes_template.txt": 500,  # per language, text inside <xx-XX> tags
}

root = pathlib.Path(__file__).resolve().parent / "listing"
failed = False
for locale in sorted(p for p in root.iterdir() if p.is_dir()):
    for name, limit in LIMITS.items():
        path = locale / name
        if not path.exists():
            print(f"MISSING {path.relative_to(root)}")
            failed = True
            continue
        text = path.read_text(encoding="utf-8").strip()
        if name.startswith("release_notes"):
            m = re.search(r"<[a-z]{2}-[A-Z]{2}>\n?(.*?)\n?</[a-z]{2}-[A-Z]{2}>", text, re.S)
            text = m.group(1).strip() if m else text
        n = len(text)
        ok = n <= limit
        failed |= not ok
        print(f"{'OK  ' if ok else 'FAIL'} {locale.name}/{name}: {n}/{limit}")
sys.exit(1 if failed else 0)
