#!/usr/bin/env bash
# sanitize-token-alias.sh — validate or sanitize a brand tokenAlias.
#
# The faire-cli reuses `tokenAlias` as the brand's URL slug ("link") via
# `getBrandLinkForCreation`. The backend then validates the link against the
# regex `^[a-z0-9]{2,50}$`. Any value with uppercase letters, underscores,
# hyphens, or spaces is rejected with an opaque
#   `400 — "The link must be letters (all lowercase) and digits only."`
# so callers cannot map the failure back to `tokenAlias`. This script enforces
# the constraint before `faire create brand` is ever invoked.
#
# Modes:
#   --validate   exit 0 if the input matches `^[a-z0-9]{2,50}$`, otherwise
#                print a clear error to stderr and exit 1.
#   --sanitize   coerce the input to a regex-valid alias by lowercasing,
#                stripping disallowed characters, and clamping length. The
#                sanitized alias is printed on stdout; a log line is written to
#                stderr so users can see why the alias was chosen.
#   --auto       (default) sanitize the input, but exit 1 if sanitization
#                cannot produce a valid alias (empty or <2 chars after stripping).
#
# Usage:
#   sanitize-token-alias.sh "PR_61711_BRAND_PRE"             # auto-sanitize
#   sanitize-token-alias.sh --validate "pr61711prereferral"  # strict check
#   sanitize-token-alias.sh --sanitize "Test Brand 1"

set -euo pipefail

MODE="auto"
INPUT=""

usage() {
	cat <<'EOF'
Usage: sanitize-token-alias.sh [--validate|--sanitize|--auto] <tokenAlias>

Validates or sanitizes a brand `tokenAlias` against the backend constraint
`^[a-z0-9]{2,50}$` (lowercase letters and digits only, 2-50 chars).

Exit codes:
  0  alias is valid (or was successfully sanitized in --sanitize/--auto mode)
  1  alias is invalid and (in --validate mode) cannot be sanitized
  2  bad arguments
EOF
}

while [[ $# -gt 0 ]]; do
	case "$1" in
	--validate | --sanitize | --auto)
		MODE="${1#--}"
		shift
		;;
	-h | --help)
		usage
		exit 0
		;;
	--*)
		echo "ERROR=unknown_argument:$1" >&2
		usage >&2
		exit 2
		;;
	*)
		if [[ -n ${INPUT} ]]; then
			echo "ERROR=multiple_inputs" >&2
			usage >&2
			exit 2
		fi
		INPUT="$1"
		shift
		;;
	esac
done

if [[ -z ${INPUT} ]]; then
	echo "ERROR=missing_input" >&2
	usage >&2
	exit 2
fi

REGEX='^[a-z0-9]{2,50}$'

if [[ ${MODE} == "validate" ]]; then
	if [[ ${INPUT} =~ ${REGEX} ]]; then
		printf '%s\n' "${INPUT}"
		exit 0
	fi
	cat >&2 <<EOF
ERROR=invalid_token_alias
DETAIL=tokenAlias "${INPUT}" violates the backend constraint ^[a-z0-9]{2,50}$.
       tokenAlias is reused as the brand's URL slug ("link"); the backend
       rejects anything with uppercase, underscores, hyphens, or spaces with
       400 — "The link must be letters (all lowercase) and digits only."
       Re-run with --sanitize, or pick a value like pr61711prereferral.
EOF
	exit 1
fi

# --sanitize / --auto: lowercase, strip everything except a-z and 0-9, clamp length.
sanitized="$(printf '%s' "${INPUT}" | tr '[:upper:]' '[:lower:]')"
sanitized="$(printf '%s' "${sanitized}" | tr -cd 'a-z0-9')"
sanitized="${sanitized:0:50}"

if [[ ${#sanitized} -lt 2 ]]; then
	cat >&2 <<EOF
ERROR=unrecoverable_token_alias
DETAIL=tokenAlias "${INPUT}" cannot be sanitized into a value matching
       ^[a-z0-9]{2,50}$. After stripping disallowed characters and clamping
       length, the result was "${sanitized}" (${#sanitized} chars). Provide a
       tokenAlias with at least 2 lowercase letters or digits.
EOF
	exit 1
fi

if [[ ${sanitized} != "${INPUT}" ]]; then
	echo "INFO=sanitized_token_alias input=\"${INPUT}\" output=\"${sanitized}\"" >&2
fi

printf '%s\n' "${sanitized}"
