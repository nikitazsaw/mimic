#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
#
# Builds libmimic-jorey.so for the supported Android ABIs.
# Adapted from the LaLune project's Core/Jorey build script
# (Apache-2.0, Copyright 2026 The LaLune Project Authors).
#
# Usage: build-android.sh <path-to-ndk> <output-dir> [rust-target ...]

set -euo pipefail

ndk=$(cd -- "$1" && pwd)
output=$2
shift 2
# LuaJIT (mlua vendored build) passes the compiler path through make. Use a
# short symlink even when the SDK is installed under a directory with spaces.
scratch=$(mktemp -d)
trap 'unlink "$scratch/ndk"; rmdir "$scratch"' EXIT
ln -s "$ndk" "$scratch/ndk"
toolchain="$scratch/ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
if (($# == 0)); then
    set -- aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
fi

mkdir -p "$output"
for target in "$@"; do
    case "$target" in
        aarch64-linux-android) abi=arm64-v8a; clang=aarch64-linux-android24-clang ;;
        armv7-linux-androideabi) abi=armeabi-v7a; clang=armv7a-linux-androideabi24-clang ;;
        x86_64-linux-android) abi=x86_64; clang=x86_64-linux-android24-clang ;;
        *) printf 'Unsupported Android target: %s\n' "$target" >&2; exit 1 ;;
    esac
    tool_target=${target//-/_}
    compiler="$toolchain/$clang"
    builtins=$("$compiler" --print-libgcc-file-name)
    test -f "$builtins"
    rustup target add "$target"
    lock_flag=""
    if [[ -f "$root/Cargo.lock" ]]; then
        lock_flag="--locked"
    fi
    # shellcheck disable=SC2086
    env "CARGO_TARGET_${tool_target^^}_LINKER=$compiler" \
        "CC_${tool_target}=$toolchain/$clang" \
        "AR_${tool_target}=$toolchain/llvm-ar" \
        CARGO_TARGET_DIR="$root/target" \
        cargo rustc --manifest-path "$root/Cargo.toml" $lock_flag --release --target "$target" \
        -- -C "link-arg=$builtins" -C "link-arg=-Wl,-z,max-page-size=16384"
    install -D -m 755 "$root/target/$target/release/mimic-jorey" "$output/$abi/libmimic-jorey.so"
done
