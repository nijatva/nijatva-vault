#!/usr/bin/env python3
"""Fail the build when an app grows its own copy of a shared component.

    python3 tools/check-no-copies.py .                 # check one app
    python3 tools/check-no-copies.py . --baseline b.txt
    python3 tools/check-no-copies.py --list            # what it looks for

Why this exists
---------------
`SignatureTheme` was written once, in nijatva-core. Five apps copied the file into their own
source tree instead of depending on the library. The copies drifted: the file manager ended up
with four accents and the dialer with three, and the two looked like different products.

`Ui` is the same story at a larger scale: eighteen apps, eighteen copies, twelve methods each.

Writing the shared component is the easy half. This check is the other half: without it, the
nineteenth app copies it too, and six months later nobody can tell which is the real one.

The ratchet
-----------
Apps that already carry a copy are listed in a baseline file. A copy that is in the baseline
passes; a copy that is not fails. As apps are migrated the baseline shrinks, and it can never
grow — that is what makes this a ratchet rather than a nag.

Baseline format, one path per line, `#` for comments:

    # app-slug:path
    file:app/src/main/java/com/nijatva/signature/SignatureTheme.java
"""
from __future__ import annotations

import argparse
import fnmatch
import sys
from pathlib import Path

# What a shared component is, and where it really lives.
SHARED = {
    "signature/SignatureTheme.java": "com.nijatva:signature",
    "signature/Signature.java": "com.nijatva:signature",
    "ui/NijatvaUi.java": "com.nijatva:ui",
    "ui/Ui.java": "com.nijatva:ui",
    "ui/Ui.kt": "com.nijatva:ui",
}

# Files that are the component no matter which package folder they sit in.
BY_NAME = {
    "SignatureTheme.java": "com.nijatva:signature",
    "Signature.java": "com.nijatva:signature",
    "Ui.java": "com.nijatva:ui",
    "Ui.kt": "com.nijatva:ui",
}

# A committed binary of the kit defeats the point of publishing it.
BINARY = {
    "signature-release.aar": "com.nijatva:signature",
    "ui-release.aar": "com.nijatva:ui",
}


def scan(root: Path) -> list[tuple[str, str]]:
    """Return (relative path, component it duplicates) for every copy found."""
    found: list[tuple[str, str]] = []
    for path in root.rglob("*"):
        if not path.is_file() or ".git" in path.parts:
            continue
        name = path.name
        rel = str(path.relative_to(root))
        if name in BY_NAME:
            found.append((rel, BY_NAME[name]))
        elif name in BINARY:
            found.append((rel, BINARY[name]))
    return sorted(found)


def read_baseline(path: Path | None) -> set[str]:
    """Every baselined path, in both the forms a baseline is written in.

    One baseline file is shared by every repository, so its lines carry the repository name:

        file:app/src/main/java/com/nijatva/file/Ui.java

    Inside that repository the path the scan produces has no prefix:

        app/src/main/java/com/nijatva/file/Ui.java

    Comparing the two directly meant every baselined copy still failed the check, which is the
    opposite of what a baseline is for. Both forms are accepted here.
    """
    if path is None or not path.is_file():
        return set()
    known: set[str] = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        known.add(line)
        if ":" in line:
            known.add(line.split(":", 1)[1])
    return known


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("root", nargs="?", default=".")
    ap.add_argument("--baseline", type=Path, default=None,
                    help="paths already known to carry a copy; they pass until migrated")
    ap.add_argument("--list", action="store_true", help="print what counts as a copy")
    ap.add_argument("--json", action="store_true")
    args = ap.parse_args()

    if args.list:
        for name, comp in sorted(BY_NAME.items()):
            print(f"  {name:26s} -> {comp}")
        for name, comp in sorted(BINARY.items()):
            print(f"  {name:26s} -> {comp}")
        return 0

    root = Path(args.root).resolve()
    if not root.is_dir():
        print(f"check-no-copies: {root} is not a directory", file=sys.stderr)
        return 2

    known = read_baseline(args.baseline)
    found = scan(root)
    new = [(p, c) for p, c in found if p not in known]

    if args.json:
        import json
        print(json.dumps({"root": str(root), "copies": found,
                          "new": new, "baseline": sorted(known)}, indent=2))
    else:
        for rel, comp in new:
            print(f"::error file={rel}::this app carries its own copy of a shared component. "
                  f"Use {comp} instead. If the copy predates the library, add it to the baseline.")
        migrated = [p for p, _ in found if p in known]
        if migrated:
            print(f"note: {len(migrated)} baselined copy(s) still here; remove from the baseline "
                  f"once the app is migrated", file=sys.stderr)
        print(f"check-no-copies: {len(found)} copy(s), {len(new)} not in the baseline")

    return 1 if new else 0


if __name__ == "__main__":
    sys.exit(main())
