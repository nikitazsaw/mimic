#!/usr/bin/env python3
"""Verify native protocol cores in app/src/main/jniLibs against native/lock.json."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from native_artifacts import load_lock, repo_root, rovs_dest, verify_rovs_file  # noqa: E402


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=None, help="repository root (default: parent of scripts/)")
    args = parser.parse_args()

    root = repo_root(args.root)
    lock = load_lock(root)
    failures: list[str] = []
    for abi, spec in sorted(lock["rovs"]["assets"].items()):
        dest = rovs_dest(root, abi)
        errors = verify_rovs_file(dest, abi, spec)
        if errors:
            failures.extend(errors)
        else:
            print(
                f"[verify] {abi}: OK size={spec['size']} sha256={spec['sha256'][:12]}... "
                f"align={spec['elf']['pt_load_align']} machine={spec['elf']['machine']}"
            )

    if failures:
        for error in failures:
            print(f"[verify] ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
