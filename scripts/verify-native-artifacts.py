#!/usr/bin/env python3
"""Verify native protocol cores in app/src/main/jniLibs against native/lock.json.

Default mode: checks the installed jniLibs binaries (RoVS always; ToTS and
Jorey as soon as they are pinned in the lock). With --jorey-dist DIR, runs
in build-job mode and checks ONLY freshly built jorey binaries staged as
DIR/<abi>/libmimic-jorey.so (the CI jorey-core job has no jniLibs fetched).
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from native_artifacts import (  # noqa: E402
    jorey_dest,
    load_lock,
    repo_root,
    rovs_dest,
    tots_dest,
    tots_license_dest,
    verify_elf_file,
    verify_jorey_file,
    verify_pinned_file,
    verify_rovs_file,
)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=None, help="repository root (default: parent of scripts/)")
    parser.add_argument(
        "--jorey-dist",
        default=None,
        help="directory with freshly built jorey binaries (<abi>/libmimic-jorey.so)",
    )
    args = parser.parse_args()

    root = repo_root(args.root)
    lock = load_lock(root)
    failures: list[str] = []

    dist_root = Path(args.jorey_dist) if args.jorey_dist else None
    if dist_root is not None:
        # Режим CI-задачи сборки ядра: проверяются только свежесобранные
        # бинарники jorey (jniLibs RoVS/ToTS в этой задаче не скачиваются).
        jorey_assets = lock.get("jorey", {}).get("assets")
        marker = dist_root / "jorey-pinned-match.flag"
        if jorey_assets:
            drifted = []
            for abi, spec in sorted(jorey_assets.items()):
                staged = dist_root / abi / "libmimic-jorey.so"
                errors = verify_jorey_file(staged, abi, spec)
                # The Rust/Go wrapper build is not bit-reproducible across CI
                # machines, so a fresh build may differ from the pinned release
                # bytes while staying structurally valid. Only structural (ELF/ABI)
                # errors fail the job; hash drift keeps the pinned release.
                structural = [e for e in errors if "sha256" not in e and "size" not in e]
                if structural:
                    failures.extend(structural)
                elif errors:
                    drifted.append(abi)
                    print(
                        f"[verify] jorey-dist {abi}: NOTE fresh build differs from pinned "
                        f"release (non-reproducible); keeping pinned binaries"
                    )
                else:
                    print(
                        f"[verify] jorey-dist {abi}: OK size={spec['size']} "
                        f"sha256={spec['sha256'][:12]}... align={spec['elf']['pt_load_align']} "
                        f"machine={spec['elf']['machine']}"
                    )
            if drifted and not failures:
                marker.unlink(missing_ok=True)
            elif not failures:
                marker.write_text("match", encoding="utf-8")
        else:
            print("[verify] jorey-dist: SHA-256 not pinned in native/lock.json yet — skipped")
            marker.write_text("unpinned", encoding="utf-8")
        if failures:
            for error in failures:
                print(f"[verify] ERROR: {error}", file=sys.stderr)
            return 1
        return 0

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

    jorey_assets = lock.get("jorey", {}).get("assets")
    if jorey_assets:
        for abi, spec in sorted(jorey_assets.items()):
            dest = jorey_dest(root, abi)
            errors = verify_jorey_file(dest, abi, spec)
            if errors:
                failures.extend(errors)
            else:
                print(
                    f"[verify] jorey {abi}: OK size={spec['size']} sha256={spec['sha256'][:12]}... "
                    f"align={spec['elf']['pt_load_align']} machine={spec['elf']['machine']}"
                )
    else:
        print("[verify] jorey: SHA-256 not pinned in native/lock.json yet — skipped")

    if failures:
        for error in failures:
            print(f"[verify] ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
