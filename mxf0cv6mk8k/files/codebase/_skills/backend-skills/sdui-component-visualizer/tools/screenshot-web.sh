#!/usr/bin/env bash
# Capture a local headless-Chrome screenshot of a web visualizer URL from
# preview-web.sh, so the agent can check that the layout renders. The image is
# a self-check only; the web deliverable is the URL. The staging visualizer
# renders logged out, so no Faire login is needed.
#
# Usage:
#   screenshot-web.sh <web-url> [--out <file.png>]
#
# Prints the screenshot path on stdout.
# Exit codes: 1 usage or capture failure, 3 no headless Chrome (set CHROME_BIN).
#
# Environment variables:
# - CHROME_BIN (browser override)
# - SDUI_WEB_SCREENSHOT_SIZE (default 1280,900)
# - SDUI_WEB_RENDER_WAIT_MS (default 15000)

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=revyl-env.sh
source "${SCRIPT_DIR}/revyl-env.sh"

if [[ $# -lt 1 ]]; then
  echo "Usage: $(basename "$0") <web-url> [--out <file.png>]" >&2
  exit 1
fi

WEB_URL="$1"
shift
OUT_FILE=".scratchpad/sdui-preview-web.png"
while [[ $# -gt 0 ]]; do
  case "$1" in
  --out)
    OUT_FILE="$2"
    shift 2
    ;;
  *)
    echo "Unknown argument: $1" >&2
    exit 1
    ;;
  esac
done

if ! CHROME="$(find_headless_chrome)"; then
  echo "Error: no headless Chrome found. Install Chrome or set CHROME_BIN." >&2
  exit 3
fi

mkdir -p "$(dirname "${OUT_FILE}")"
rm -f "${OUT_FILE}"
PROFILE_DIR="$(mktemp -d)"
trap 'rm -rf "${PROFILE_DIR}"' EXIT

"${CHROME}" --headless=new --no-sandbox --disable-gpu --hide-scrollbars \
  --no-first-run --user-data-dir="${PROFILE_DIR}" \
  --window-size="${SDUI_WEB_SCREENSHOT_SIZE:-1280,900}" \
  --virtual-time-budget="${SDUI_WEB_RENDER_WAIT_MS:-15000}" \
  --screenshot="${OUT_FILE}" "${WEB_URL}" >/dev/null 2>&1 &
CHROME_PID=$!

for _ in $(seq 1 120); do
  if [[ -s ${OUT_FILE} ]]; then
    break
  fi
  if ! kill -0 "${CHROME_PID}" 2>/dev/null; then
    break
  fi
  sleep 1
done
kill "${CHROME_PID}" 2>/dev/null || true
wait "${CHROME_PID}" 2>/dev/null || true

if [[ ! -s ${OUT_FILE} ]]; then
  echo "Error: headless Chrome did not write ${OUT_FILE}" >&2
  exit 1
fi

echo "${OUT_FILE}"
