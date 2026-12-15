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
export LC_ALL=C.UTF-8 TZ=UTC
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-XX:ActiveProcessorCount=1 -XX:+UseSerialGC"

project=$(cd -- "$(dirname -- "$0")" && pwd)
local_tools="$project/../The_BlackShell/.tooling"
java_target=11
output="$project/build"
mkdir -p "$output"
exec 9>"$output/build.lock"
flock -x 9
work=$(mktemp -d "$output/work.XXXXXX")
trap 'rm -rf -- "$work"' EXIT

select_jdk() {
    local candidate compiler
    compiler=$(command -v javac || true)
    if [[ -n $compiler ]]; then
        compiler=$(readlink -f "$compiler")
    fi
    for candidate in "${JAVA_HOME:-}" "${compiler%/bin/javac}" /usr/lib/jvm/java-21-openjdk* "$local_tools/jdk-21"; do
        if [[ -n $candidate && -x $candidate/bin/javac && -r $candidate/release ]] \
                && grep -q '^JAVA_VERSION="21[."]' "$candidate/release"; then
            export JAVA_HOME="$candidate" PATH="$candidate/bin:$PATH"
            return
        fi
    done
    # Debug builds and tests can still use the existing JDK on PATH.
    if [[ $mode == unsigned || $mode == release ]]; then
        printf 'Reproducible release builds require JDK 21. Set JAVA_HOME to its installation directory.\n' >&2
        exit 1
    fi
}

collect_sources() {
    find "$@" -name '*.java' -print0 | sort -z > "$work/sources"
    mapfile -d '' -t sources < "$work/sources"
}

create_jar() (
    # Omit the JDK-specific Created-By header and the filesystem's directory order.
    cd "$1"
    local -a classes
    find . -name '*.class' -print0 | sort -z > "$work/classes"
    mapfile -d '' -t classes < "$work/classes"
    jar --create --file "$2" --no-manifest --date=1980-01-01T00:00:02Z "${classes[@]}"
)

add_dex() (
    # APK signatures cover ZIP timestamps, file modes and extra fields such as UID/GID.
    cd "$1"
    chmod 0644 classes*.dex
    touch -t 198001010000.00 classes*.dex
    ZIP= ZIPOPT= zip -qX "$2" classes*.dex
)

sign_apk() {
    local aligned=$1 signed=$2
    shift 2
    # Keep zipalign's bytes intact for signature copying. Android 9+ needs no v1 files.
    "$sdk_tools/apksigner" sign "$@" --alignment-preserved true \
        --v1-signing-enabled false --v4-signing-enabled false --out "$signed" "$aligned"
    "$sdk_tools/apksigner" verify "$signed"
}

compile_core() {
    local -a sources
    collect_sources "$project/core/src/main/java"
    mkdir "$work/core"
    javac --release "$java_target" -Xlint:all -encoding UTF-8 -d "$work/core" "${sources[@]}"
    create_jar "$work/core" "$work/thenfold-core.jar"
}

find_sdk() {
    local candidate platform tools_version=36.0.0
    for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" \
        "$HOME/Android/Sdk" "$HOME/.buildozer/android/platform/android-sdk" \
        "$local_tools/android-sdk" /opt/android-sdk; do
        [[ -n $candidate ]] || continue
        platform="$candidate/platforms/android-$target_api"
        android_jar="$platform/android.jar"
        sdk_tools="$candidate/build-tools/$tools_version"
        if [[ -f $android_jar && -x $sdk_tools/aapt2 && -x $sdk_tools/d8 && -x $sdk_tools/zipalign \
            && -x $sdk_tools/apksigner && -f $platform/core-for-system-modules.jar ]]; then
            # Name the SDK's Java stubs as the automatic module java.base for javac.
            ln -sr "$platform/core-for-system-modules.jar" "$work/java.base.jar"
            return
        fi
    done
    printf 'Set ANDROID_HOME to an SDK with platform %s and Build Tools %s.\n' "$target_api" "$tools_version" >&2
    exit 1
}

compile_android() {
    local classes=$1 classpath=$2
    shift 2
    local -a sources
    collect_sources "$@"
    mkdir "$classes"
    # Compile against Android's APIs without exposing the host JDK's desktop libraries.
    javac -source "$java_target" -target "$java_target" -Xlint:all -encoding UTF-8 \
        --system none --module-path "$work/java.base.jar" --add-modules java.base \
        -classpath "$android_jar:$classpath" -d "$classes" "${sources[@]}"
    create_jar "$classes" "$classes.jar"
}

build_apk() {
    local manifest="$project/app/src/main/AndroidManifest.xml"
    local target_api min_api sdk_tools android_jar key_store
    local -a signer_args
    target_api=$(sed -n 's/.*android:targetSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$manifest")
    min_api=$(sed -n 's/.*android:minSdkVersion="\([0-9][0-9]*\)".*/\1/p' "$manifest")
    find_sdk

    mkdir "$work/generated" "$work/dex"
    "$sdk_tools/aapt2" compile --dir "$project/app/src/main/res" -o "$work/resources.zip"
    # Keep the installable APK non-debuggable so run-as cannot read the private journal.
    "$sdk_tools/aapt2" link -I "$android_jar" --manifest "$manifest" --java "$work/generated" \
        -o "$work/unsigned.apk" "$work/resources.zip"

    compile_android "$work/app" "$work/thenfold-core.jar" "$project/app/src/main/java" "$work/generated"
    "$sdk_tools/d8" --lib "$android_jar" --min-api "$min_api" --thread-count 1 \
        --output "$work/dex" "$work/app.jar" "$work/thenfold-core.jar"
    add_dex "$work/dex" "$work/unsigned.apk"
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
    sign_apk "$work/aligned.apk" "$work/$apk_name" "${signer_args[@]}"

    if [[ $mode == android-test-apk ]]; then
        build_android_test_apk "$android_jar" "$sdk_tools" "$min_api" "$target_api" "${signer_args[@]}"
    fi
}

build_android_test_apk() {
    local android_jar=$1 sdk_tools=$2 min_api=$3 target_api=$4
    shift 4
    local test_dir="$project/app/src/androidTest"

    mkdir "$work/android-test-dex"
    compile_android "$work/android-tests" "$work/app.jar:$work/thenfold-core.jar" "$test_dir/java"
    "$sdk_tools/d8" --lib "$android_jar" --classpath "$work/app.jar" --classpath "$work/thenfold-core.jar" \
        --min-api "$min_api" --thread-count 1 --output "$work/android-test-dex" "$work/android-tests.jar"
    "$sdk_tools/aapt2" link -I "$android_jar" --manifest "$test_dir/AndroidManifest.xml" \
        --min-sdk-version "$min_api" --target-sdk-version "$target_api" -o "$work/tests-unsigned.apk"
    add_dex "$work/android-test-dex" "$work/tests-unsigned.apk"
    "$sdk_tools/zipalign" -f 4 "$work/tests-unsigned.apk" "$work/tests-aligned.apk"
    sign_apk "$work/tests-aligned.apk" "$work/thenfold-android-tests.apk" "$@"
}

run_tests() {
    local -a sources
    collect_sources "$project/core/src/test/java"
    mkdir "$work/tests"
    javac --release "$java_target" -Xlint:all -encoding UTF-8 -classpath "$work/core" -d "$work/tests" "${sources[@]}"
    java -ea -classpath "$work/core:$work/tests" de.thenfold.core.CoreTests
}

printf 'Using CPU %s with one worker.\n' "$cpu"
select_jdk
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
