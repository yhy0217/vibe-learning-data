#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEV_SERVER_PORT=3000
# Default to the hosted staging visualizer; allow opt-in local or custom base URL
WEB_BASE_URL="https://www.staging.faire.dev"
WEB_VISUALIZER_PATH="/sdui-visualizer"

if [[ $# -lt 1 ]]; then
  echo "Usage: $(basename "$0") <payload.json> [--encoded <base64url-gzip>] [--local] [--base-url <url>]" >&2
  echo "  --local            Use http://localhost:${DEV_SERVER_PORT}${WEB_VISUALIZER_PATH} (will check/start dev server)" >&2
  echo "  --base-url <url>   Override base URL (e.g., https://www.staging.faire.dev)" >&2
  exit 1
fi

JSON_FILE="$1"
ENCODED_GZIP=""
USE_LOCAL=false
CUSTOM_BASE_URL=""

# Parse optional args
shift
while [[ $# -gt 0 ]]; do
  case "$1" in
  --encoded)
    ENCODED_GZIP="$2"
    shift 2
    ;;
  --local)
    USE_LOCAL=true
    shift 1
    ;;
  --base-url)
    CUSTOM_BASE_URL="$2"
    shift 2
    ;;
  *)
    echo "Unknown argument: $1" >&2
    exit 1
    ;;
  esac
done

if [[ ! -f ${JSON_FILE} ]]; then
  echo "Error: File not found: ${JSON_FILE}" >&2
  exit 1
fi

# ---- Local dev server helpers (only used with --local) -----------------------
detect_frontend_dir() {
  if [[ -n ${FAIRE_FRONTEND_DIR-} && -d ${FAIRE_FRONTEND_DIR} ]]; then
    echo "${FAIRE_FRONTEND_DIR}"
    return 0
  fi

  local backend_root
  backend_root="$(cd "${SCRIPT_DIR}/../../../.." && pwd)"
  local parent
  parent="$(dirname "${backend_root}")"

  for candidate in frontend web faire-web retailer; do
    local path="${parent}/${candidate}"
    if [[ -d ${path} && -f "${path}/package.json" ]]; then
      echo "${path}"
      return 0
    fi
  done

  echo ""
  return 0
}

is_server_running() {
  curl -sf --max-time 2 "http://localhost:${DEV_SERVER_PORT}/health" >/dev/null 2>&1
}

ensure_server_running_if_local_requested() {
  # Only attempt when explicitly opting into local preview
  if [[ ${USE_LOCAL} != true ]]; then
    return 0
  fi

  if is_server_running; then
    echo "Dev server already running on port ${DEV_SERVER_PORT}." >&2
    return 0
  fi

  local frontend_dir
  frontend_dir="$(detect_frontend_dir)"
  if [[ -z ${frontend_dir} ]]; then
    echo "WARNING: Frontend repository not found for --local preview." >&2
    echo "  Set FAIRE_FRONTEND_DIR to its location, or start the dev server manually:" >&2
    echo "  cd <frontend> && bash scripts/preview-sdui.sh" >&2
    return 0
  fi

  echo "Starting retailer dev server (this may take ~30s on first run)..." >&2
  (bash "${frontend_dir}/scripts/preview-sdui.sh" >/dev/null 2>&1) &

  for _ in $(seq 1 90); do
    sleep 1
    if is_server_running; then
      echo "Dev server ready on port ${DEV_SERVER_PORT}." >&2
      return 0
    fi
  done

  echo "WARNING: Timed out waiting for dev server. Open the URL manually once it starts." >&2
}

# Encode payload only if not already provided by caller.
if [[ -z ${ENCODED_GZIP} ]]; then
  if ! command -v uv >/dev/null 2>&1; then
    echo "Error: uv is required to encode payloads. Install it: https://docs.astral.sh/uv/getting-started/installation/" >&2
    exit 1
  fi
  ENCODED_GZIP=$("${SCRIPT_DIR}/encode-payload.py" "${JSON_FILE}")
fi

# Decide target base URL
if [[ -n ${CUSTOM_BASE_URL} ]]; then
  WEB_BASE_URL="${CUSTOM_BASE_URL}"
elif [[ ${USE_LOCAL} == true ]]; then
  WEB_BASE_URL="http://localhost:${DEV_SERVER_PORT}"
else
  WEB_BASE_URL="https://www.staging.faire.dev"
fi

WEB_URL="${WEB_BASE_URL}${WEB_VISUALIZER_PATH}?payload_gzip=${ENCODED_GZIP}"

echo "${WEB_URL}"

# Non-blocking dev-server startup/check for local mode
ensure_server_running_if_local_requested >&2 &
