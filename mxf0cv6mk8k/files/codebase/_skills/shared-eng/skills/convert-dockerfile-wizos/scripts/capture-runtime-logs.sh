#!/usr/bin/env bash
# Capture container startup logs for WizOS conversion Tier B verification.
# See ../references/local-build-verification.md section 9.5.

set -euo pipefail

usage() {
	cat <<'EOF'
Usage: capture-runtime-logs.sh --image <tag> --output <file> [options]

Run a Docker image with its default ENTRYPOINT/CMD, wait, capture logs, and
append deterministic metadata lines for comparison between source and converted
images.

Options:
  --image <tag>           Required. Docker image to run.
  --output <file>         Required. Write container logs and metadata here.
  --smoke-seconds <n>     Seconds to wait before capturing logs (default: 20).
  --port <n>              Publish container TCP port <n> on 127.0.0.1 (random host port).
  --env <key=value>       Docker -e flag; repeatable. Use the same flags for
                          source and converted images when comparing logs.
  -h, --help              Show this help.

Stdout/stderr:
  Prints `wizos-smoke-docker-run: …` before capture — a foreground
  `docker run --rm -it` command for manual reproduction (logs on the terminal;
  container removed on exit). The script itself runs detached internally.

Metadata footer (appended to --output):
  wizos-smoke-docker-run=...   (foreground --rm -it repro command)
  wizos-smoke-docker-logs=...  (internal capture: docker logs <cid> after sleep)
  wizos-smoke-image=...
  wizos-smoke-running=true|false
  wizos-smoke-exit=<code>
  wizos-smoke-seconds=<n>
  wizos-smoke-container-port=<n>   (when --port is set)
  wizos-smoke-host-port=<n>        (when --port was set and mapping succeeded)
EOF
}

format_shell_cmd() {
	local quoted=()
	local arg
	for arg in "$@"; do
		quoted+=("$(printf '%q' "${arg}")")
	done
	local IFS=' '
	echo "${quoted[*]}"
}

IMAGE=""
OUTPUT=""
SMOKE_SECONDS=20
PORT=""
ENV_ARGS=()

while [[ $# -gt 0 ]]; do
	case "$1" in
	--image)
		IMAGE="${2-}"
		shift 2
		;;
	--output)
		OUTPUT="${2-}"
		shift 2
		;;
	--smoke-seconds)
		SMOKE_SECONDS="${2-}"
		shift 2
		;;
	--port)
		PORT="${2-}"
		shift 2
		;;
	--env)
		ENV_ARGS+=(-e "${2-}")
		shift 2
		;;
	-h | --help)
		usage
		exit 0
		;;
	*)
		echo "error: unknown option: $1" >&2
		usage >&2
		exit 2
		;;
	esac
done

if [[ -z ${IMAGE} || -z ${OUTPUT} ]]; then
	echo "error: --image and --output are required" >&2
	usage >&2
	exit 2
fi

if ! [[ ${SMOKE_SECONDS} =~ ^[0-9]+$ ]] || [[ ${SMOKE_SECONDS} -lt 1 ]]; then
	echo "error: --smoke-seconds must be a positive integer" >&2
	exit 2
fi

if [[ -n ${PORT} ]] && ! [[ ${PORT} =~ ^[0-9]+$ ]]; then
	echo "error: --port must be a positive integer" >&2
	exit 2
fi

output_dir="$(dirname "${OUTPUT}")"
if [[ ${output_dir} != "." && ${output_dir} != "${OUTPUT}" ]]; then
	mkdir -p "${output_dir}"
fi

RUN_ARGS=("${ENV_ARGS[@]}")
if [[ -n ${PORT} ]]; then
	RUN_ARGS+=(-p "127.0.0.1::${PORT}")
fi

DOCKER_RUN_REPRO_CMD="$(format_shell_cmd docker run --rm -it "${RUN_ARGS[@]}" "${IMAGE}")"
echo "wizos-smoke-docker-run: ${DOCKER_RUN_REPRO_CMD}" >&2

cid=""
cleanup() {
	if [[ -n ${cid} ]]; then
		docker rm -f "${cid}" >/dev/null 2>&1 || true
		cid=""
	fi
}
trap cleanup EXIT

cid="$(docker run -d "${RUN_ARGS[@]}" "${IMAGE}")"

DOCKER_LOGS_CMD="$(format_shell_cmd docker logs "${cid}")"

sleep "${SMOKE_SECONDS}"

docker logs "${cid}" >"${OUTPUT}" 2>&1 || true

running="$(docker inspect -f '{{.State.Running}}' "${cid}")"
exit_code="$(docker inspect -f '{{.State.ExitCode}}' "${cid}")"

host_port=""
if [[ -n ${PORT} ]]; then
	mapped="$(docker port "${cid}" "${PORT}/tcp" 2>/dev/null || true)"
	if [[ -n ${mapped} ]]; then
		host_port="${mapped##*:}"
	fi
fi

{
	echo "wizos-smoke-docker-run=${DOCKER_RUN_REPRO_CMD}"
	echo "wizos-smoke-docker-logs=${DOCKER_LOGS_CMD}"
	echo "wizos-smoke-image=${IMAGE}"
	echo "wizos-smoke-running=${running}"
	echo "wizos-smoke-exit=${exit_code}"
	echo "wizos-smoke-seconds=${SMOKE_SECONDS}"
	if [[ -n ${PORT} ]]; then
		echo "wizos-smoke-container-port=${PORT}"
		echo "wizos-smoke-host-port=${host_port}"
	fi
} >>"${OUTPUT}"
