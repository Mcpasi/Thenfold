#!/usr/bin/env bash
set -euo pipefail

usage() {
    printf 'Run %s with [build|test|check|android-test-apk|unsigned] or release KEYSTORE ALIAS.\n' "$0" >&2
    exit 2
}

mode=${1:-check}
apk_name=thenfold-debug.apk
case $mode in
    build|test|check|android-test-apk)
        (( $# <= 1 )) || usage
        ;;
    unsigned)
        (( $# == 1 )) || usage
        apk_name=thenfold-release-unsigned.apk
        ;;
    release)
        (( $# == 3 )) || usage
        release_keystore=$2
        release_alias=$3
        apk_name=thenfold-release.apk
        if [[ ! -f $release_keystore || ! -r $release_keystore ]]; then
            printf 'Release keystore is missing or unreadable at %s.\n' "$release_keystore" >&2
            exit 1
        fi
        ;;
    *) usage ;;
esac

affinity=$(awk '/^Cpus_allowed_list:/{print $2}' /proc/self/status)
cpu=${affinity%%[-,]*}
if [[ $affinity != "$cpu" ]]; then
    exec taskset -c "$cpu" bash "$0" "$@"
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
    printf 'Android SDK platform %s is missing. Set ANDROID_HOME to the SDK path.\n' "$target_api" >&2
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
    printf 'Android SDK Build Tools are missing from %s.\n' "$sdk" >&2
    exit 1
}

build_apk() {
    local manifest="$project/app/src/main/AndroidManifest.xml"
    local target_api min_api sdk sdk_tools android_jar key_store
    local -a sources signer_args
    target_api=$(sed -n 's/.*android:targetSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$manifest")
    min_api=$(sed -n 's/.*android:minSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$manifest")
    find_sdk
    find_build_tools
    android_jar="$sdk/platforms/android-$target_api/android.jar"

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

    if [[ $mode == unsigned ]]; then
        mv -- "$work/aligned.apk" "$work/$apk_name"
        return
    fi

    if [[ $mode == release ]]; then
        signer_args=(--ks "$release_keystore" --ks-key-alias "$release_alias" --debuggable-apk-permitted false)
    else
        key_store="$output/debug.keystore"
        if [[ ! -f $key_store ]]; then
            keytool -genkeypair -keystore "$work/debug.keystore" -storepass android -keypass android \
                -alias androiddebugkey -dname 'CN=Thenfold Debug' -keyalg RSA -keysize 2048 -validity 10000
            mv -- "$work/debug.keystore" "$key_store"
        fi
        signer_args=(--ks "$key_store" --ks-key-alias androiddebugkey --ks-pass pass:android)
    fi
    "$sdk_tools/apksigner" sign "${signer_args[@]}" --v4-signing-enabled false \
        --out "$work/$apk_name" "$work/aligned.apk"
    "$sdk_tools/apksigner" verify "$work/$apk_name"

    if [[ $mode == android-test-apk ]]; then
        build_android_test_apk "$android_jar" "$sdk_tools" "$min_api" "$target_api" "${signer_args[@]}"
    fi
}

build_android_test_apk() {
    local android_jar=$1 sdk_tools=$2 min_api=$3 target_api=$4
    shift 4
    local test_dir="$project/app/src/androidTest"
    local -a sources

    mkdir "$work/android-tests" "$work/android-test-dex"
    mapfile -d '' -t sources < <(find "$test_dir/java" -name '*.java' -print0)
    javac -source 8 -target 8 -bootclasspath "$sdk_tools/core-lambda-stubs.jar:$android_jar" -encoding UTF-8 \
        -classpath "$work/app.jar:$work/thenfold-core.jar" -d "$work/android-tests" "${sources[@]}"
    jar --create --file "$work/android-tests.jar" -C "$work/android-tests" .
    "$sdk_tools/d8" --lib "$android_jar" --classpath "$work/app.jar" --classpath "$work/thenfold-core.jar" \
        --min-api "$min_api" --thread-count 1 --output "$work/android-test-dex" "$work/android-tests.jar"
    "$sdk_tools/aapt2" link -I "$android_jar" --manifest "$test_dir/AndroidManifest.xml" \
        --min-sdk-version "$min_api" --target-sdk-version "$target_api" -o "$work/tests-unsigned.apk"
    (cd "$work/android-test-dex" && zip -q "$work/tests-unsigned.apk" classes*.dex)
    "$sdk_tools/zipalign" -f 4 "$work/tests-unsigned.apk" "$work/tests-aligned.apk"
    "$sdk_tools/apksigner" sign "$@" --v4-signing-enabled false \
        --out "$work/thenfold-android-tests.apk" "$work/tests-aligned.apk"
    "$sdk_tools/apksigner" verify "$work/thenfold-android-tests.apk"
}

run_tests() {
    local -a sources
    mapfile -d '' -t sources < <(find "$project/core/src/test/java" -name '*.java' -print0)
    mkdir "$work/tests"
    javac --release 8 -encoding UTF-8 -classpath "$work/core" -d "$work/tests" "${sources[@]}"
    java -ea -classpath "$work/core:$work/tests" de.thenfold.core.CoreTests
}

printf 'Using CPU %s with one worker.\n' "$cpu"
compile_core
if [[ $mode == test ]]; then
    run_tests
    exit 0
fi

build_apk
if [[ $mode == release || $mode == unsigned ]]; then
    run_tests
fi
mv -- "$work/$apk_name" "$work/thenfold-core.jar" "$output/"
printf 'Built APK at %s.\n' "$output/$apk_name"
if [[ $mode == android-test-apk ]]; then
    mv -- "$work/thenfold-android-tests.apk" "$output/"
    printf 'Built Android test APK at %s.\n' "$output/thenfold-android-tests.apk"
fi
if [[ $mode == check ]]; then
    run_tests
fi
