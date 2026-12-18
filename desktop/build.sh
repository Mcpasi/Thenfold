#!/usr/bin/env bash
set -euo pipefail

mode=${1:-check}
if (( $# > 1 )) || [[ ! $mode =~ ^(build|check|test|gui-test)$ ]]; then
    printf 'Usage: %s [build|check|test|gui-test]\n' "$0" >&2
    exit 2
fi

affinity=$(awk '/^Cpus_allowed_list:/{print $2}' /proc/self/status)
cpu=${affinity%%[-,]*}
if [[ $affinity != "$cpu" ]]; then
    exec taskset -c "$cpu" bash "$0" "$@"
fi
export LC_ALL=C.UTF-8 TZ=UTC
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:+$JAVA_TOOL_OPTIONS }-XX:ActiveProcessorCount=1 -XX:+UseSerialGC"
if [[ -n ${JAVA_HOME:-} ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi

desktop=$(cd -- "$(dirname -- "$0")" && pwd)
core="$desktop/../core/src"
output="$desktop/build"
mkdir -p "$output"
exec 9>"$output/build.lock"
flock -x 9
work=$(mktemp -d "$output/work.XXXXXX")
trap 'rm -rf -- "$work"' EXIT

compile() {
    local classes=$1 classpath=$2
    shift 2
    local -a sources
    find "$@" -name '*.java' -print0 | sort -z > "$work/sources"
    mapfile -d '' -t sources < "$work/sources"
    javac --release 11 -Xlint:all -encoding UTF-8 -classpath "$classpath" -d "$classes" "${sources[@]}"
}

printf 'Building Thenfold Desktop on CPU %s with one worker.\n' "$cpu"
mkdir -p "$work/classes/META-INF"
compile "$work/classes" "$work/classes" "$core/main/java"
compile "$work/classes" "$work/classes" "$desktop/src/main/java"
cp -R "$desktop/src/main/resources/." "$work/classes/"
(
    cd "$work/classes"
    # Write the manifest ourselves to omit the JDK's Created-By header.
    printf 'Manifest-Version: 1.0\r\nMain-Class: de.thenfold.desktop.ui.DesktopApp\r\n\r\n' > META-INF/MANIFEST.MF
    find de -type f -print0 | sort -z > "$work/files"
    mapfile -d '' -t files < "$work/files"
    jar --create --file "$work/thenfold-desktop.jar" --no-manifest --date=1980-01-01T00:00:02Z \
        META-INF/MANIFEST.MF "${files[@]}"
)
jar_file="$output/thenfold-desktop.jar"
mv -- "$work/thenfold-desktop.jar" "$jar_file"
printf 'Built %s.\n' "$jar_file"
if [[ $mode == build ]]; then
    exit 0
fi

mkdir "$work/tests" "$work/home"
compile "$work/tests" "$jar_file" "$core/test/java" "$desktop/src/test/java"
java_args=(-ea -Duser.language=en -Duser.country=US -Duser.home="$work/home" -classpath "$jar_file:$work/tests")
java "${java_args[@]}" -Djava.awt.headless=true de.thenfold.core.CoreTests
java "${java_args[@]}" -Djava.awt.headless=true de.thenfold.desktop.DesktopTests
if [[ $mode == gui-test ]]; then
    for screen in 1280x900 1920x1080; do
        printf 'Testing the Swing windows at %s.\n' "$screen"
        xvfb-run -a -s "-screen 0 ${screen}x24" java "${java_args[@]}" de.thenfold.desktop.ui.WindowTests
    done
fi
