#!/usr/bin/env bash
set -uo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RUNNER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
SKILL_TESTING_DIR="$(cd "${RUNNER_DIR}/../.." && pwd)"

# Read canonical promptfoo version from skill-testing/.promptfoo-version
VERSION_FILE="${SKILL_TESTING_DIR}/.promptfoo-version"
if [[ -f ${VERSION_FILE} ]]; then
	PROMPTFOO_VERSION="$(tr -d '[:space:]' <"${VERSION_FILE}")"
else
	echo "Warning: ${VERSION_FILE} not found, using fallback version 0.126.0" >&2
	PROMPTFOO_VERSION="0.126.0"
fi

# Set PROMPTFOO_PYTHON from the examples uv venv
PROMPTFOO_PYTHON="$(cd "${RUNNER_DIR}/examples" && uv run which python)"
export PROMPTFOO_PYTHON

# Discover all example configs
configs=()
# shellcheck disable=SC2312
while IFS= read -r -d '' f; do
	configs+=("${f}")
done < <(find "${RUNNER_DIR}/examples" -name 'promptfooconfig.yaml' -print0 2>/dev/null)

if [[ ${#configs[@]} -eq 0 ]]; then
	echo "No example configs found in ${RUNNER_DIR}/examples/"
	exit 0
fi

echo "Found ${#configs[@]} example config(s)"
failed=()
for config in "${configs[@]}"; do
	config_dir="$(dirname "${config}")"
	echo "--- Running: ${config} ---"
	if ! (cd "${config_dir}" && npx --yes "promptfoo@${PROMPTFOO_VERSION}" eval --config promptfooconfig.yaml); then
		failed+=("${config}")
	fi
done

if [[ ${#failed[@]} -gt 0 ]]; then
	echo ""
	echo "=== ${#failed[@]} example(s) failed ==="
	for f in "${failed[@]}"; do
		echo "  FAIL: ${f}"
	done
	exit 1
fi

echo ""
echo "=== All ${#configs[@]} example(s) passed ==="
