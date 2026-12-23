#!/usr/bin/env bash
#
# run-deterministic.sh — Deterministic, offline Builder test runner.
#
# Runs the full offline regression suite with no network, credentials, provider,
# or model:
#
#   1. Per-skill script tests under skills/*/scripts/tests. Each skill's tests must
#      run in a SEPARATE pytest session because they have identically-named `tests`
#      packages whose conftest.py sys.path setup collides when collected together.
#   2. Cross-skill structural tests under tests/structure.
#
# Optional live Promptfoo enactment tests (tests/*/promptfooconfig.yaml) are NOT
# run here — they require a model and are documented separately in tests/README.md.
#
# Usage (from plugins/builder):
#   tests/run-deterministic.sh

set -uo pipefail

# Resolve plugin root (parent of this script's directory) and run from there so the
# relative test paths below match the CI working directory.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PLUGIN_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${PLUGIN_ROOT}" || exit

status=0

# 1. Per-skill script tests — one pytest session each (see note above).
for test_dir in skills/*/scripts/tests; do
	[[ -d ${test_dir} ]] || continue
	compgen -G "${test_dir}/test_*.py" >/dev/null || continue
	echo "::group::Testing ${test_dir}"
	uv run pytest "${test_dir}" -v --tb=short || status=$?
	echo "::endgroup::"
done

# 2. Cross-skill structural tests — their own session.
if [[ -d tests/structure ]]; then
	echo "::group::Testing tests/structure"
	uv run pytest tests/structure -v --tb=short || status=$?
	echo "::endgroup::"
fi

exit "${status}"
