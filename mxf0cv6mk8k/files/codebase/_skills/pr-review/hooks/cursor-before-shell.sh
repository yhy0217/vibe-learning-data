#!/usr/bin/env bash
set -euo pipefail

# Cursor beforeShellExecution: hook JSON in → submit path (ask) via guard-submit-review;
# else allowlist via validate-shell → emit Cursor permission JSON when allowed.

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
INPUT=$(cat)
COMMAND=$(echo "${INPUT}" | jq -r '.command // empty')

set +e
REASON=$(printf '%s' "${COMMAND}" | "${SCRIPT_DIR}/guard-submit-review.sh")
guard_status=$?
set -e
if [[ ${guard_status} -eq 0 ]]; then
	jq -n --arg r "${REASON}" '{permission:"ask",user_message:$r,agent_message:$r}'
	exit 0
fi

set +e
printf '%s' "${COMMAND}" | "${SCRIPT_DIR}/validate-shell.sh"
status=$?
set -e
if [[ ${status} -eq 0 ]]; then
	printf '%s\n' '{"permission":"allow"}'
fi
exit 0
