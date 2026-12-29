#!/usr/bin/env python3
"""Download pinned RoVS Android core binaries into app/src/main/jniLibs.

Reads native/lock.json, verifies size, SHA-256 and ELF headers (PIE, ABI
machine, PT_LOAD alignment) before installing each binary as
app/src/main/jniLibs/<abi>/librovs.so with mode 0755.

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
from native_artifacts import load_lock, repo_root, rovs_dest, verify_rovs_file  # noqa: E402

DOWNLOAD_ATTEMPTS = 3
CHUNK_SIZE = 256 * 1024


def download(url: str, target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = target.with_suffix(target.suffix + ".part")
    last_error: Exception | None = None
    for attempt in range(1, DOWNLOAD_ATTEMPTS + 1):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "mimic-fetch-rovs/1.0"})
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
    assets = lock["rovs"]["assets"]
    failures: list[str] = []

    for abi in sorted(assets):
        spec = assets[abi]
        dest = rovs_dest(root, abi)
        if not args.force and dest.is_file():
            errors = verify_rovs_file(dest, abi, spec)
            if not errors:
                print(f"[rovs] {abi}: up to date ({dest.relative_to(root)})")
                continue
            print(f"[rovs] {abi}: installed file differs from lock, re-downloading")
        print(f"[rovs] {abi}: downloading {spec['url']}")
        download(spec["url"], dest)
        os.chmod(dest, 0o755)
        errors = verify_rovs_file(dest, abi, spec)
        if errors:
            failures.extend(errors)
        else:
            print(f"[rovs] {abi}: verified sha256={spec['sha256'][:12]}... -> {dest.relative_to(root)}")

    if failures:
        for error in failures:
            print(f"[rovs] ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
