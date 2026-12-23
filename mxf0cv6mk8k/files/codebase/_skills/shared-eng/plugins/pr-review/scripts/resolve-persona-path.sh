#!/usr/bin/env bash
set -euo pipefail

# Resolves the location of the reviewer-persona file used by the pr-review plugin.
#
# Candidate paths (priority order):
#   1. ~/.claude/pr-review-persona.md
#   2. ~/.cursor/pr-review-persona.md
#   3. ~/faire/.faire-reviews/pr-review-persona.md
#   4. ./.faire-reviews/pr-review-persona.md  (workspace fallback)
#
# Modes:
#   --read   Print the first candidate whose file exists. Exit 1 if none exist.
#   --write  Print the first candidate whose parent directory already exists.
#            Exit 1 if no parent exists.
#   --list   Print all candidates, one per line (for surfacing alternates to the user).

MODE="${1:---read}"

CANDIDATES=(
	"${HOME}/.claude/pr-review-persona.md"
	"${HOME}/.cursor/pr-review-persona.md"
	"${HOME}/faire/.faire-reviews/pr-review-persona.md"
	"./.faire-reviews/pr-review-persona.md"
)

case "${MODE}" in
--read)
	for p in "${CANDIDATES[@]}"; do
		if [[ -f ${p} ]]; then
			echo "${p}"
			exit 0
		fi
	done
	exit 1
	;;
--write)
	for p in "${CANDIDATES[@]}"; do
		parent="$(dirname "${p}")"
		if [[ -d ${parent} ]]; then
			echo "${p}"
			exit 0
		fi
	done
	exit 1
	;;
--list)
	printf '%s\n' "${CANDIDATES[@]}"
	;;
*)
	echo "Usage: $0 [--read|--write|--list]" >&2
	exit 2
	;;
esac
