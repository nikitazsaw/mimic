#!/usr/bin/env python3
"""Download the pinned ToTS Android multi-ABI archive into app/src/main.

Reads the `tots` section of native/lock.json, downloads
tots-android-multiabi.zip once into build/tots-cache, verifies the archive
SHA-256, then installs:

  jniLibs/<abi>/libtots.so        -> app/src/main/jniLibs/<abi>/libtots.so (0755)
  LICENSE, NOTICE, JAZZ-SESSION-LICENSE, illegal.lst
                                  -> app/src/main/assets/licenses/tots/

Every installed file is checked against its pinned size/SHA-256 (and ELF
headers for binaries). Idempotent: files that already match the lock are left
untouched, so the script is safe to run from both local Gradle builds and CI.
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
    tots_dest,
    tots_license_dest,
    verify_elf_file,
    verify_pinned_file,
)

DOWNLOAD_ATTEMPTS = 3
CHUNK_SIZE = 256 * 1024


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(CHUNK_SIZE), b""):
            digest.update(chunk)
    return digest.hexdigest()


def download(url: str, target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = target.with_suffix(target.suffix + ".part")
    last_error: Exception | None = None
    for attempt in range(1, DOWNLOAD_ATTEMPTS + 1):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "mimic-fetch-tots/1.0"})
            with urllib.request.urlopen(request, timeout=120) as response, tmp.open("wb") as out:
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


def archive_path(root: Path, lock: dict, args: argparse.Namespace) -> Path:
    if getattr(args, "archive", None):
        return Path(args.archive).resolve()
    return root / "build" / "tots-cache" / lock["tots"]["archive"]["asset"]


def ensure_archive(root: Path, lock: dict, args: argparse.Namespace) -> Path:
    spec = lock["tots"]["archive"]
    target = archive_path(root, lock, args)
    if target.is_file():
        errors = verify_pinned_file(target, spec)
        if not errors:
            return target
        if getattr(args, "archive", None):
            for error in errors:
                print(f"[tots] ERROR: {error}", file=sys.stderr)
            raise SystemExit(1)
        target.unlink()
    print(f"[tots] downloading {spec['url']}")
    download(spec["url"], target)
    errors = verify_pinned_file(target, spec)
    if errors:
        for error in errors:
            print(f"[tots] ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
    print(f"[tots] archive verified sha256={spec['sha256'][:12]}...")
    return target


def install_member(archive: zipfile.ZipFile, member: str, dest: Path) -> bytes:
    with archive.open(member) as handle:
        data = handle.read()
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_name(dest.name + ".part")
    tmp.write_bytes(data)
    os.replace(tmp, dest)
    return data


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=None, help="repository root (default: parent of scripts/)")
    parser.add_argument("--force", action="store_true", help="re-extract even if installed files match")
    parser.add_argument("--archive", default=None, help="use a local tots-android-multiabi.zip")
    args = parser.parse_args()

    root = repo_root(args.root)
    lock = load_lock(root)
    tots = lock["tots"]
    failures: list[str] = []

    archive_path_on_disk = ensure_archive(root, lock, args)
    # Check what needs extracting before opening the archive.
    pending_abis: list[str] = []
    for abi, spec in sorted(tots["assets"].items()):
        dest = tots_dest(root, abi)
        if not args.force and dest.is_file():
            if not verify_elf_file(dest, abi, spec, dest.read_bytes()):
                print(f"[tots] {abi}: up to date ({dest.relative_to(root)})")
                continue
            print(f"[tots] {abi}: installed file differs from lock, re-extracting")
        pending_abis.append(abi)

    pending_licenses: list[str] = []
    for name in tots["licenseFiles"]:
        spec = tots["licenseHashes"][name]
        dest = tots_license_dest(root, name)
        if not args.force and dest.is_file() and not verify_pinned_file(dest, spec):
            print(f"[tots] {name}: up to date ({dest.relative_to(root)})")
            continue
        pending_licenses.append(name)

    if pending_abis or pending_licenses:
        with zipfile.ZipFile(archive_path_on_disk) as archive:
            names = set(archive.namelist())
            for abi in pending_abis:
                spec = tots["assets"][abi]
                member = spec["asset"]
                if member not in names:
                    failures.append(f"archive is missing {member}")
                    continue
                dest = tots_dest(root, abi)
                data = install_member(archive, member, dest)
                os.chmod(dest, 0o755)
                errors = verify_elf_file(dest, abi, spec, data)
                if errors:
                    failures.extend(errors)
                else:
                    print(
                        f"[tots] {abi}: verified sha256={spec['sha256'][:12]}... align="
                        f"{spec['elf']['pt_load_align']} -> {dest.relative_to(root)}"
                    )
            for name in pending_licenses:
                if name not in names:
                    failures.append(f"archive is missing {name}")
                    continue
                dest = tots_license_dest(root, name)
                install_member(archive, name, dest)
                errors = verify_pinned_file(dest, tots["licenseHashes"][name])
                if errors:
                    failures.extend(errors)
                else:
                    print(f"[tots] {name}: verified -> {dest.relative_to(root)}")

    if failures:
        for error in failures:
            print(f"[tots] ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
