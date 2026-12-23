#!/usr/bin/env bash
set -euo pipefail

# Claude PreToolUse: map hook JSON → guard-submit-review core → Claude hookSpecificOutput.

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
INPUT=$(cat)
COMMAND=$(echo "${INPUT}" | jq -r '.tool_input.command // empty')

set +e
REASON=$(printf '%s' "${COMMAND}" | "${SCRIPT_DIR}/guard-submit-review.sh")
guard_status=$?
set -e
if [[ ${guard_status} -ne 0 ]]; then
	exit 0
fi

jq -n --arg r "${REASON}" '{hookSpecificOutput:{hookEventName:"PreToolUse",permissionDecision:"ask",permissionDecisionReason:$r}}'
