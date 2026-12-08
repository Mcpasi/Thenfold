#!/usr/bin/env bash
set -euo pipefail

mode=${1:-check}
if (( $# > 1 )) || [[ $mode != build && $mode != test && $mode != check ]]; then
    printf 'Starte %s mit [build|test|check].\n' "$0" >&2
    exit 2
fi

affinity=$(awk '/^Cpus_allowed_list:/{print $2}' /proc/self/status)
cpu=${affinity%%[-,]*}
if [[ $affinity != "$cpu" ]]; then
    exec taskset -c "$cpu" bash "$0" "$mode"
fi
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-XX:ActiveProcessorCount=1 -XX:+UseSerialGC"

project=$(cd -- "$(dirname -- "$0")" && pwd)
output="$project/build"
mkdir -p "$output"
exec 9>"$output/build.lock"
flock -x 9
work=$(mktemp -d "$output/work.XXXXXX")
trap 'rm -rf -- "$work"' EXIT

compile_core() {
    local -a sources
    mapfile -d '' -t sources < <(find "$project/core/src/main/java" -name '*.java' -print0)
    mkdir "$work/core"
    javac --release 8 -encoding UTF-8 -d "$work/core" "${sources[@]}"
    jar --create --file "$work/thenfold-core.jar" -C "$work/core" .
}

find_sdk() {
    local candidate
    for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" \
        "$HOME/Android/Sdk" "$HOME/.buildozer/android/platform/android-sdk" \
        "$project/../The_BlackShell/.tooling/android-sdk" /opt/android-sdk; do
        if [[ -n $candidate && -f $candidate/platforms/android-$target_api/android.jar ]]; then
            sdk=$candidate
            return
        fi
    done
    printf 'Android SDK mit Plattform %s fehlt. Setze ANDROID_HOME auf den SDK-Pfad.\n' "$target_api" >&2
    exit 1
}

find_build_tools() {
    local candidate
    while IFS= read -r candidate; do
        if [[ -x $candidate/aapt2 && -x $candidate/d8 && -x $candidate/zipalign \
            && -x $candidate/apksigner && -f $candidate/core-lambda-stubs.jar ]]; then
            sdk_tools=$candidate
            return
        fi
    done < <(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d -print | sort -Vr)
    printf 'Android SDK Build Tools fehlen in %s.\n' "$sdk" >&2
    exit 1
}

build_apk() {
    local manifest="$project/app/src/main/AndroidManifest.xml"
    local target_api min_api sdk sdk_tools android_jar key_store
    local -a sources
    target_api=$(sed -n 's/.*android:targetSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$manifest")
    min_api=$(sed -n 's/.*android:minSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$manifest")
    find_sdk
    find_build_tools
    android_jar="$sdk/platforms/android-$target_api/android.jar"
    key_store="$output/debug.keystore"

    mkdir "$work/generated" "$work/app" "$work/dex"
    "$sdk_tools/aapt2" compile --dir "$project/app/src/main/res" -o "$work/resources.zip"
    # Keep the installable APK non-debuggable so run-as cannot read the private journal.
    "$sdk_tools/aapt2" link -I "$android_jar" --manifest "$manifest" --java "$work/generated" \
        -o "$work/unsigned.apk" "$work/resources.zip"

    mapfile -d '' -t sources < <(find "$project/app/src/main/java" "$work/generated" -name '*.java' -print0)
    javac -source 8 -target 8 -bootclasspath "$sdk_tools/core-lambda-stubs.jar:$android_jar" -encoding UTF-8 \
        -classpath "$work/thenfold-core.jar" -d "$work/app" "${sources[@]}"
    jar --create --file "$work/app.jar" -C "$work/app" .
    "$sdk_tools/d8" --lib "$android_jar" --min-api "$min_api" --thread-count 1 \
        --output "$work/dex" "$work/app.jar" "$work/thenfold-core.jar"
    (cd "$work/dex" && zip -q "$work/unsigned.apk" classes*.dex)
    "$sdk_tools/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"

    if [[ ! -f $key_store ]]; then
        keytool -genkeypair -keystore "$work/debug.keystore" -storepass android -keypass android \
            -alias androiddebugkey -dname 'CN=Thenfold Debug' -keyalg RSA -keysize 2048 -validity 10000
        mv -- "$work/debug.keystore" "$key_store"
    fi
    "$sdk_tools/apksigner" sign --ks "$key_store" --ks-key-alias androiddebugkey --ks-pass pass:android \
        --v4-signing-enabled false --out "$work/thenfold-debug.apk" "$work/aligned.apk"
    "$sdk_tools/apksigner" verify "$work/thenfold-debug.apk"
    mv -- "$work/thenfold-debug.apk" "$work/thenfold-core.jar" "$output/"
    printf 'APK unter %s erstellt.\n' "$output/thenfold-debug.apk"
}

run_tests() {
    local -a sources
    mapfile -d '' -t sources < <(find "$project/core/src/test/java" -name '*.java' -print0)
    mkdir "$work/tests"
    javac --release 8 -encoding UTF-8 -classpath "$work/core" -d "$work/tests" "${sources[@]}"
    java -ea -classpath "$work/core:$work/tests" de.thenfold.core.CoreTests
}

printf 'Thenfold auf CPU %s mit einem Worker\n' "$cpu"
compile_core
if [[ $mode != test ]]; then
    build_apk
fi
if [[ $mode != build ]]; then
    run_tests
fi
