#!/usr/bin/env bash
set -euo pipefail

# Claude PermissionRequest (Bash): hook JSON in → extract command → validate-shell →
# emit hookSpecificOutput allow when validate-shell exits 0.

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
INPUT=$(cat)
COMMAND=$(echo "${INPUT}" | jq -r '.tool_input.command // empty')

set +e
printf '%s' "${COMMAND}" | "${SCRIPT_DIR}/validate-shell.sh"
status=$?
set -e
if [[ ${status} -eq 0 ]]; then
	printf '%s\n' '{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"allow"}}}'
fi
exit 0
