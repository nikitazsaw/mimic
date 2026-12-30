#!/usr/bin/env python3
"""Download pinned Jorey core binaries into app/src/main/jniLibs.

Reads the `jorey` section of native/lock.json, verifies size, SHA-256 and
ELF headers (PIE, ABI machine, PT_LOAD alignment) before installing each
binary as app/src/main/jniLibs/<abi>/libmimic-jorey.so with mode 0755.

The binaries are built by the CI `jorey-core` job from the vendored sources
in native/mimic-jorey and published as the `jorey-core` GitHub release.

Idempotent: files that already match the lock are left untouched, so the
script is safe to run from both local Gradle builds and CI.
"""

from __future__ import annotations

import argparse
import os
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from native_artifacts import jorey_dest, load_lock, repo_root, verify_jorey_file  # noqa: E402

DOWNLOAD_ATTEMPTS = 3
CHUNK_SIZE = 256 * 1024


def download(url: str, target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = target.with_suffix(target.suffix + ".part")
    last_error: Exception | None = None
    for attempt in range(1, DOWNLOAD_ATTEMPTS + 1):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "mimic-fetch-jorey/1.0"})
            with urllib.request.urlopen(request, timeout=60) as response, tmp.open("wb") as out:
                while True:
                    chunk = response.read(CHUNK_SIZE)
                    if not chunk:
                        break
                    out.write(chunk)
            os.replace(tmp, target)
            return
        except (urllib.error.URLError, OSError, TimeoutError) as exc:
            last_error = exc
            tmp.unlink(missing_ok=True)
            if attempt < DOWNLOAD_ATTEMPTS:
                time.sleep(attempt * 2)
    raise SystemExit(f"failed to download {url}: {last_error}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=None, help="repository root (default: parent of scripts/)")
    parser.add_argument("--force", action="store_true", help="re-download even if the installed file matches")
    args = parser.parse_args()

    root = repo_root(args.root)
    lock = load_lock(root)
    jorey = lock.get("jorey", {})
    assets = jorey.get("assets")
    if not assets:
        print("[jorey] ERROR: native/lock.json has no pinned jorey assets yet", file=sys.stderr)
        return 1
    failures: list[str] = []

    for abi in sorted(assets):
        spec = assets[abi]
        dest = jorey_dest(root, abi)
        if not args.force and dest.is_file():
            errors = verify_jorey_file(dest, abi, spec)
            if not errors:
                print(f"[jorey] {abi}: up to date ({dest.relative_to(root)})")
                continue
            print(f"[jorey] {abi}: installed file differs from lock, re-downloading")
        print(f"[jorey] {abi}: downloading {spec['url']}")
        download(spec["url"], dest)
        os.chmod(dest, 0o755)
        errors = verify_jorey_file(dest, abi, spec)
        if errors:
            failures.extend(errors)
        else:
            print(f"[jorey] {abi}: verified sha256={spec['sha256'][:12]}... -> {dest.relative_to(root)}")

    if failures:
        for error in failures:
            print(f"[jorey] ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
