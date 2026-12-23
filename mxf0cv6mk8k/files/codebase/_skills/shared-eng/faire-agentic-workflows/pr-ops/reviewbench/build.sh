#!/usr/bin/env bash
#
# Builds the Faire Review ReviewBench image from this shared-eng checkout,
# including uncommitted changes, so a tuning run reviews with the working tree.
#
#   build.sh [image]          default image: faire-review-reviewbench:dev
#
# FAIRE_AGENT_DIR  faire-agent release folder (binary plus _internal).
#                  Default: the folder of `faire-agent` on PATH.
set -euo pipefail

image="${1:-faire-review-reviewbench:dev}"
here="$(cd "$(dirname "$0")" && pwd)"
root="$(git -C "${here}" rev-parse --show-toplevel)"
faire_agent_dir="${FAIRE_AGENT_DIR-}"
if [[ -z ${faire_agent_dir} ]]; then
	faire_agent_bin="$(command -v faire-agent || true)"
	faire_agent_bin="$(readlink -f "${faire_agent_bin:-/dev/null}")"
	faire_agent_dir="$(dirname "${faire_agent_bin}")"
fi
[[ -x "${faire_agent_dir}/faire-agent" ]] || {
	echo "no faire-agent in ${faire_agent_dir}; set FAIRE_AGENT_DIR" >&2
	exit 1
}

ctx="$(mktemp -d)"
trap 'rm -rf "$ctx"' EXIT
mkdir -p "${ctx}/shared-eng"
# -h copies the targets of skill symlinks into plugins/.
git -C "${root}" ls-files -z -co --exclude-standard -- faire-agentic-workflows/pr-ops skills |
	tar -C "${root}" --null -T - -h -cf - | tar -C "${ctx}/shared-eng" -xf -
cp -a "${faire_agent_dir}" "${ctx}/faire-agent"

faire_agent_version="$("${faire_agent_dir}/faire-agent" --version)"
shared_eng_sha="$(git -C "${root}" rev-parse --short HEAD)"
if ! git -C "${root}" diff --quiet HEAD -- faire-agentic-workflows/pr-ops skills; then
	shared_eng_sha="${shared_eng_sha}+changes"
fi
echo "${faire_agent_version}, shared-eng ${shared_eng_sha}" >&2
docker build --platform linux/amd64 -t "${image}" -f "${here}/Dockerfile" "${ctx}"
