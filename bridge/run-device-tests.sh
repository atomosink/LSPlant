#!/usr/bin/env bash
set -euo pipefail
artifact_dir="${1:?Usage: run-device-tests.sh <artifact-directory>}"
mkdir -p validation-results
mapfile -d '' apks < <(find "$artifact_dir" -name '*.apk' -print0)
if [ "${#apks[@]}" -ne 1 ]; then
    printf 'Expected one library instrumentation APK, found %s\n' "${#apks[@]}" >&2
    exit 1
fi
adb install -r "${apks[0]}"
components="$(adb shell pm list instrumentation)"
runner=""
while IFS= read -r line; do
    if [[ "$line" =~ instrumentation:([^[:space:]]+) ]] && [[ "$line" == *atomosink*bridge* ]]; then
        runner="${BASH_REMATCH[1]}"
        break
    fi
done <<< "$components"
if [ -z "$runner" ]; then
    printf 'Bridge instrumentation runner not found: %s\n' "$components" >&2
    exit 1
fi
for class in BridgeDeviceTest HiddenApiDeviceTest; do
    # Separate am instrument invocations isolate the hidden API policy change.
    adb shell am instrument -w -r -e class "io.github.atomosink.lsplant.bridge.$class" "$runner" \
        | tee "validation-results/$class.txt"
    if ! grep -Eq 'OK \([1-9][0-9]* tests?\)' "validation-results/$class.txt"; then
        printf 'Instrumentation did not pass: %s\n' "$class" >&2
        exit 1
    fi
done
adb logcat -d > validation-results/logcat.txt
