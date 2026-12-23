#!/bin/sh
# Usage: sh ./scripts/cursor-hook.sh <script.py> [args...]
# Cursor permission hooks (subagentStart, preToolUse) block the action when
# their output is missing or invalid, so print an allow decision even when
# python3 is missing or the script fails.
dir=$(dirname "$0")
script=$1
shift
if command -v python3 >/dev/null 2>&1 && python3 "${dir}/${script}" "$@"; then
	exit 0
fi
echo '{"permission":"allow"}'
