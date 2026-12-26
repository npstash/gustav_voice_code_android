#!/usr/bin/env bash
# Launcher of the build tools. It makes the toolchain in .local_assets/ and uses it. It installs nothing globally.
#   run.sh setup              make the toolchain: JDK, Android command-line tools, platform, build tools
#   run.sh test [gradle args] the static analysis, the JVM tests with their line coverage and the module checks; CI runs it
#   run.sh lint               the static analysis only
#   run.sh build              read the design (design-import), then the debug build; prints the path of the APK
#   run.sh design-import      read figma/design.fig, check it, and write theme/tokens.json
#   run.sh design-seed SOURCE write figma/design.fig from SOURCE, an earlier Figma file with the icons
#   run.sh release --vault NAME --system NAME   build the APK of a release from the commit, signed with the release
#                             key in the vault system; on a branch, the version has the branch and the commit
#   run.sh install            install the debug build on the attached device
#   run.sh grant              grant the runtime permissions of the app on the device
#   run.sh start | stop       start the launcher activity | force the stop of the app
#   run.sh config FILE [--internal]   put FILE as config.json into the folder of the app
#   run.sh config-show        print the keys of config.json on the device, without the password
#   run.sh logcat [seconds]   print the logcat lines of the app
#   run.sh screenshot NAME    save a screenshot as .local_assets/device/NAME.png
#   run.sh gradle ARGS        run the Gradle wrapper with the toolchain
#   run.sh phone COMMAND      operate the app on the device; "run.sh phone" prints the commands
#   run.sh roundtrip --vault NAME --system NAME ROOM URL [--clicks N] [--verbose]   measure the audio round
#                             trip of the app; the vault system holds the key and the secret of the LiveKit server
# Variables, also from the optional file .local_assets/local.env:
#   ADB                       the adb program (default: adb.exe, then adb)
#   ANDROID_SERIAL            the serial number of the device
#   ANDROID_LICENSES_DIR      a folder with the accepted licence files of the Android SDK
# On a GitHub runner, the JDK 17 and the Android SDK of the runner are used.
set -euo pipefail
dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
assets="$dir/.local_assets"
tools="$assets/toolchain"
home="$assets/home"
app_id="io.github.npstash.gustav.voicecode"
apk="$assets/build/app/outputs/apk/debug/app-debug.apk"

jdk_version="17.0.21.1+2"
jdk_url="https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_linux_hotspot_17.0.21.1_2.tar.gz"
jdk_sha256="0b0ac5eab6db6abaec68c9913bcddb31321e5da411c45073d520d9c125e6f7b4"
cmdline_url="https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip"
cmdline_sha256="7ec965280a073311c339e571cd5de778b9975026cfcbe79f2b1cdcb1e15317ee"
# The checksum that Gradle publishes for the wrapper file of the version 8.14.3.
wrapper_sha256="7d3a4ac4de1c32b59bc6a4eb8ecb8e612ccd0cf1ae1e99f66902da64df296172"
# The library file of the Gustav Android Auto SDK that a release holds.
sdk_version="0.1.0"
sdk_sha256="f407f9538987b16a54086ea2a646b2cfe00dbe1d2aec602d1da485fa1bea952d"
sdk_packages=("platforms;android-36" "build-tools;36.1.0" "platform-tools")

if [[ -f "$assets/local.env" ]]; then
    # shellcheck disable=SC1091
    . "$assets/local.env"
fi

fetch() { # fetch URL FILE SHA256
    if [[ ! -f "$2" ]]; then
        mkdir -p "$(dirname "$2")"
        curl --fail --location --silent --show-error --output "$2.part" "$1"
        mv "$2.part" "$2"
    fi
    echo "$3  $2" | sha256sum --check --quiet
}

setup_jdk() {
    if [[ "${GITHUB_ACTIONS:-}" == "true" && -n "${JAVA_HOME_17_X64:-}" ]]; then
        export JAVA_HOME="$JAVA_HOME_17_X64"
    else
        export JAVA_HOME="$tools/jdk/jdk-$jdk_version"
        if [[ ! -x "$JAVA_HOME/bin/java" ]]; then
            fetch "$jdk_url" "$tools/dl/jdk.tar.gz" "$jdk_sha256"
            mkdir -p "$tools/jdk"
            tar -xzf "$tools/dl/jdk.tar.gz" -C "$tools/jdk"
        fi
    fi
    export PATH="$JAVA_HOME/bin:$PATH"
}

setup_sdk() {
    if [[ "${GITHUB_ACTIONS:-}" == "true" && -n "${ANDROID_HOME:-}" ]]; then
        return
    fi
    export ANDROID_HOME="$tools/android-sdk"
    local sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
    if [[ ! -x "$sdkmanager" ]]; then
        fetch "$cmdline_url" "$tools/dl/cmdline-tools.zip" "$cmdline_sha256"
        rm -rf "$tools/dl/cmdline-tools"
        unzip -q "$tools/dl/cmdline-tools.zip" -d "$tools/dl"
        mkdir -p "$ANDROID_HOME/cmdline-tools"
        mv "$tools/dl/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
    fi
    local package missing=()
    for package in "${sdk_packages[@]}"; do
        [[ -d "$ANDROID_HOME/${package//;//}" ]] || missing+=("$package")
    done
    if (( ${#missing[@]} > 0 )); then
        if [[ ! -d "$ANDROID_HOME/licenses" ]]; then
            if [[ -z "${ANDROID_LICENSES_DIR:-}" || ! -d "$ANDROID_LICENSES_DIR" ]]; then
                echo "Set ANDROID_LICENSES_DIR to a folder with the accepted licence files of the Android SDK." >&2
                exit 1
            fi
            mkdir -p "$ANDROID_HOME/licenses"
            cp "$ANDROID_LICENSES_DIR"/* "$ANDROID_HOME/licenses/"
        fi
        "$sdkmanager" --sdk_root="$ANDROID_HOME" "${missing[@]}" </dev/null >/dev/null
    fi
}

setup() {
    mkdir -p "$home" "$assets/tmp"
    export GRADLE_USER_HOME="$home/.gradle"
    export ANDROID_USER_HOME="$home/.android"
    export XDG_CACHE_HOME="$home/.cache" XDG_CONFIG_HOME="$home/.config" XDG_DATA_HOME="$home/.local/share"
    setup_jdk
    setup_sdk
    export ANDROID_SDK_ROOT="$ANDROID_HOME"
}

gradle() {
    # The wrapper file runs before each check of Gradle itself: it must be the file that Gradle published.
    echo "$wrapper_sha256  $dir/gradle/wrapper/gradle-wrapper.jar" | sha256sum --check --quiet
    local jvm="-Duser.home=$home -Djava.io.tmpdir=$assets/tmp"
    GRADLE_OPTS="$jvm" "$dir/gradlew" --project-dir "$dir" --project-cache-dir "$assets/gradle-project" \
        "-Dorg.gradle.jvmargs=-Xmx3g $jvm" "-Pkotlin.project.persistent.dir=$assets/kotlin" "$@"
}

# Makes the Python runtime of the measuring program of the audio round trip.
setup_roundtrip() {
    local venv="$assets/roundtrip/venv" requirements="$dir/tests/roundtrip/requirements.txt"
    if [[ ! -x "$venv/bin/python" ]]; then
        python3 -m venv "$venv"
    fi
    if ! cmp --silent "$requirements" "$venv/requirements.txt"; then
        PIP_CACHE_DIR="$assets/roundtrip/pip-cache" "$venv/bin/python" -m pip install --quiet --requirement "$requirements"
        cp "$requirements" "$venv/requirements.txt"
    fi
    roundtrip_python="$venv/bin/python"
}

# Makes the Python runtime of the design tool.
setup_design() {
    local venv="$assets/design/venv" requirements="$dir/design/requirements.txt" development="$dir/design/requirements-dev.txt"
    if [[ ! -x "$venv/bin/python" ]]; then
        python3 -m venv "$venv"
    fi
    if ! cat "$requirements" "$development" | cmp --silent - "$venv/requirements.txt"; then
        PIP_CACHE_DIR="$assets/design/pip-cache" "$venv/bin/python" -m pip install --quiet --requirement "$requirements" --requirement "$development"
        cat "$requirements" "$development" >"$venv/requirements.txt"
    fi
    design_python="$venv/bin/python"
}

design() {
    (cd "$dir" && PYTHONPATH="$dir/design/src" PYTHONPYCACHEPREFIX="$assets/design/pycache" "$design_python" -m figma_design "$@")
}

adb() {
    local program="${ADB:-}"
    if [[ -z "$program" ]]; then
        program="$(command -v adb.exe || command -v adb || true)"
    fi
    if [[ -z "$program" ]]; then
        echo "Set ADB to the adb program." >&2
        exit 1
    fi
    if [[ -n "${ANDROID_SERIAL:-}" ]]; then
        "$program" -s "$ANDROID_SERIAL" "$@"
    else
        "$program" "$@"
    fi
}

host_path() { # adb.exe of Windows needs a Windows path
    if [[ "${ADB:-$(command -v adb.exe || true)}" == *.exe ]]; then wslpath -w "$1"; else echo "$1"; fi
}

command="${1:-}"
[[ $# -gt 0 ]] && shift
case "$command" in
    setup)
        setup
        echo "JAVA_HOME=$JAVA_HOME"
        echo "ANDROID_HOME=$ANDROID_HOME" ;;
    test)
        setup
        status=0
        gradle --continue staticAnalysis unitTests coverage moduleChecks "$@" || status=$?
        gradle --continue secondUiCheck -PuiModule=:ui_minimal "$@" || status=$?
        # The static analysis of the measuring program of the audio round trip.
        setup_roundtrip || status=$?
        (cd "$dir" && "$roundtrip_python" -m mypy --config-file tests/roundtrip/mypy.ini) || status=$?
        # The line coverage of the JVM tests is in .local_assets/coverage/, of the tests of the design tool in
        # .local_assets/coverage/design/: html/index.html and a report for programs. The file summary.txt has both.
        mkdir -p "$assets/coverage/design"
        # The design tool: its static analysis, its tests, and the check that theme/tokens.json agrees with the design.
        setup_design || status=$?
        (cd "$dir" && "$design_python" -m mypy --config-file design/mypy.ini) || status=$?
        (cd "$dir" && PYTHONPYCACHEPREFIX="$assets/design/pycache" COVERAGE_FILE="$assets/coverage/design/.coverage" "$design_python" -m pytest -c design/pytest.ini --rootdir "$dir" tests/design \
            --cov="$dir/design/src" --cov-report=term --cov-report="html:$assets/coverage/design/html" \
            --cov-report="json:$assets/coverage/design/coverage.json") || status=$?
        design import --check || status=$?
        # One report with the line coverage of the two test runs: the project, each folder and each file.
        "$design_python" "$dir/utils/coverage_summary.py" --root "$dir" --jvm "$assets/coverage/coverage.xml" \
            --python "$assets/coverage/design/coverage.json" --output "$assets/coverage/summary.txt" || status=$?
        exit "$status" ;;
    lint)
        setup
        gradle --continue staticAnalysis "$@" ;;
    build)
        setup_design
        design import
        setup
        gradle :app:assembleDebug "$@"
        echo "$apk" ;;
    release)
        # The version names the commit: a change that is not in the commit must not go into the APK.
        if [[ -n "$(git -C "$dir" status --porcelain)" ]]; then
            echo "The work tree has changes that are not in a commit. Commit them first." >&2
            exit 1
        fi
        branch="$(git -C "$dir" symbolic-ref --short HEAD)"
        suffix=""
        if [[ "$branch" != "main" ]]; then
            suffix="-${branch//\//-}-$(git -C "$dir" rev-parse --short=12 HEAD)"
        fi
        # A release has the car view: it needs the library file of the SDK, in the version of this commit.
        if ! echo "$sdk_sha256  $assets/aauto/gustav-aauto-sdk.aar" | sha256sum --check --quiet 2>/dev/null; then
            echo "The library file .local_assets/aauto/gustav-aauto-sdk.aar is missing or is not the version $sdk_version of the SDK." >&2
            exit 1
        fi
        setup
        gradle :app:assembleDebug "-PversionSuffix=$suffix"
        version="$("$ANDROID_HOME/build-tools/36.1.0/aapt2" dump badging "$apk" | sed -n "s/^package:.* versionName='\([^']*\)'.*/\1/p")"
        mkdir -p "$assets/release"
        signed="$assets/release/gustav_voice_code_android-$version.apk"
        setup_roundtrip
        "$roundtrip_python" "$dir/utils/sign_apk.py" "$@" --apksigner "$ANDROID_HOME/build-tools/36.1.0/apksigner" \
            --temporary "$assets/tmp" "$apk" "$signed"
        "$ANDROID_HOME/build-tools/36.1.0/apksigner" verify --print-certs "$signed" | grep "certificate SHA-256"
        echo "$signed" ;;
    gradle)
        setup
        gradle "$@" ;;
    design-import)
        setup_design
        design import ;;
    design-seed)
        setup_design
        design seed "${1:?Usage: run.sh design-seed SOURCE}" ;;
    phone)
        # shellcheck source=utils/phone.sh
        . "$dir/utils/phone.sh"
        phone "$@" ;;
    roundtrip)
        setup_roundtrip
        "$roundtrip_python" "$dir/tests/roundtrip/roundtrip.py" "$@" ;;
    install)
        adb install -r "$(host_path "$apk")" ;;
    grant)
        for permission in RECORD_AUDIO POST_NOTIFICATIONS BLUETOOTH_CONNECT; do
            adb shell pm grant "$app_id" "android.permission.$permission"
        done ;;
    start)
        adb shell am start -n "$app_id/.MainActivity" ;;
    stop)
        adb shell am force-stop "$app_id" ;;
    config)
        file="${1:?Usage: run.sh config FILE [--internal]}"
        if [[ ! -f "$file" ]]; then
            echo "No file $file" >&2
            exit 1
        fi
        # The message of adb stays visible: it tells the cause, e.g. no adb program, no device, a device that
        # is not authorized, or more than one device.
        device_state="$(adb get-state | tr -d '\r' || true)"
        if [[ "$device_state" != "device" ]]; then
            echo "No device is ready: adb get-state gives '${device_state:-no state}'. The line before this one gives the cause." >&2
            echo "No adb program: set ADB. More than one device: set ANDROID_SERIAL. Else connect the device and allow USB debugging on it." >&2
            exit 1
        fi
        if [[ "${2:-}" == "--internal" ]]; then
            folder="files"
        else
            folder="/sdcard/Android/data/$app_id/files"
            adb shell mkdir -p "$folder"
        fi
        target="$folder/config.json"
        # The file goes into a temporary file next to the target, and a move puts it in place: a transfer that
        # fails leaves the file from before, and no empty file.
        temporary="$folder/config.json.new"
        if ! adb shell "run-as $app_id true" >/dev/null 2>&1; then
            # run-as needs the debug build of the app on the device.
            echo "run-as is not possible for $app_id: the app is not installed, or it is not the debug build." >&2
            if [[ "$folder" == "files" ]]; then
                echo "The internal folder of the app needs run-as. Nothing is written." >&2
                exit 1
            fi
            echo "The file is pushed as the shell user. The app can have no right to read it:" >&2
            echo "open the view Settings; if it says 'The local file cannot be read', install the debug build and run this command again." >&2
            if ! adb push "$(host_path "$file")" "$temporary" || ! adb shell mv "$temporary" "$target"; then
                adb shell rm -f "$temporary" || true
                echo "The transfer into the folder $folder failed. The file $target is as before." >&2
                exit 1
            fi
            exit 0
        fi
        # The app writes the file itself: a file that the shell user pushes can have rights that the app cannot
        # read. With --internal, no copy of the file stays in a shared folder of the device.
        size="$(wc -c <"$file" | tr -d ' ')"
        written=""
        if adb shell "run-as $app_id sh -c 'mkdir -p $folder && cat > $temporary'" <"$file"; then
            written="$(adb shell "run-as $app_id sh -c 'wc -c < $temporary'" | tr -d ' \r\n' || true)"
        fi
        if [[ "$written" != "$size" ]] || ! adb shell "run-as $app_id mv $temporary $target"; then
            adb shell "run-as $app_id rm -f $temporary" || true
            echo "The app could not write the file into the folder $folder (${written:-0} of $size bytes)." >&2
            echo "The file $target is as before. A file or a folder of another user can be in the way:" >&2
            echo "look at the folder (adb shell ls -la $folder), remove what is in the way, and run this command again." >&2
            exit 1
        fi
        # The check reads the file as the app, and prints nothing of it.
        if ! adb shell "run-as $app_id sh -c 'cat $target > /dev/null'"; then
            echo "The app cannot read $target in the folder $folder: remove the file on the device (adb shell rm $target) and run this command again." >&2
            exit 1
        fi ;;
    config-show)
        # Prints the keys and the values that are not secret. It prints no part of the password.
        adb shell "cat /sdcard/Android/data/$app_id/files/config.json" | python3 -c '
import json, sys
try:
    values = json.load(sys.stdin)
except ValueError:
    sys.exit("config.json is not valid JSON")
if not isinstance(values, dict):
    sys.exit("config.json is not a JSON object")
for key, value in values.items():
    if key == "password":
        print(key + ": " + ("<set>" if value else "<not set>"))
    else:
        print(key + ": " + json.dumps(value))
' ;;
    logcat)
        seconds="${1:-0}"
        pid="$(adb shell pidof "$app_id" | tr -d '\r')"
        if [[ -z "$pid" ]]; then echo "The app does not run." >&2; exit 1; fi
        if [[ "$seconds" == "0" ]]; then
            adb logcat -d -v threadtime --pid="$pid"
        else
            timeout "$seconds" "${ADB:-adb.exe}" ${ANDROID_SERIAL:+-s "$ANDROID_SERIAL"} logcat -v threadtime --pid="$pid" || true
        fi ;;
    screenshot)
        name="${1:?Usage: run.sh screenshot NAME}"
        mkdir -p "$assets/device"
        adb exec-out screencap -p >"$assets/device/$name.png"
        echo "$assets/device/$name.png" ;;
    *)
        sed -n '2,25p' "${BASH_SOURCE[0]}" ;;
esac
