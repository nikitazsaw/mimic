#!/usr/bin/env python3
"""Download and install the pinned protocol cores (WDTT Plus, Soar, CSQTT, hev).

Reads the `wdttplus`, `soar`, `csqtt` and `hev` sections of native/lock.json,
downloads each pinned archive once into build/<name>-cache, verifies the
archive SHA-256, then installs:

  jniLibs/<abi>/<lib>.so        -> app/src/main/jniLibs/<abi>/<lib>.so (0755)
  <Core>-LICENSE                -> app/src/main/assets/licenses/<core>/

Unlike the single-core scripts this one is table-driven: every core entry
names its archive, per-ABI members and license files, so adding a core is a
lock.json edit plus a folder convention.
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys
import time
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from native_artifacts import (  # noqa: E402
    load_lock,
    repo_root,
    verify_elf_file,
    verify_pinned_file,
)

CORES = ("wdttplus", "soar", "csqtt", "hev")
DOWNLOAD_ATTEMPTS = 3
CHUNK_SIZE = 256 * 1024


def download(url: str, target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = target.with_suffix(target.suffix + ".part")
    last_error: Exception | None = None
    for attempt in range(1, DOWNLOAD_ATTEMPTS + 1):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "mimic-fetch-cores/1.0"})
            with urllib.request.urlopen(request, timeout=180) as response, tmp.open("wb") as out:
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
                print(f"[cores] retry {attempt}: {exc}", file=sys.stderr)
                time.sleep(attempt * 2)
    raise SystemExit(f"failed to download {url}: {last_error}")


def ensure_archive(root: Path, spec: dict, cache: Path) -> Path:
    target = cache / spec["asset"]
    pinned = {"sha256": spec["sha256"], "size": spec.get("size", 0)}
    if target.is_file() and spec.get("size") and not verify_pinned_file(target, pinned):
        target.unlink(missing_ok=True)
    if target.is_file():
        digest = hashlib.sha256(target.read_bytes()).hexdigest()
        if digest == spec["sha256"]:
            return target
        target.unlink(missing_ok=True)
    print(f"[cores] downloading {spec['url']}")
    download(spec["url"], target)
    digest = hashlib.sha256(target.read_bytes()).hexdigest()
    if digest != spec["sha256"]:
        raise SystemExit(f"[cores] archive digest mismatch: {digest} != {spec['sha256']}")
    print(f"[cores] archive verified sha256={spec['sha256'][:12]}...")
    return target


def install_member(archive: zipfile.ZipFile, member: str, dest: Path) -> bytes:
    with archive.open(member) as handle:
        data = handle.read()
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_name(dest.name + ".part")
    tmp.write_bytes(data)
    os.chmod(tmp, 0o755)
    os.replace(tmp, dest)
    return data


def install_core(root: Path, name: str, spec: dict, args: argparse.Namespace) -> list[str]:
    failures: list[str] = []
    archive_path = ensure_archive(root, spec["archive"], root / "build" / f"{name}-cache")
    with zipfile.ZipFile(archive_path) as archive:
        names = set(archive.namelist())
        for abi, libs in sorted(spec["assets"].items()):
            for lib, pinned in libs.items():
                member = pinned["asset"]
                if member not in names:
                    failures.append(f"{name}: archive is missing {member}")
                    continue
                dest = root / "app" / "src" / "main" / "jniLibs" / abi / Path(lib).name
                if not args.force and dest.is_file():
                    if not verify_elf_file(dest, abi, pinned, dest.read_bytes()):
                        continue
                data = install_member(archive, member, dest)
                errors = verify_elf_file(dest, abi, pinned, data)
                if errors:
                    failures.extend(errors)
                else:
                    print(f"[{name}] {abi}: verified {Path(lib).name} -> {dest.relative_to(root)}")
        for license_name, pinned_hash in spec["licenseHashes"].items():
            dest = root / "app" / "src" / "main" / "assets" / "licenses" / name / license_name
            if dest.is_file() and not args.force and not verify_pinned_file(dest, {"sha256": pinned_hash, "size": dest.stat().st_size}):
                continue
            if name == "hev":
                # The MIT license ships as a separate release asset.
                license_path = ensure_archive(
                    root,
                    {"asset": license_name, "sha256": pinned_hash,
                     "url": f"https://github.com/nikitazsaw/mimic/releases/download/{spec['releaseTag']}/{license_name}"},
                    root / "build" / f"{name}-cache",
                )
                dest.parent.mkdir(parents=True, exist_ok=True)
                data = license_path.read_bytes()
                dest.write_bytes(data)
            else:
                member = next(
                    (candidate for candidate in (license_name, f"{name}/{license_name}") if candidate in names),
                    None,
                )
                if member is None:
                    failures.append(f"{name}: archive is missing {license_name}")
                    continue
                data = install_member(archive, member, dest)
                if hashlib.sha256(data).hexdigest() != pinned_hash:
                    failures.append(f"{name}: {license_name} hash mismatch")
                    continue
            print(f"[{name}] license {license_name} -> {dest.relative_to(root)}")
    return failures


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=None, help="repository root (default: parent of scripts/)")
    parser.add_argument("--force", action="store_true", help="re-extract even if installed files match")
    args = parser.parse_args()

    root = repo_root(args.root)
    lock = load_lock(root)
    failures: list[str] = []
    for core in CORES:
        spec = lock.get(core)
        if not spec or "archive" not in spec:
            continue
        failures.extend(install_core(root, core, spec, args))
    if failures:
        for error in failures:
            print(f"[cores] ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
