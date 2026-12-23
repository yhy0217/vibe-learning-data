#!/usr/bin/env bash
set -euo pipefail

# SessionStart reader for the `handoff` skill (Claude Code only).
# Consumes a `.handoff` written by the skill at the workspace root, injects its
# body into the fresh session via additionalContext, and archives the file.

HANDOFF=".scratchpad/handoff.md"
ARCHIVE=".scratchpad/handoff.last.md"

if [[ ! -f ${HANDOFF} ]]; then
	exit 0
fi

content=$(cat "${HANDOFF}")
mv "${HANDOFF}" "${ARCHIVE}"

jq -n \
	--arg ctx "${content}" \
	--arg msg "Handoff loaded — archived to ${ARCHIVE}" \
	'{
    hookSpecificOutput: {
      hookEventName: "SessionStart",
      additionalContext: $ctx
    },
    systemMessage: $msg
  }'
