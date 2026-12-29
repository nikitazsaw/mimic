#!/usr/bin/env python3
"""Verify native protocol cores in app/src/main/jniLibs against native/lock.json."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from native_artifacts import (  # noqa: E402
    load_lock,
    repo_root,
    rovs_dest,
    tots_dest,
    tots_license_dest,
    verify_elf_file,
    verify_pinned_file,
    verify_rovs_file,
)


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

    tots = lock.get("tots")
    if tots:
        for abi, spec in sorted(tots["assets"].items()):
            dest = tots_dest(root, abi)
            if not dest.is_file():
                failures.append(f"{dest}: file is missing")
                continue
            errors = verify_elf_file(dest, abi, spec, dest.read_bytes())
            if errors:
                failures.extend(errors)
            else:
                print(
                    f"[verify] tots {abi}: OK size={spec['size']} sha256={spec['sha256'][:12]}... "
                    f"align={spec['elf']['pt_load_align']} machine={spec['elf']['machine']}"
                )
        for name in tots["licenseFiles"]:
            dest = tots_license_dest(root, name)
            errors = verify_pinned_file(dest, tots["licenseHashes"][name])
            if errors:
                failures.extend(errors)
            else:
                print(f"[verify] tots {name}: OK")

    if failures:
        for error in failures:
            print(f"[verify] ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
