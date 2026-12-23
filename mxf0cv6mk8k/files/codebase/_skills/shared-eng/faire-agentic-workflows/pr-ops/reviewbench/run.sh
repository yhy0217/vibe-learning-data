#!/usr/bin/env bash
#
# Runs the Faire Review image on ReviewBench pull requests on this machine,
# with the benchmark's network rule: the reviewer reaches only its model API
# (RB_EGRESS_ALLOW). It runs ReviewBench's scripts/try-agent.sh once per pull
# request, several at once.
#
#   run.sh <run-dir> [--set test|full] [--pr <index>] [--workers <n>] [--image <image>]
#
# REVIEWBENCH_DIR    ReviewBench checkout (github.com/review-bench/ReviewBench).
# ANTHROPIC_API_KEY  Reviewer credential.
# CURSOR_API_KEY     Reviewer credential for profiles that run on Cursor
#                    (client_type: cursor). Passed on when set.
# RB_EGRESS_ALLOW    Comma-separated hosts the reviewer may reach.
#                    Default: api.anthropic.com.
#
# In <run-dir>:
#   findings/<pr key>.json            input for `npm run judge`
#   logs/<index>.log                  try-agent, adapter and faire-agent output
#   work/<index>/out/<key>/run.json   duration, cost and finding counts
#   work/<index>/failed-<n>/          out/ of each failed attempt, kept so
#                                     that its cost is counted
#   egress.log                        every outbound request; a refused one
#                                     is a reviewer that tried to leave
# Run it again with the same <run-dir> to retry only the pull requests that failed.
set -euo pipefail

usage() {
	sed -n '8p' "$0" | sed 's/^# \{0,1\}/usage: /' >&2
	exit 2
}
[[ $# -ge 1 ]] || usage
run_dir="$1"
shift
set_name="test"
only=""
workers=4
image=faire-review-reviewbench:dev
while [[ $# -gt 0 ]]; do
	case "$1" in
	--set)
		[[ $# -ge 2 ]] || usage
		set_name="$2"
		shift 2
		;;
	--pr)
		[[ $# -ge 2 ]] || usage
		only="$2"
		shift 2
		;;
	--workers)
		[[ $# -ge 2 ]] || usage
		workers="$2"
		shift 2
		;;
	--image)
		[[ $# -ge 2 ]] || usage
		image="$2"
		shift 2
		;;
	*) usage ;;
	esac
done
: "${REVIEWBENCH_DIR:?set REVIEWBENCH_DIR to a ReviewBench checkout}"
: "${ANTHROPIC_API_KEY:?set ANTHROPIC_API_KEY for the reviewer}"
case "${set_name}" in
test) manifest="${REVIEWBENCH_DIR}/corpus/test/test.json" ;;
full) manifest="${REVIEWBENCH_DIR}/corpus/manifest.json" ;;
*) usage ;;
esac

here="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "${run_dir}/logs" "${run_dir}/work" "${run_dir}/bin"
run_dir="$(cd "${run_dir}" && pwd)"
net="rb-egress-$$"
proxy="rb-egress-proxy-$$"
real_docker="$(command -v docker)"

cleanup() {
	"${real_docker}" logs "${proxy}" >>"${run_dir}/egress.log" 2>/dev/null || true
	"${real_docker}" rm -f "${proxy}" >/dev/null 2>&1 || true
	"${real_docker}" network rm "${net}" >/dev/null 2>&1 || true
}
trap cleanup EXIT

# The reviewer joins only the internal network; the proxy also joins the
# default bridge, so it is the reviewer's only route out.
allow="${RB_EGRESS_ALLOW:-api.anthropic.com}"
"${real_docker}" network create --internal "${net}" >/dev/null
"${real_docker}" run -d --name "${proxy}" --network "${net}" --entrypoint python3 \
	-e RB_EGRESS_ALLOW="${allow}" \
	-v "${here}/egress_proxy.py:/opt/egress_proxy.py:ro" "${image}" /opt/egress_proxy.py >/dev/null
"${real_docker}" network connect bridge "${proxy}"
proxy_ip="$("${real_docker}" inspect -f "{{(index .NetworkSettings.Networks \"${net}\").IPAddress}}" "${proxy}")"

# try-agent.sh calls `docker` itself. docker-shim.sh completes each checkout
# and puts the reviewer on the internal network, behind the proxy.
cat >"${run_dir}/bin/docker" <<EOF
#!/bin/sh
exec env RB_REAL_DOCKER="${real_docker}" RB_NETWORK="${net}" RB_PROXY_URL="http://${proxy}:3128" \\
  RB_PROXY_IP="${proxy_ip}" RB_EGRESS_ALLOW="${allow}" "${here}/docker-shim.sh" "\$@"
EOF
chmod +x "${run_dir}/bin/docker"

run_one() {
	local i="$1" work="${run_dir}/work/$1"
	[[ -f "${work}/passed" ]] && return 0
	if [[ -d "${work}/out" ]]; then
		local n=1
		while [[ -e "${work}/failed-${n}" ]]; do n=$((n + 1)); done
		mv "${work}/out" "${work}/failed-${n}"
	fi
	if (cd "${run_dir}" && PATH="${run_dir}/bin:${PATH}" TRY_AGENT_WORK="${work}" \
		"${REVIEWBENCH_DIR}/scripts/try-agent.sh" "${image}" --set "${set_name}" --pr "${i}" -e ANTHROPIC_API_KEY -e CURSOR_API_KEY) \
		>"${run_dir}/logs/${i}.log" 2>&1; then
		touch "${work}/passed"
		echo "[${i}] ok" >&2
	else
		echo "[${i}] FAIL, see logs/${i}.log" >&2
	fi
	# Keep out/ (findings, run.json); the checkout is the bulk of the disk use.
	rm -rf "${work}/repos"
}
export -f run_one
export run_dir image set_name real_docker REVIEWBENCH_DIR

if [[ -n ${only} ]]; then
	indices="${only}"
else
	count="$(jq length "${manifest}")"
	indices="$(seq 0 $((count - 1)))"
fi
echo "${indices}" | xargs -P "${workers}" -I{} bash -c 'run_one {}'

# run.json files of the attempt folders named $1 (out, or failed-*), as one
# JSON array. The array is empty, not an error, when no attempt wrote one.
runs() {
	find "${run_dir}/work" -path "${run_dir}/work/*/$1/*" -name run.json -exec cat {} + | jq -s .
}
cost() {
	jq '[.[].cost_usd // 0] | add // 0 | . * 100 | round / 100'
}
total=$(echo "${indices}" | wc -w)
passed=$(for i in ${indices}; do if [[ -f "${run_dir}/work/${i}/passed" ]]; then echo "${i}"; fi; done | wc -l)
failed=$(find "${run_dir}/work" -mindepth 2 -maxdepth 2 -name 'failed-*' | wc -l)
"${real_docker}" logs "${proxy}" 2>/dev/null | jq -r 'select(.allowed == false) | .host' | sort | uniq -c | sed 's/^/refused: /' >&2 || true
last_cost="$(runs out | cost)"
echo "passed ${passed} of ${total}; reviewer cost \$${last_cost} (last attempt of each pull request); findings in ${run_dir}/findings" >&2
if [[ ${failed} -gt 0 ]]; then
	failed_runs="$(runs 'failed-*')"
	failed_cost="$(cost <<<"${failed_runs}")"
	priced="$(jq '[.[] | select(.cost_usd != null)] | length' <<<"${failed_runs}")"
	echo "failed attempts: ${failed}, reviewer cost at least \$${failed_cost} ($((failed - priced)) with no cost recorded)" >&2
fi
[[ ${passed} -eq ${total} ]]
