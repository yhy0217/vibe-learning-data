#!/usr/bin/env bash
set -euo pipefail

# Contract: stdin = one shell command line (plain text). Exit 0 if the command
# matches a rule in allowed-commands.json (allow); exit 1 otherwise. No stdout.
# Hosts (claude-permission-request.sh, cursor-before-shell.sh) map this to hook JSON.

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
CONFIG="${SCRIPT_DIR}/allowed-commands.json"

COMMAND=$(cat)
RULES=$(jq -r '.[].rule' "${CONFIG}")
while IFS= read -r rule; do
	if [[ -n ${rule} ]] && echo "${COMMAND}" | grep -qE "${rule}"; then
		exit 0
	fi
done <<<"${RULES}"

exit 1
