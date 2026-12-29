#!/usr/bin/env python3
"""Download the pinned qWDTT Android multi-ABI archive into app/src/main.

Reads the `qwdtt` section of native/lock.json, downloads
qwdtt-android-19f623aa.zip once into build/qwdtt-cache, verifies the archive
SHA-256, then installs:

  jniLibs/<abi>/libqwdtt.so     -> app/src/main/jniLibs/<abi>/libqwdtt.so (0755)
  qWDTT-LICENSE                 -> app/src/main/assets/licenses/qwdtt/

The `qwdtt` core family (libqwdtt.so) serves qWDTT itself (`-config`) and
CSQTT (`-csqtt-config`); both listen on a `tun-fd-sock` abstract UDS and
receive the TUN fd push-handoff (TunHandoff).
"""

from __future__ import annotations

import argparse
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
    qwdtt_dest,
    qwdtt_license_dest,
    repo_root,
    verify_elf_file,
    verify_pinned_file,
)

DOWNLOAD_ATTEMPTS = 3
CHUNK_SIZE = 256 * 1024


def download(url: str, target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = target.with_suffix(target.suffix + ".part")
    last_error: Exception | None = None
    for attempt in range(1, DOWNLOAD_ATTEMPTS + 1):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "mimic-fetch-qwdtt/1.0"})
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
                print(f"[qwdtt] retry {attempt}: {exc}", file=sys.stderr)
                time.sleep(attempt * 2)
    raise SystemExit(f"failed to download {url}: {last_error}")


def ensure_archive(root: Path, lock: dict, args: argparse.Namespace) -> Path:
    spec = lock["qwdtt"]["archive"]
    target = (
        Path(args.archive).resolve()
        if getattr(args, "archive", None)
        else root / "build" / "qwdtt-cache" / spec["asset"]
    )
    if target.is_file():
        errors = verify_pinned_file(target, spec)
        if not errors:
            return target
        if getattr(args, "archive", None):
            for error in errors:
                print(f"[qwdtt] ERROR: {error}", file=sys.stderr)
            raise SystemExit(1)
        target.unlink()
    print(f"[qwdtt] downloading {spec['url']}")
    download(spec["url"], target)
    errors = verify_pinned_file(target, spec)
    if errors:
        for error in errors:
            print(f"[qwdtt] ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
    print(f"[qwdtt] archive verified sha256={spec['sha256'][:12]}...")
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


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=None, help="repository root (default: parent of scripts/)")
    parser.add_argument("--force", action="store_true", help="re-extract even if installed files match")
    parser.add_argument("--archive", default=None, help="use a local qwdtt-android archive")
    args = parser.parse_args()

    root = repo_root(args.root)
    lock = load_lock(root)
    qwdtt = lock["qwdtt"]
    failures: list[str] = []

    archive_path = ensure_archive(root, lock, args)
    pending_abis: list[str] = []
    for abi, spec in sorted(qwdtt["assets"].items()):
        dest = qwdtt_dest(root, abi)
        if not args.force and dest.is_file():
            if not verify_elf_file(dest, abi, spec, dest.read_bytes()):
                print(f"[qwdtt] {abi}: up to date ({dest.relative_to(root)})")
                continue
            print(f"[qwdtt] {abi}: installed file differs from lock, re-extracting")
        pending_abis.append(abi)

    pending_licenses: list[str] = []
    for name in qwdtt["licenseFiles"]:
        spec = qwdtt["licenseHashes"][name]
        dest = qwdtt_license_dest(root, name)
        if not args.force and dest.is_file() and not verify_pinned_file(dest, spec):
            print(f"[qwdtt] {name}: up to date ({dest.relative_to(root)})")
            continue
        pending_licenses.append(name)

    if pending_abis or pending_licenses:
        with zipfile.ZipFile(archive_path) as archive:
            names = set(archive.namelist())
            for abi in pending_abis:
                spec = qwdtt["assets"][abi]
                member = spec["asset"]
                if member not in names:
                    failures.append(f"archive is missing {member}")
                    continue
                dest = qwdtt_dest(root, abi)
                data = install_member(archive, member, dest)
                errors = verify_elf_file(dest, abi, spec, data)
                if errors:
                    failures.extend(errors)
                else:
                    print(
                        f"[qwdtt] {abi}: verified sha256={spec['sha256'][:12]}... align="
                        f"{spec['elf'].get('pt_load_align') if spec['elf'].get('pt_load_align') else '?'}"
                        f" -> {dest.relative_to(root)}"
                    )
            for name in pending_licenses:
                member = next(
                    (
                        candidate
                        for candidate in (
                            f"licenses/{name}",
                            f"qwdtt/arm64-v8a/{name}",
                            name,
                        )
                        if candidate in names
                    ),
                    None,
                )
                if member is None:
                    failures.append(f"archive is missing {name}")
                    continue
                dest = qwdtt_license_dest(root, name)
                install_member(archive, member, dest)
                errors = verify_pinned_file(dest, qwdtt["licenseHashes"][name])
                if errors:
                    failures.extend(errors)
                else:
                    print(f"[qwdtt] {name}: verified -> {dest.relative_to(root)}")

    if failures:
        for error in failures:
            print(f"[qwdtt] ERROR: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
