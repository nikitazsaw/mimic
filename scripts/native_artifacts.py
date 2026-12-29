#!/usr/bin/env python3
"""Shared helpers for verifying pinned native protocol cores (RoVS)."""

from __future__ import annotations

import hashlib
import json
import struct
from pathlib import Path

ELF_MAGIC = b"\x7fELF"
ELF_TYPE_NAMES = {1: "ET_REL", 2: "ET_EXEC", 3: "ET_DYN"}
MACHINE_BY_ABI = {
    "arm64-v8a": (2, 183),
    "armeabi-v7a": (1, 40),
    "x86_64": (2, 62),
}


def repo_root(default: str | Path | None = None) -> Path:
    if default is not None:
        return Path(default).resolve()
    return Path(__file__).resolve().parent.parent


def load_lock(root: Path) -> dict:
    lock_path = root / "native" / "lock.json"
    return json.loads(lock_path.read_text(encoding="utf-8"))


def rovs_dest(root: Path, abi: str) -> Path:
    return root / "app" / "src" / "main" / "jniLibs" / abi / "librovs.so"


def tots_dest(root: Path, abi: str) -> Path:
    return root / "app" / "src" / "main" / "jniLibs" / abi / "libtots.so"


def tots_license_dest(root: Path, name: str) -> Path:
    return root / "app" / "src" / "main" / "assets" / "licenses" / "tots" / name


def mrtt_dest(root: Path, abi: str) -> Path:
    return root / "app" / "src" / "main" / "jniLibs" / abi / "libmrtt.so"


def mrtt_license_dest(root: Path, name: str) -> Path:
    return root / "app" / "src" / "main" / "assets" / "licenses" / "mrtt" / name


def qwdtt_dest(root: Path, abi: str) -> Path:
    return root / "app" / "src" / "main" / "jniLibs" / abi / "libqwdtt.so"


def qwdtt_license_dest(root: Path, name: str) -> Path:
    return root / "app" / "src" / "main" / "assets" / "licenses" / "qwdtt" / name


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def inspect_elf(data: bytes) -> dict:
    if len(data) < 64 or data[:4] != ELF_MAGIC:
        raise ValueError("not an ELF file (bad magic)")
    elf_class = data[4]
    if data[5] != 1:
        raise ValueError("unsupported ELF endianness")
    if elf_class not in (1, 2):
        raise ValueError(f"unsupported ELF class {elf_class}")
    e_type = struct.unpack_from("<H", data, 16)[0]
    e_machine = struct.unpack_from("<H", data, 18)[0]
    if elf_class == 2:
        phoff = struct.unpack_from("<Q", data, 32)[0]
        phentsize, phnum = struct.unpack_from("<HH", data, 54)
    else:
        phoff = struct.unpack_from("<I", data, 28)[0]
        phentsize, phnum = struct.unpack_from("<HH", data, 42)
    aligns = []
    for index in range(phnum):
        offset = phoff + index * phentsize
        if offset + phentsize > len(data):
            raise ValueError("truncated ELF program header table")
        p_type = struct.unpack_from("<I", data, offset)[0]
        if p_type != 1:  # PT_LOAD
            continue
        if elf_class == 2:
            p_align = struct.unpack_from("<Q", data, offset + 48)[0]
        else:
            p_align = struct.unpack_from("<I", data, offset + 28)[0]
        aligns.append(p_align)
    if not aligns:
        raise ValueError("ELF has no PT_LOAD segments")
    return {
        "class": 64 if elf_class == 2 else 32,
        "machine": e_machine,
        "type": ELF_TYPE_NAMES.get(e_type, f"type_{e_type}"),
        "pt_load_aligns": sorted(set(aligns)),
    }


def verify_pinned_file(path: Path, spec: dict) -> list[str]:
    if not path.is_file():
        return [f"{path}: file is missing"]
    data = path.read_bytes()
    return verify_pinned_bytes(path, data, spec)


def verify_pinned_bytes(label: Path | str, data: bytes, spec: dict) -> list[str]:
    errors: list[str] = []
    if len(data) != spec["size"]:
        errors.append(f"{label}: size {len(data)} != pinned {spec['size']}")
    actual_sha = hashlib.sha256(data).hexdigest()
    if actual_sha != spec["sha256"]:
        errors.append(f"{label}: sha256 {actual_sha} != pinned {spec['sha256']}")
    return errors


def verify_rovs_file(path: Path, abi: str, spec: dict) -> list[str]:
    if not path.is_file():
        return [f"{path}: file is missing"]
    return verify_elf_file(path, abi, spec, path.read_bytes())


def jorey_dest(root: Path, abi: str) -> Path:
    return root / "app" / "src" / "main" / "jniLibs" / abi / "libmimic-jorey.so"


def verify_jorey_file(path: Path, abi: str, spec: dict) -> list[str]:
    """Same size/sha256/ELF checks as RoVS (error messages carry the path only)."""
    return verify_rovs_file(path, abi, spec)


def verify_elf_file(path: Path, abi: str, spec: dict, data: bytes) -> list[str]:
    errors = verify_pinned_bytes(path, data, spec)
    try:
        elf = inspect_elf(data)
    except ValueError as exc:
        errors.append(f"{path}: {exc}")
        return errors
    expected = spec.get("elf", {})
    if expected.get("class") is not None and elf["class"] != expected["class"]:
        errors.append(f"{path}: ELF class {elf['class']} != expected {expected['class']}")
    if expected.get("machine") is not None and elf["machine"] != expected["machine"]:
        errors.append(f"{path}: e_machine {elf['machine']} != expected {expected['machine']}")
    if expected.get("type") is not None and elf["type"] != expected["type"]:
        errors.append(f"{path}: ELF type {elf['type']} != expected {expected['type']}")
    align = expected.get("pt_load_align")
    if align is not None and elf["pt_load_aligns"] != [align]:
        errors.append(f"{path}: PT_LOAD p_align {elf['pt_load_aligns']} != expected [{align}]")
    abi_class, abi_machine = MACHINE_BY_ABI[abi]
    if elf["class"] != (64 if abi_class == 2 else 32) or elf["machine"] != abi_machine:
        errors.append(
            f"{path}: ELF class/machine {elf['class']}/{elf['machine']} does not match ABI {abi}"
        )
    return errors
