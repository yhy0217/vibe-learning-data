#!/usr/bin/env bash
# Sign the Retailer Staging iOS app on a Revyl session in as a seeded staging
# retailer. The iOS app ignores faire-sdui:// links until someone is signed in.
#
# Usage:
#   ios-sign-in.sh <session-id>
#
# Seeds one staging retailer per machine (cached in SDUI_REVYL_IOS_RETAILER_CACHE,
# token only), mints a single-use login link for it with the Faire CLI admin
# session, and opens that link on the device.
#
# Exit codes: 0 signed in, 1 usage error, 6 sign-in unavailable (message says why).
#
# Environment variables:
# - E2E_ADMIN_EMAIL / E2E_ADMIN_PASSWORD (Cloud agents have them; otherwise run
#   `faire auth --env new_staging` in this shell first)
# - SDUI_REVYL_IOS_RETAILER_CACHE (default ${TMPDIR:-/tmp}/sdui-revyl-ios-retailer-token.txt)
# - SDUI_REVYL_IOS_LOGIN_SCHEME (default com.faire.retailer.staging)

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=revyl-env.sh
source "${SCRIPT_DIR}/revyl-env.sh"

if [[ $# -ne 1 ]]; then
  echo "Usage: $(basename "$0") <session-id>" >&2
  exit 1
fi
SESSION_ID="$1"

ENV_NAME="new_staging"
LOGIN_SCHEME="${SDUI_REVYL_IOS_LOGIN_SCHEME:-com.faire.retailer.staging}"
CACHE_FILE="${SDUI_REVYL_IOS_RETAILER_CACHE:-${TMPDIR:-/tmp}/sdui-revyl-ios-retailer-token.txt}"
LOCK_DIR="${CACHE_FILE}.lock"

unavailable() {
  echo "Error: iOS sign-in unavailable: $1" >&2
  exit 6
}

command -v faire >/dev/null 2>&1 || unavailable "the Faire CLI (faire) is not installed."

WORK_DIR="$(mktemp -d)"
HAVE_LOCK=false
cleanup() {
  rm -rf "${WORK_DIR}"
  if [[ ${HAVE_LOCK} == true ]]; then
    rmdir "${LOCK_DIR}" 2>/dev/null || true
  fi
}
trap cleanup EXIT

faire_auth() {
  if [[ -n ${E2E_ADMIN_EMAIL-} && -n ${E2E_ADMIN_PASSWORD-} ]]; then
    faire auth --env "${ENV_NAME}" --email "${E2E_ADMIN_EMAIL}" --password "${E2E_ADMIN_PASSWORD}" --sso false \
      >"${WORK_DIR}/auth.log" 2>&1 || {
      tail -3 "${WORK_DIR}/auth.log" >&2
      unavailable "faire auth failed."
    }
  fi
}

seed_retailer() {
  local attempt
  for attempt in 1 2 3; do
    if faire create retailer "SDUI preview" --env "${ENV_NAME}" --prompt false \
      -o "${WORK_DIR}/retailer-token.txt" >"${WORK_DIR}/create.log" 2>&1 && [[ -s ${WORK_DIR}/retailer-token.txt ]]; then
      tail -1 "${WORK_DIR}/retailer-token.txt" | cut -d, -f1 >"${CACHE_FILE}"
      return 0
    fi
    grep -q "Can't access from this IP" "${WORK_DIR}/create.log" || break
    echo "staging allowlist not live yet (attempt ${attempt}); waiting 90s" >&2
    sleep 90
  done
  tail -3 "${WORK_DIR}/create.log" >&2
  unavailable "could not seed a staging retailer."
}

faire_auth

if [[ ! -s ${CACHE_FILE} ]]; then
  waited=0
  while true; do
    if mkdir "${LOCK_DIR}" 2>/dev/null; then
      HAVE_LOCK=true
      break
    fi
    if [[ -s ${CACHE_FILE} ]]; then
      break
    fi
    # A run killed mid-seed leaves its lock behind; locks older than 10 minutes are stale.
    # Rename it aside first so only one waiter removes it, and put it back if it turns out
    # to be a fresh lock another waiter just took.
    if [[ -n "$(find "${LOCK_DIR}" -maxdepth 0 -mmin +10 2>/dev/null)" ]]; then
      stale_dir="${LOCK_DIR}.stale.$$"
      if mv "${LOCK_DIR}" "${stale_dir}" 2>/dev/null; then
        if [[ -n "$(find "${stale_dir}" -maxdepth 0 -mmin +10 2>/dev/null)" ]]; then
          rm -rf "${stale_dir}"
        else
          mkdir "${LOCK_DIR}" 2>/dev/null || true
          rmdir "${stale_dir}" 2>/dev/null || true
        fi
        continue
      fi
    fi
    sleep 2
    waited=$((waited + 2))
    ((waited < 300)) || unavailable "timed out waiting for another run to seed the retailer; remove ${LOCK_DIR} if none is running."
  done
  if [[ ! -s ${CACHE_FILE} ]]; then
    seed_retailer
  fi
fi
RETAILER_TOKEN="$(tr -d '[:space:]' <"${CACHE_FILE}")"
[[ ${RETAILER_TOKEN} == r_* ]] || unavailable "cached retailer token in ${CACHE_FILE} is invalid; delete it."

faire api call "/api/admin/retailer/${RETAILER_TOKEN}/impersonate-dropdown-users" \
  --env "${ENV_NAME}" --out "${WORK_DIR}/users.json" >/dev/null 2>"${WORK_DIR}/users.err" || {
  tail -3 "${WORK_DIR}/users.err" >&2
  unavailable "could not list users for ${RETAILER_TOKEN}; delete ${CACHE_FILE} to reseed."
}
USER_TOKEN="$(python3 -c 'import json,sys
users = json.load(open(sys.argv[1])).get("users") or [{}]
print(users[0].get("token", ""), end="")' "${WORK_DIR}/users.json")"
[[ -n ${USER_TOKEN} ]] || unavailable "retailer ${RETAILER_TOKEN} has no users."

printf '{"user_token":"%s","duration_in_minutes":60,"channel":"IOS_RETAILER"}' "${USER_TOKEN}" >"${WORK_DIR}/req.json"
faire api call "/api/v2/users/${USER_TOKEN}/login-token" -x POST --env "${ENV_NAME}" \
  --input "${WORK_DIR}/req.json" --out "${WORK_DIR}/token.json" >/dev/null 2>"${WORK_DIR}/token.err" || {
  tail -3 "${WORK_DIR}/token.err" >&2
  unavailable "login-token call failed."
}
LOGIN_TOKEN="$(python3 -c 'import json,sys
print(json.load(open(sys.argv[1])).get("token", ""), end="")' "${WORK_DIR}/token.json")"
[[ -n ${LOGIN_TOKEN} ]] || unavailable "login-token response had no token."

revyl device navigate --session-id "${SESSION_ID}" --url "${LOGIN_SCHEME}://home?iflt=${LOGIN_TOKEN}" >/dev/null 2>&1 ||
  unavailable "could not open the login link on session ${SESSION_ID}."
echo "ok signed in as retailer ${RETAILER_TOKEN}" >&2
