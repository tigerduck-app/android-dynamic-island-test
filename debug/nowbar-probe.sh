#!/usr/bin/env bash
# Report whether an Android 16 Live Update / Samsung Now Bar chip is actually
# live for this app, and on which surface.
#
# Reads back what the OS did with the posted notification instead of trusting
# that the post succeeded. Nothing here needs root; all of it is dumpsys.
#
# Usage:
#   ./debug/nowbar-probe.sh                 # one-shot report
#   ./debug/nowbar-probe.sh --watch 3       # re-run every 3s (proves the ticker is live)
#   ./debug/nowbar-probe.sh --raw           # also print the raw Samsung list block
#
# Options:
#   -s, --serial SER   target device (default: auto-pick / prompt)
#   -p, --package PKG  app id (default: com.test.island.dynamic.android)

set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=_lib.sh
source "$SCRIPT_DIR/_lib.sh"

PKG="$PKG_DEFAULT"
SERIAL=""
WATCH=0
RAW="false"

usage() { sed -n '2,/^[^#]/p' "$0" | sed '$d' | sed 's/^# \{0,1\}//'; exit "${1:-0}"; }

while (( $# )); do
  case "$1" in
    --watch)      WATCH="${2:?--watch needs seconds}"; shift 2 ;;
    --raw)        RAW="true"; shift ;;
    -s|--serial)  SERIAL="${2:?--serial needs a value}"; shift 2 ;;
    -p|--package) PKG="${2:?--package needs a value}";   shift 2 ;;
    -h|--help)    usage 0 ;;
    *) echo "unknown arg: $1" >&2; usage 1 ;;
  esac
done

require adb
[[ -n "$SERIAL" ]] || SERIAL="$(pick_device device)"

hdr() { printf '\n\033[1m== %s\033[0m\n' "$1"; }
kv()  { printf '  %-34s %s\n' "$1" "${2:-—}"; }

probe_once() {
  # dumpsys systemui is ~35k lines; take it once per run, not per lookup.
  local sysui notif
  sysui="$(mktemp "${TMPDIR:-/tmp}/sysui.XXXXXX")"
  notif="$(mktemp "${TMPDIR:-/tmp}/notif.XXXXXX")"
  adb -s "$SERIAL" shell dumpsys activity service com.android.systemui >"$sysui" 2>/dev/null || true
  adb -s "$SERIAL" shell dumpsys notification --noredact  >"$notif" 2>/dev/null || true

  local manu model sdk rel oneui
  manu="$(ash "$SERIAL" 'getprop ro.product.manufacturer')"
  model="$(ash "$SERIAL" 'getprop ro.product.model')"
  sdk="$(ash "$SERIAL" 'getprop ro.build.version.sdk')"
  rel="$(ash "$SERIAL" 'getprop ro.build.version.release')"
  oneui="$(ash "$SERIAL" 'getprop ro.build.version.oneui')"

  hdr "Device"
  kv "manufacturer / model" "$manu / $model"
  kv "android" "$rel (SDK $sdk)"
  [[ -n "$oneui" ]] && kv "One UI (raw / decoded)" \
    "$oneui / $((oneui/10000)).$(( (oneui/100)%100 )).$((oneui%100))"

  hdr "Permissions"
  local pkgdump
  pkgdump="$(adb -s "$SERIAL" shell dumpsys package "$PKG" 2>/dev/null | tr -d '\r' || true)"
  kv "POST_NOTIFICATIONS" \
    "$(grep -oE 'POST_NOTIFICATIONS: granted=[a-z]+' <<<"$pkgdump" | head -1)"
  kv "POST_PROMOTED_NOTIFICATIONS" \
    "$(grep -oE 'POST_PROMOTED_NOTIFICATIONS: granted=[a-z]+' <<<"$pkgdump" | head -1)"

  hdr "Our notification"
  # Only this package's record. On a phone in daily use other apps post ongoing
  # notifications too, and a file-wide grep reported their short text and
  # Samsung extras as ours. A record starts at its own header line in the
  # posted list, whose pkg= must be this package exactly, and runs to the next
  # record or section heading (at most two spaces in). Not by indentation: a multi-line
  # text extra carries on at column 0. Of several, the first the OS promoted wins.
  local ours flags short keys reckey
  ours="$(PKG="$PKG" awk '
    function flush() {
      if (rec != "") {
        if (chosen == "" && promoted) chosen = rec
        else if (first == "") first = rec
      }
      rec = ""; promoted = 0; mine = 0; flagsSeen = 0; public = 0
    }
    BEGIN { pkg = ENVIRON["PKG"] }
    { gsub(/\r/, "") }
    # Inside an extras block a text value prints verbatim, line breaks and all,
    # so nothing there is a heading or a record header, whosever it is.
    # The block ends at a brace as deep as its extras={ line, not at any brace.
    inExtras { if ($0 == closer) inExtras = 0; if (mine && !public) rec = rec $0 "\n"; next }
    /^[ \t]+extras=\{[ \t]*$/ { inExtras = 1; closer = $0; sub(/extras=\{.*/, "}", closer) }
    # Only the posted list: "Enqueued Notification List" and the archives hold
    # records that are not showing.
    # A heading sits at most two spaces in (AOSP prints the posted list one
    # space in, One UI two); records and their fields sit deeper.
    /^ {0,2}[^ \t]/ && !/^[ \t]*NotificationRecord\(0x/ { flush(); posted = ($0 ~ /^ {0,2}Notification List:/); next }
    posted && match($0, /^[ \t]*NotificationRecord\(0x[0-9a-f]+: pkg=/) {
      flush()
      split(substr($0, RSTART + RLENGTH), a, " ")
      mine = (a[1] == pkg)
    }
    # The lock-screen version follows; its extras are not the posted ones.
    mine && /^[ \t]+publicNotification=/ { public = 1 }
    mine && !public {
      rec = rec $0 "\n"
      # The record'"'"'s own flags line comes before its extras; a text extra
      # that happens to read flags=... must not count.
      if (!flagsSeen && $0 ~ /^[ \t]+flags=/) {
        flagsSeen = 1
        if ($0 ~ /PROMOTED_ONGOING/) promoted = 1
      }
    }
    END { flush(); printf "%s", (chosen != "" ? chosen : first) }
  ' "$notif")"
  flags="$(grep -m1 -E '^[[:space:]]+flags=' <<<"$ours" | grep -oE 'flags=[^[:space:]]*' || true)"
  reckey="$(grep -m1 -E '^[[:space:]]+key=' <<<"$ours" | sed -E 's/^[[:space:]]+key=//' || true)"
  short="$(grep -oE 'android\.shortCriticalText=String \([^)]*\)' <<<"$ours" | head -1 || true)"
  keys="$(grep -oE '^[[:space:]]+android\.ongoingActivityNoti\.[A-Za-z.]+=' <<<"$ours" \
          | sed -E 's/^[[:space:]]+//; s/=$//' | sort -u | tr '\n' ' ' || true)"
  kv "posted" "$( [[ -n "$flags" ]] && echo yes || echo NO )"
  kv "flags" "${flags#flags=}"
  kv "FLAG_PROMOTED_ONGOING" "$( [[ "$flags" == *PROMOTED_ONGOING* ]] && echo yes || echo no )"
  kv "shortCriticalText" "${short##*=String }"
  kv "ongoingActivityNoti keys" "${keys:-none}"

  # --- Samsung lane -------------------------------------------------------
  local samsung="" lane="" prom="" style="" block="" found=""
  if [[ -n "$oneui" ]] || grep -q "OngoingActivityController" "$sysui"; then samsung="yes"; fi
  if [[ -n "$samsung" ]]; then
    hdr "Samsung Now Bar (即時通知)"
    block="$(sed -n '/^[[:space:]]*Showing list[[:space:]]*$/,/^[[:space:]]*Ongoing Activity History[[:space:]]*$/p' "$sysui" || true)"
    # Each entry starts at its appName line, under the last list header seen.
    # An entry is ours when its key's package field is this package exactly;
    # the one with our record's key wins, then Showing over Hidden over Pending.
    # List, promoted and style all come from that one entry.
    found="$(PKG="$PKG" WANT="$reckey" awk '
      function done_entry(   f, score) {
        if (ekey != "") {
          split(ekey, f, "|")
          if (f[2] == pkg) {
            score = (ekey == want ? 10 : 0) + (elist == "Showing" ? 3 : elist == "Hidden" ? 2 : 1)
            if (score > best) { best = score; out = elist "|" eprom "|" estyle }
          }
        }
        ekey = ""; eprom = ""; estyle = ""
      }
      BEGIN { pkg = ENVIRON["PKG"]; want = ENVIRON["WANT"] }
      { gsub(/\r/, "") }
      # Headings alone on their line: an app label or key can contain the words.
      /^[ \t]*Showing list[ \t]*$/ { done_entry(); cur = "Showing"; next }
      /^[ \t]*Hidden list[ \t]*$/  { done_entry(); cur = "Hidden"; next }
      /^[ \t]*Pending list[ \t]*$/ { done_entry(); cur = "Pending"; next }
      /^[ \t]*Ongoing Activity History[ \t]*$/ { done_entry(); cur = ""; next }
      /^[ \t]*appName :/ { done_entry(); elist = cur; next }
      /^[ \t]*key :/      { s = $0; sub(/^[ \t]*key : */, "", s); ekey = s }
      /^[ \t]*promoted :/ { s = $0; sub(/^[ \t]*promoted : */, "", s); eprom = s }
      /^[ \t]*style :/    { s = $0; sub(/^[ \t]*style : */, "", s); estyle = s }
      END { done_entry(); print out }
    ' <<<"$block")"
    IFS='|' read -r lane prom style <<<"$found" || true
    kv "list membership" "${lane:-not in any list}"
    kv "promoted (isPromotedState)" "$prom"
    kv "style" "$style"
    kv "now_bar_enabled" "$(ash "$SERIAL" 'settings get system now_bar_enabled')"
    kv "app allowlist key" \
      "$(ash "$SERIAL" "settings get system key_now_bar_$(tr '.' '_' <<<"$PKG")")"
    [[ "$RAW" == "true" ]] && { echo; sed 's/^/    /' <<<"$block"; }
  fi

  # --- AOSP lane ----------------------------------------------------------
  hdr "AOSP Live Updates surfaces"
  kv "AOD interactor isPresent" "$(grep -oE 'isPresent=[a-z]+' "$sysui" | head -1 | cut -d= -f2)"
  kv "showPromotedNotificationsOnAOD" "$(grep -oE 'showPromotedNotificationsOnAOD=[a-z]+' "$sysui" | head -1 | cut -d= -f2)"
  # View visibility is the first flag char of the dump token: V=VISIBLE,
  # G=GONE, I=INVISIBLE. Samsung keeps this GONE even when the feature is on.
  local aodvis
  aodvis="$(grep -m1 'aod_promoted_notification_frame' "$sysui" \
            | grep -oE 'ComposeView\{[0-9a-f]+ [A-Z.]+' | awk '{print $2}' || true)"
  case "${aodvis:0:1}" in
    V) aodvis="$aodvis (VISIBLE)" ;;
    G) aodvis="$aodvis (GONE)" ;;
    I) aodvis="$aodvis (INVISIBLE)" ;;
  esac
  kv "aod_promoted_notification_frame" "$aodvis"
  kv "status-bar chip width" \
    "$(grep -oE 'ongoing_activity_chip_primary\}, w:[0-9]+' "$sysui" | head -1 | cut -d: -f2)"
  # One UI 9 leaves the primary chip view at 0 and draws in its container, so
  # read that too. Neither is per app: the chip may be another app's.
  kv "chip container width (One UI 9)" \
    "$(grep -oE 'ongoing_activity_chip_container\}, w:[0-9]+' "$sysui" | head -1 | cut -d: -f2)"
  kv "mHasPrimaryOngoingActivity" "$(grep -oE 'mHasPrimaryOngoingActivity=[a-z]+' "$sysui" | head -1 | cut -d= -f2)"

  # --- verdict ------------------------------------------------------------
  hdr "Verdict"
  if (( sdk < 36 )); then
    echo "  AOSP Live Updates need API 36; this device is $sdk, so the RON lane"
    echo "  cannot work here (hasPromotableCharacteristics() does not exist)."
    if [[ -n "$lane" ]]; then
      echo "  BUT the Samsung card lane put this app in the '$lane' list —"
      echo "  that is the interesting result on this build. Capture it."
    elif [[ -n "$samsung" ]]; then
      echo "  Samsung device, not in any Now Bar list. Try: ./debug/install.sh --card --home"
    fi
  elif [[ "$lane" == "Showing" ]]; then
    # Before the flag checks: the card lane reaches Showing without the AOSP flag.
    echo "  SHOWING in Samsung's Now Bar. This is the working state."
  elif [[ -z "$flags" ]]; then
    echo "  No notification posted. Run ./debug/install.sh --samsung --home"
  elif [[ "$flags" != *PROMOTED_ONGOING* ]]; then
    echo "  Posted, but the OS did NOT set FLAG_PROMOTED_ONGOING — check that the"
    echo "  notification is ongoing, titled, promotable-styled and NOT colorized."
  elif [[ -n "$lane" ]]; then
    echo "  In Samsung's $lane list (promoted=${prom:-?}), not Showing."
    if [[ -z "$prom" ]]; then
      echo "  This build's entry carries no promoted field, so whether the bypass took"
      echo "  cannot be read here. Compare with a run of ./debug/install.sh --samsung --home."
    elif [[ "$prom" == "true" ]]; then
      echo "  promoted=true means the bypass worked — this is a display-state issue,"
      echo "  not a capability one. Showing requires the screen ON, the device"
      echo "  unlocked, and the app backgrounded. Check all three and re-probe."
    else
      echo "  promoted=false means the bypass did NOT take. Send ONLY"
      echo "  android.ongoingActivityNoti.automation=true — any ongoingActivityNoti.style"
      echo "  >= 1 forces mIsRon=false and cancels it."
    fi
  elif [[ -n "$samsung" && " $keys " == *" android.ongoingActivityNoti.automation "* ]]; then
    echo "  Promoted by the OS and carrying the automation extra, but in no Now Bar"
    echo "  list. Check now_bar_enabled above, that the screen is on and unlocked with"
    echo "  the app backgrounded, and whether Samsung's blockedRONAppList names it."
  elif [[ -n "$samsung" ]]; then
    echo "  Promoted by the OS, but in no Now Bar list: One UI keeps a plain AOSP"
    echo "  Live Update out of the Now Bar. Re-post with ./debug/install.sh --samsung --home"
  else
    echo "  Promoted by the OS. No Samsung Now Bar on this device, so the AOSP"
    echo "  status-bar chip is the surface to look for (next to the clock)."
  fi

  rm -f "$sysui" "$notif"
}

if (( WATCH > 0 )); then
  while true; do
    clear
    probe_once
    printf '\n  (--watch %ss; ctrl-c to stop)\n' "$WATCH"
    sleep "$WATCH"
  done
else
  probe_once
fi
