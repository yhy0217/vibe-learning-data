#!/usr/bin/env bash
set -euo pipefail

# Cursor sessionStart reader for the `handoff` skill.
# Consumes a `.handoff` written by the skill at the workspace root, injects its
# body into the new conversation via additional_context, and archives the file.
# Cursor runs sessionStart fire-and-forget: a non-zero exit never blocks startup.

INPUT=$(cat)

# Locate the workspace root from the hook payload; fall back to CWD.
ROOT=$(printf '%s' "${INPUT}" | jq -r '.workspace_roots[0] // empty')
if [[ -z ${ROOT} ]]; then
	ROOT="."
fi

HANDOFF="${ROOT}/.scratchpad/handoff.md"
ARCHIVE="${ROOT}/.scratchpad/handoff.last.md"

if [[ ! -f ${HANDOFF} ]]; then
	exit 0
fi

content=$(cat "${HANDOFF}")
mv "${HANDOFF}" "${ARCHIVE}"

jq -n --arg ctx "${content}" '{additional_context: $ctx}'
