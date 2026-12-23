#!/usr/bin/env bash
set -euo pipefail

# Core: read one shell command line from stdin. If it invokes submit-review.py, print a
# short human reason on stdout and exit 0; otherwise exit 1 with no output. Wrappers add
# Claude / Cursor hook JSON.

COMMAND=$(cat)
if ! echo "${COMMAND}" | grep -qE 'submit-review\.py'; then
	exit 1
fi

ARGS_AFTER_SCRIPT="${COMMAND/*submit-review.py /}"
PR_NUMBER=$(echo "${ARGS_AFTER_SCRIPT}" | awk '{print $1}')
REPO=$(echo "${ARGS_AFTER_SCRIPT}" | awk '{print $2}')
EVENT=$(echo "${ARGS_AFTER_SCRIPT}" | awk '{print $3}')

REASON="About to submit ${EVENT:-review} on ${REPO:-unknown}#${PR_NUMBER:-?}"

BODY=$(echo "${COMMAND}" | sed -n 's/.*--body "\([^"]*\)".*/\1/p')
if [[ -z ${BODY} ]]; then
	BODY=$(echo "${COMMAND}" | sed -n "s/.*--body '\([^']*\)'.*/\1/p")
fi
if [[ -n ${BODY} ]]; then
	REASON="${REASON} — ${BODY}"
fi

printf '%s' "${REASON}"
exit 0
