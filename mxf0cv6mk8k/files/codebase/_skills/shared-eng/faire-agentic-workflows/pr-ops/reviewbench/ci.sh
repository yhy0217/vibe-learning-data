#!/usr/bin/env bash
#
# One command for a CI or local ReviewBench run: check out ReviewBench, build
# the image from this checkout, review, judge and write the report.
#
#   ci.sh <run-dir> [--set test|full] [--baseline <run-dir>] [--title <text>]
#
# Writes <run-dir>/report.md (see compare.py). Needs docker, git, jq, node,
# faire-agent on PATH (or FAIRE_AGENT_DIR), and ANTHROPIC_API_KEY.
#
# REVIEWBENCH_DIR  An existing ReviewBench checkout. Default: a clone of
#                  REVIEWBENCH_REF under <run-dir>/.reviewbench.
# REVIEWBENCH_REF  ReviewBench commit to run. Pinned, so the benchmark and the
#                  judge do not change between runs that are compared.
# WORKERS          Pull requests reviewed at once. Default: 4.
set -euo pipefail

: "${REVIEWBENCH_REF:=86b8fd643e7bbcf41d1cdddd54cc450a420075d1}"
here="$(cd "$(dirname "$0")" && pwd)"

# Arguments. Print the usage line and stop when they are wrong.
usage() {
	sed -n '6p' "$0" | sed 's/^# \{0,1\}/usage: /' >&2
	exit 2
}
[[ $# -ge 1 ]] || usage
run_dir="$1"
shift
set_name="test"
baseline=""
title="ReviewBench"
while [[ $# -gt 0 ]]; do
	[[ $# -ge 2 ]] || usage
	case "$1" in
	--set) set_name="$2" ;;
	--baseline) baseline="$2" ;;
	--title) title="$2" ;;
	*) usage ;;
	esac
	shift 2
done
mkdir -p "${run_dir}"
run_dir="$(cd "${run_dir}" && pwd)"

# ReviewBench checkout at REVIEWBENCH_REF, reused on a rerun of the same run dir.
if [[ -z ${REVIEWBENCH_DIR-} ]]; then
	REVIEWBENCH_DIR="${run_dir}/.reviewbench"
	if [[ -d "${REVIEWBENCH_DIR}/.git" ]]; then
		git -C "${REVIEWBENCH_DIR}" fetch -q origin
	else
		git clone -q https://github.com/review-bench/ReviewBench "${REVIEWBENCH_DIR}"
	fi
	git -C "${REVIEWBENCH_DIR}" checkout -q "${REVIEWBENCH_REF}"
fi
export REVIEWBENCH_DIR
(cd "${REVIEWBENCH_DIR}" && npm ci --silent)

"${here}/build.sh"
"${here}/run.sh" "${run_dir}" --set "${set_name}" --workers "${WORKERS:-4}" ||
	echo "ci.sh: some pull requests failed" >&2

# The judge resumes from its checkpoint, so the retry scores only the pull
# requests that failed, for example when a judge call timed out.
"${here}/judge.sh" "${run_dir}" || {
	echo "ci.sh: the judge failed; retrying the failed pull requests once" >&2
	"${here}/judge.sh" "${run_dir}"
}

compare_args=("${run_dir}" --title "${title}")
[[ -z ${baseline} ]] || compare_args+=(--baseline "${baseline}")
python3 "${here}/compare.py" "${compare_args[@]}" >"${run_dir}/report.md.tmp"
mv "${run_dir}/report.md.tmp" "${run_dir}/report.md"
cat "${run_dir}/report.md"
