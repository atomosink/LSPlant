#!/usr/bin/env bash
set -euo pipefail
bridge_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
out="$(mktemp -d "${TMPDIR:-/tmp}/lsplant-bridge-jvm.XXXXXX")"
trap 'rm -rf -- "$out"' EXIT
mapfile -d '' sources < <(find "$bridge_dir/src/main/java" "$bridge_dir/src/test/java" -name '*.java' -print0)
javac --release 11 -Xlint:all -Werror -d "$out" "${sources[@]}"
java -ea -cp "$out" io.github.atomosink.lsplant.bridge.BridgeJvmTest
