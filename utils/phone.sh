# Functions that operate the app on the attached phone. run.sh reads this file and gives adb() and $app_id.
# The functions read and tap the views of the app only while the app is in front of the phone.
# shellcheck shell=bash

# run.sh stops at each failed part of a pipe. Thus no command of a pipe here ends before it read all input.

phone_usage() {
    cat >&2 <<'EOF'
Usage: run.sh phone COMMAND
  open                        bring the app to the front
  texts [NUMBER]              print the texts of the view
  tap TEXT                    tap the last item with this exact text, e.g. Connect
  type TEXT                   write TEXT into the first text field
  connection on|off           connect or disconnect with the Connection button
  microphone on|off           set the microphone button, and print its setting
  voice on|off                set the voice button, and print its setting
  recordings [NUMBER]         print the last starts and stops of the recording of the app
  audio-mode                  print the audio mode that is requested
  offline SECONDS             turn on the flight mode for this time
  on-mobile SECONDS CMD ...   turn off Wi-Fi, wait SECONDS, run CMD, then turn on Wi-Fi
EOF
    exit 2
}

phone_in_front() {
    local windows
    windows="$(adb shell dumpsys window | tr -d '\r')"
    [[ "$(grep mCurrentFocus <<<"$windows")" == *"$app_id/"* ]]
}

phone_need_front() {
    if ! phone_in_front; then
        echo "The app is not in front of the phone. Run: run.sh phone open" >&2
        exit 1
    fi
}

phone_view() { # one line for each item of the view
    adb exec-out uiautomator dump /dev/tty 2>/dev/null | tr -d '\r' | sed 's/<node/\n<node/g'
}

phone_tap_item() { # phone_tap_item ITEM: taps the middle of one line of phone_view
    local left top right bottom
    read -r left top right bottom < <(grep -o 'bounds="[^"]*"' <<<"$1" | grep -o '[0-9]\+' | xargs)
    adb shell input tap "$(((left + right) / 2))" "$(((top + bottom) / 2))"
}

phone_tap() {
    local item
    phone_need_front
    item="$(phone_view | grep --fixed-strings "text=\"$1\"" | tail -1 || true)"
    if [[ -z "$item" ]]; then
        echo "The view has no item \"$1\"." >&2
        exit 1
    fi
    phone_tap_item "$item"
}

phone_type() {
    local item
    phone_need_front
    item="$(phone_view | grep --fixed-strings 'class="android.widget.EditText"' | sed -n 1p || true)"
    if [[ -z "$item" ]]; then
        echo "The view has no text field." >&2
        exit 1
    fi
    phone_tap_item "$item"
    sleep 1
    # The input command of Android takes %s as a space.
    adb shell input text "$(printf '%q' "${1// /%s}")"
}

phone_button() { # phone_button NAME on|off
    local item wanted
    case "$2" in on) wanted=true ;; off) wanted=false ;; *) phone_usage ;; esac
    phone_need_front
    # The setting is in the item around the description.
    item="$(phone_view | grep --before-context 1 "content-desc=\"$1\"" | sed -n 1p || true)"
    if [[ -z "$item" ]]; then
        echo "The view has no button $1. Open the view Conversation." >&2
        exit 1
    fi
    if [[ "$item" != *"checked=\"$wanted\""* ]]; then
        phone_tap_item "$item"
        sleep 1
    fi
    item="$(phone_view | grep --before-context 1 "content-desc=\"$1\"" | sed -n 1p || true)"
    if [[ "$item" == *'checked="true"'* ]]; then echo "$1 on"; else echo "$1 off"; fi
}

phone_offline() {
    trap 'adb shell cmd connectivity airplane-mode disable' EXIT
    adb shell cmd connectivity airplane-mode enable
    sleep "$1"
}

phone_on_mobile() {
    local seconds="$1"
    shift
    trap 'adb shell svc wifi enable' EXIT
    adb shell svc wifi disable
    sleep "$seconds"
    "$@"
}

phone() {
    local command="${1:-}"
    shift || phone_usage
    case "$command" in
        open)
            adb shell am start -n "$app_id/.MainActivity" >/dev/null 2>&1
            for _ in 1 2 3 4 5; do
                if phone_in_front; then return; fi
                sleep 2
            done
            echo "The app does not come to the front. Unlock the phone." >&2
            exit 1 ;;
        texts) phone_need_front; phone_view | grep -o 'text="[^"]\+"' | cut -d'"' -f2 | sed -n "1,${1:-60}p" ;;
        tap) phone_tap "${1:?TEXT}" ;;
        type) phone_type "${1:?TEXT}" ;;
        connection) phone_button Connection "${1:-}" ;;
        microphone) phone_button Microphone "${1:-}" ;;
        voice) phone_button Voice "${1:-}" ;;
        recordings) adb shell dumpsys audio | tr -d '\r' | grep -E 'rec (start|stop|update)' \
            | grep --fixed-strings "pack:$app_id" | tail -n "${1:-5}" | cut -d' ' -f1-4 ;;
        audio-mode) adb shell dumpsys audio | tr -d '\r' | grep -o 'Requested mode = .*' | sed -n 1p ;;
        offline) phone_offline "${1:?SECONDS}" ;;
        on-mobile) [[ $# -ge 2 ]] || phone_usage; phone_on_mobile "$@" ;;
        *) phone_usage ;;
    esac
}
