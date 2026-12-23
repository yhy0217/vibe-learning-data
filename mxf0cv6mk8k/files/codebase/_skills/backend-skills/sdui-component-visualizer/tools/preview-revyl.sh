#!/usr/bin/env bash
# Start a Revyl device session that opens a ViewLayout payload in the Retailer
# app's SDUI viewer, check that the viewer rendered it, capture screenshots, and
# publish them.
#
# Usage:
#   preview-revyl.sh <payload.json> --platform android|ios [--encoded <base64url-gzip>]
#                    [--out-dir <dir>] [--tag <name>] [--no-publish]
#
# Run preflight-revyl.sh once first. Output (stdout) is one JSON object:
#   {"platform","session_id","viewer_url","screenshot_path","screenshot_url",
#    "screenshot_bottom_path","screenshot_bottom_url","deep_link_file"}
# viewer_url is the live session (Revyl sign-in, ends after the idle timeout).
# screenshot_url is a public image URL that stays valid after the session ends.
# screenshot_bottom_* is the same screen scrolled down; empty when scrolling did
# not change anything below the status bar. deep_link_file exists only after a session
# started, so a non-zero exit never leaves a verifiable deep link behind.
#
# Android receives the deep link at launch. The iOS app ignores faire-sdui:// links
# until a user is signed in and drops any link longer than 2048 characters, so on
# iOS the script signs in first (ios-sign-in.sh), then sends the link when it fits
# and otherwise types the JSON into the viewer's Edit JSON editor.
#
# Exit codes: 1 usage/setup error, 2 payload too large, 4 payload hook rejected
# the payload, 5 Revyl session failed, 6 iOS sign-in unavailable, 7 the viewer did
# not render the payload. On 6 and 7 the session is stopped and nothing is printed.
#
# Environment variables:
# - SDUI_REVYL_ANDROID_APP_ID / SDUI_REVYL_IOS_APP_ID (defaults in revyl-env.sh)
# - SDUI_REVYL_BRANCH (default main; Revyl app branch whose latest build is installed.
#   Without it Revyl matches the local git branch, then falls back to a stale default.)
# - SDUI_REVYL_MAX_DEEPLINK_LENGTH (default 50000, Android deep link)
# - SDUI_REVYL_IOS_MAX_DEEPLINK_LENGTH (default 2048, longest deep link iOS accepts)
# - SDUI_REVYL_IOS_MAX_JSON_LENGTH (default 100000, longest JSON typed into the iOS editor)
# - SDUI_REVYL_IDLE_TIMEOUT_SECONDS (default 1800)
# - SDUI_REVYL_RENDER_WAIT_SECONDS (default 8; time between deep link and screenshot)
# - SDUI_REVYL_SCROLL_SWIPES (default 3; swipes before the bottom screenshot, 0 disables it)
# - SDUI_PREVIEW_PAYLOAD_HOOK (optional executable run as `<hook> <payload.json> <platform>`
#   before any session starts; non-zero exit rejects the payload)

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=revyl-env.sh
source "${SCRIPT_DIR}/revyl-env.sh"

MAX_DEEPLINK_LENGTH="${SDUI_REVYL_MAX_DEEPLINK_LENGTH:-50000}"
IOS_MAX_DEEPLINK_LENGTH="${SDUI_REVYL_IOS_MAX_DEEPLINK_LENGTH:-2048}"
IOS_MAX_JSON_LENGTH="${SDUI_REVYL_IOS_MAX_JSON_LENGTH:-100000}"
IDLE_TIMEOUT_SECONDS="${SDUI_REVYL_IDLE_TIMEOUT_SECONDS:-1800}"
RENDER_WAIT_SECONDS="${SDUI_REVYL_RENDER_WAIT_SECONDS:-8}"
SCROLL_SWIPES="${SDUI_REVYL_SCROLL_SWIPES:-3}"
APP_BRANCH="${SDUI_REVYL_BRANCH:-main}"

if [[ $# -lt 1 ]]; then
  echo "Usage: $(basename "$0") <payload.json> --platform android|ios [--encoded <base64url-gzip>] [--out-dir <dir>] [--tag <name>] [--no-publish]" >&2
  exit 1
fi

JSON_FILE="$1"
shift
PLATFORM=""
ENCODED_GZIP=""
OUT_DIR=".scratchpad"
TAG=""
PUBLISH=true
while [[ $# -gt 0 ]]; do
  case "$1" in
  --platform)
    PLATFORM="$2"
    shift 2
    ;;
  --encoded)
    ENCODED_GZIP="$2"
    shift 2
    ;;
  --out-dir)
    OUT_DIR="$2"
    shift 2
    ;;
  --tag)
    TAG="-$2"
    shift 2
    ;;
  --no-publish)
    PUBLISH=false
    shift
    ;;
  *)
    echo "Unknown argument: $1" >&2
    exit 1
    ;;
  esac
done

if [[ ${PLATFORM} != "android" && ${PLATFORM} != "ios" ]]; then
  echo "Error: --platform must be android or ios" >&2
  exit 1
fi

if [[ ! -f ${JSON_FILE} ]]; then
  echo "Error: File not found: ${JSON_FILE}" >&2
  exit 1
fi

APP_ID="$(revyl_app_id "${PLATFORM}")"
mkdir -p "${OUT_DIR}"

if [[ -n ${SDUI_PREVIEW_PAYLOAD_HOOK-} ]]; then
  if ! "${SDUI_PREVIEW_PAYLOAD_HOOK}" "${JSON_FILE}" "${PLATFORM}" >&2; then
    echo "Error: SDUI_PREVIEW_PAYLOAD_HOOK rejected ${JSON_FILE} for ${PLATFORM}." >&2
    exit 4
  fi
fi

if [[ -z ${ENCODED_GZIP} ]]; then
  ENCODED_GZIP="$("${SCRIPT_DIR}/encode-payload.py" "${JSON_FILE}")"
fi

LINK_PREFIX="faire-sdui://render?payload_gzip="
DEEP_LINK="${LINK_PREFIX}${ENCODED_GZIP}"
DEEP_LINK_FILE="${OUT_DIR}/sdui-deeplink-${PLATFORM}${TAG}.txt"
rm -f "${DEEP_LINK_FILE}"

# iOS types the JSON into the editor when the deep link is too long for the app.
IOS_USE_EDITOR=false
if [[ ${PLATFORM} == "ios" ]]; then
  if ((${#DEEP_LINK} > IOS_MAX_DEEPLINK_LENGTH)); then
    IOS_USE_EDITOR=true
  fi
elif ((${#DEEP_LINK} > MAX_DEEPLINK_LENGTH)); then
  echo "Error: deep link length (${#DEEP_LINK}) exceeds limit (${MAX_DEEPLINK_LENGTH})." >&2
  echo "Simplify the payload (fewer components/items/sections) and try again." >&2
  exit 2
fi

PAYLOAD_JSON_FILE=""
cleanup() {
  [[ -n ${PAYLOAD_JSON_FILE} ]] && rm -f "${PAYLOAD_JSON_FILE}"
  return 0
}
trap cleanup EXIT

if [[ ${IOS_USE_EDITOR} == true ]]; then
  PAYLOAD_JSON_FILE="$(mktemp)"
  python3 - "${ENCODED_GZIP}" >"${PAYLOAD_JSON_FILE}" <<'PYTHON'
import base64
import gzip
import json
import sys

encoded = sys.argv[1]
encoded += "=" * (-len(encoded) % 4)
payload = json.loads(gzip.decompress(base64.urlsafe_b64decode(encoded)))
sys.stdout.write(json.dumps(payload, separators=(",", ":")))
PYTHON
  if (($(wc -c <"${PAYLOAD_JSON_FILE}") > IOS_MAX_JSON_LENGTH)); then
    echo "Error: payload JSON ($(wc -c <"${PAYLOAD_JSON_FILE}") bytes) exceeds the iOS editor limit (${IOS_MAX_JSON_LENGTH})." >&2
    echo "Simplify the payload (fewer components/items/sections) and try again." >&2
    exit 2
  fi
fi

if [[ ${PLATFORM} == "android" ]]; then
  START_ARGS=(--app-link "${DEEP_LINK}")
else
  START_ARGS=()
fi
START_JSON="$(revyl device start --platform "${PLATFORM}" --app-id "${APP_ID}" \
  --branch "${APP_BRANCH}" ${START_ARGS[@]+"${START_ARGS[@]}"} --timeout "${IDLE_TIMEOUT_SECONDS}" --open=false --json)" || {
  echo "Error: revyl device start failed for ${PLATFORM}. Rerun preflight-revyl.sh." >&2
  exit 5
}
SESSION_ID="$(printf '%s' "${START_JSON}" | json_field session_id)"
VIEWER_URL="$(printf '%s' "${START_JSON}" | json_field viewer_url)"
if [[ -z ${SESSION_ID} || -z ${VIEWER_URL} ]]; then
  echo "Error: revyl device start returned no session_id or viewer_url: ${START_JSON}" >&2
  exit 5
fi

fail_and_stop() {
  local code="$1"
  shift
  echo "Error: $*" >&2
  revyl device stop -s "${SESSION_ID}" >/dev/null 2>&1 || true
  exit "${code}"
}

navigate() {
  revyl device navigate --session-id "${SESSION_ID}" --url "$1" >/dev/null 2>&1
}

tap_target() {
  local target="$1" x="$2" y="$3"
  revyl device tap --session-id "${SESSION_ID}" --target "${target}" >/dev/null 2>&1 ||
    revyl device tap --session-id "${SESSION_ID}" --x "${x}" --y "${y}" >/dev/null 2>&1
}

# The viewer's own "Edit JSON" button is on screen on both platforms.
viewer_open() {
  local texts
  texts="$(device_texts "${SESSION_ID}")"
  grep -qx "Edit JSON" <<<"${texts}"
}

# Android polls because a cold start can outlast the render wait.
wait_for_viewer() {
  local waited=0
  until viewer_open; do
    ((waited < 36)) || return 1
    sleep 4
    waited=$((waited + 4))
  done
}

# Prints the error text the viewer shows, or nothing.
viewer_error() {
  device_viewer_error "${SESSION_ID}" "${PLATFORM}"
}

ios_decode_failure_logged() {
  local logs
  logs="$(revyl device logs --session-id "${SESSION_ID}" --no-follow 2>/dev/null || true)"
  grep -q "Failed to decode faire-sdui payload" <<<"${logs}"
}

type_json_into_ios_editor() {
  tap_target "Edit JSON button" 324 873 || return 1
  sleep 2
  revyl device clear-text --session-id "${SESSION_ID}" --x 300 --y 500 >/dev/null 2>&1 || true
  revyl device type --session-id "${SESSION_ID}" --x 300 --y 500 --text "$(cat "${PAYLOAD_JSON_FILE}")" >/dev/null 2>&1 || return 1
  tap_target "Render button" 374 104
}

open_ios_viewer() {
  local seed_json seed_encoded
  seed_json="$(mktemp)"
  printf '%s' '{"logging_data":{"view_display_page":"DISPLAY_PAGE_TYPE_UNKNOWN","view_instance_identifier":"sdui_preview","request_id":"r"},"content":[]}' >"${seed_json}"
  seed_encoded="$("${SCRIPT_DIR}/encode-payload.py" "${seed_json}")"
  rm -f "${seed_json}"
  navigate "${LINK_PREFIX}${seed_encoded}"
}

# Returns 0 once the iOS viewer is open with the payload loaded. In editor mode a
# failed tap/type/Render, or a screen unchanged from the empty seed viewer, counts
# as a failed attempt.
deliver_ios() {
  local attempt seed_texts texts
  revyl device logs --session-id "${SESSION_ID}" --no-follow >/dev/null 2>&1 || true
  for attempt in 1 2; do
    if [[ ${IOS_USE_EDITOR} == true ]]; then
      open_ios_viewer
      sleep 5
      seed_texts="$(device_texts "${SESSION_ID}")"
      if type_json_into_ios_editor; then
        sleep "${RENDER_WAIT_SECONDS}"
        texts="$(device_texts "${SESSION_ID}")"
        if grep -qx "Edit JSON" <<<"${texts}" && [[ ${texts} != "${seed_texts}" ]]; then
          return 0
        fi
      fi
    else
      navigate "${DEEP_LINK}"
      sleep "${RENDER_WAIT_SECONDS}"
      # A link sent right after sign-in can be dropped; send it once more.
      viewer_open && return 0
    fi
    echo "warn: iOS payload not loaded after attempt ${attempt} on session ${SESSION_ID}" >&2
  done
  return 1
}

sleep "${RENDER_WAIT_SECONDS}"
if [[ ${PLATFORM} == "ios" ]]; then
  if ! "${SCRIPT_DIR}/ios-sign-in.sh" "${SESSION_ID}"; then
    fail_and_stop 6 "iOS sign-in failed; the iOS app ignores faire-sdui:// links while signed out."
  fi
  sleep 6
  if ! deliver_ios; then
    if [[ ${IOS_USE_EDITOR} == false ]] && ios_decode_failure_logged; then
      fail_and_stop 7 "the iOS app could not decode the payload on session ${SESSION_ID}."
    fi
    fail_and_stop 7 "the iOS viewer did not load the payload on session ${SESSION_ID}."
  fi
elif ! wait_for_viewer; then
  device_texts "${SESSION_ID}" | head -n 12 >&2
  fail_and_stop 7 "the Android viewer is not open on session ${SESSION_ID}."
fi

VIEWER_ERROR="$(viewer_error)"
if [[ -n ${VIEWER_ERROR} ]]; then
  fail_and_stop 7 "the ${PLATFORM} viewer reported: ${VIEWER_ERROR}"
fi
printf '%s' "${DEEP_LINK}" >"${DEEP_LINK_FILE}"

take_screenshot() {
  local out="$1" attempt
  for attempt in 1 2 3; do
    if revyl device screenshot --session-id "${SESSION_ID}" --out "${out}" >/dev/null 2>&1 && [[ -s ${out} ]]; then
      return 0
    fi
    sleep 2
  done
  return 1
}

# True when two screenshots differ below the status bar (the clock alone changes
# between captures). Keeps the bottom screenshot, with a warning, when Pillow is unavailable.
screens_differ() {
  local status=0
  uv run --quiet --with pillow python - "$1" "$2" 2>/dev/null <<'PYTHON' || status=$?
import sys

from PIL import Image, ImageChops

a, b = (Image.open(path).convert("RGB") for path in sys.argv[1:3])
if a.size != b.size:
    sys.exit(10)
box = (0, int(a.height * 0.08), a.width, a.height)
diff = ImageChops.difference(a.crop(box), b.crop(box)).convert("L").point(lambda v: 255 if v > 24 else 0)
changed = diff.histogram()[255] / (diff.width * diff.height)
sys.exit(10 if changed > 0.002 else 11)
PYTHON
  case "${status}" in
  10) return 0 ;;
  11) return 1 ;;
  *)
    echo "warn: could not compare screenshots (is uv or Pillow unavailable?); keeping the bottom screenshot." >&2
    return 0
    ;;
  esac
}

SCREENSHOT_PATH="${OUT_DIR}/sdui-preview-${PLATFORM}${TAG}-${SESSION_ID:0:8}.png"
SCREENSHOT_URL=""
SCREENSHOT_BOTTOM_PATH=""
SCREENSHOT_BOTTOM_URL=""
if take_screenshot "${SCREENSHOT_PATH}"; then
  if [[ ${PUBLISH} == true ]]; then
    SCREENSHOT_URL="$(publish_screenshot "${SCREENSHOT_PATH}" "${SESSION_ID}")" ||
      echo "warn: could not publish ${SCREENSHOT_PATH}" >&2
  fi

  if ((SCROLL_SWIPES > 0)); then
    for ((i = 0; i < SCROLL_SWIPES; i++)); do
      revyl device swipe --session-id "${SESSION_ID}" --direction up >/dev/null 2>&1 || break
    done
    sleep 2
    BOTTOM_PATH="${OUT_DIR}/sdui-preview-${PLATFORM}${TAG}-${SESSION_ID:0:8}-bottom.png"
    if take_screenshot "${BOTTOM_PATH}" && screens_differ "${SCREENSHOT_PATH}" "${BOTTOM_PATH}"; then
      SCREENSHOT_BOTTOM_PATH="${BOTTOM_PATH}"
      if [[ ${PUBLISH} == true ]]; then
        SCREENSHOT_BOTTOM_URL="$(publish_screenshot "${BOTTOM_PATH}" "${SESSION_ID}")" ||
          echo "warn: could not publish ${BOTTOM_PATH}" >&2
      fi
    else
      rm -f "${BOTTOM_PATH}"
    fi
  fi
else
  SCREENSHOT_PATH=""
  echo "warn: screenshot failed on ${PLATFORM} session ${SESSION_ID}" >&2
fi

python3 -c 'import json,sys
keys = ["platform", "session_id", "viewer_url", "screenshot_path", "screenshot_url",
        "screenshot_bottom_path", "screenshot_bottom_url", "deep_link_file"]
print(json.dumps(dict(zip(keys, sys.argv[1:]))))' \
  "${PLATFORM}" "${SESSION_ID}" "${VIEWER_URL}" "${SCREENSHOT_PATH}" "${SCREENSHOT_URL}" \
  "${SCREENSHOT_BOTTOM_PATH}" "${SCREENSHOT_BOTTOM_URL}" "${DEEP_LINK_FILE}"
