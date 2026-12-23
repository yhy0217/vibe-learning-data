#!/usr/bin/env bash
# Check everything the Revyl and web preview scripts need, once, before any
# device session starts.
#
# Usage:
#   preflight-revyl.sh [--login]
#
# Exit codes:
#   0  ready (warnings on stderr are non-fatal)
#   1  missing tool or app ID (message says how to fix it)
#   3  Revyl CLI not authenticated. Interactive callers rerun with --login, which
#      runs `revyl auth login` and prints an approval URL for the user. With
#      REVYL_API_KEY set, the CLI authenticates without a login.
#
# Environment variables:
# - REVYL_API_KEY (CI / bots; interactive users may use `revyl auth login` instead)
# - SDUI_REVYL_ANDROID_APP_ID (default: Retailer Staging Android)
# - SDUI_REVYL_IOS_APP_ID (default: Retailer Staging iOS)
# - CHROME_BIN (optional headless browser override for the local web check)
# The iOS preview also needs the Faire CLI (faire) and staging admin access; see
# ios-sign-in.sh. A missing faire is only a warning here.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=revyl-env.sh
source "${SCRIPT_DIR}/revyl-env.sh"

RUN_LOGIN=false
while [[ $# -gt 0 ]]; do
  case "$1" in
  --login)
    RUN_LOGIN=true
    shift
    ;;
  *)
    echo "Unknown argument: $1" >&2
    exit 1
    ;;
  esac
done

if ! command -v python3 >/dev/null 2>&1; then
  echo "Error: python3 is required to encode payloads." >&2
  exit 1
fi

if ! command -v uv >/dev/null 2>&1; then
  echo "Error: uv is required to encode payloads. Install it: https://docs.astral.sh/uv/getting-started/installation/" >&2
  exit 1
fi

if ! command -v revyl >/dev/null 2>&1; then
  echo "Error: the Revyl CLI is not installed. Install it with:" >&2
  echo "  curl -fsSL https://revyl.com/install.sh | sh" >&2
  echo "then add ~/.revyl/bin to PATH." >&2
  exit 1
fi

if ! revyl auth status >/dev/null 2>&1; then
  if [[ ${RUN_LOGIN} == true ]]; then
    echo "Revyl login: open the URL below in any browser, sign in, and approve the code." >&2
    revyl auth login
  else
    echo "Error: the Revyl CLI is not authenticated." >&2
    echo "  Bots/CI: set REVYL_API_KEY." >&2
    echo "  Interactive: rerun with --login and approve the URL it prints." >&2
    exit 3
  fi
fi
echo "ok revyl authenticated" >&2

for platform in android ios; do
  app_id="$(revyl_app_id "${platform}")"
  if [[ -z ${app_id} ]]; then
    echo "Error: no Revyl app ID for ${platform}. Set $(revyl_app_id_var "${platform}")." >&2
    exit 1
  fi
  echo "ok ${platform} app ${app_id}" >&2
done

if ! command -v faire >/dev/null 2>&1; then
  echo "warn: the Faire CLI (faire) is not installed; the iOS preview needs it to sign in and will exit 6. Android and web still work." >&2
fi

if CHROME="$(find_headless_chrome)"; then
  echo "ok local web check browser ${CHROME}" >&2
else
  echo "warn: no headless Chrome found; skip the local web render check (set CHROME_BIN to enable)." >&2
fi

echo "ready"
