#!/usr/bin/env bash
# Run ON a Namespace macOS Devbox (upload, then exec). Builds one app's
# Prerelease for the simulator and zips the .app. Prints one JSON line with
# the zip path on the box. It does not upload: never run aws on the Mac.
#
# Usage:  sim-build-prerelease.sh <retailer|brand>
# Output: /tmp/agentic-testing/<app>.app.zip
set -euo pipefail

log() { echo "sim-build: $*" >&2; }

APP="${1-}"
case "${APP}" in
retailer) APP_NAME="Retailer" ;;
brand) APP_NAME="Brand" ;;
*)
	log "usage: sim-build-prerelease.sh <retailer|brand> (got '${APP}')"
	exit 2
	;;
esac
VARIANT="${APP_NAME}_Prerelease"
PACKAGE="Apps/${APP_NAME}"

ROOT="/Users/runner/workspaces/ios"
[[ -d ${ROOT} ]] || {
	echo "sim-build: missing blueprint checkout at ${ROOT}" >&2
	exit 1
}
cd "${ROOT}"

OUT_DIR="/tmp/agentic-testing"
APP_ZIP="${OUT_DIR}/${APP}.app.zip"
mkdir -p "${OUT_DIR}"
rm -f "${APP_ZIP}"

# In the iOS checkout on the box (cwd), not next to this script.
# shellcheck source=/dev/null
source .agents/skills/namespace-macos-devbox/scripts/macos-bazel-env.sh

# shellcheck source=/dev/null
source .env.simulator
DEVICE="${SIM_DEVICE:-${DEFAULT_SIM_DEVICE}}"
RUNTIME="${SIM_RUNTIME:-${DEFAULT_SIM_RUNTIME}}"
if ! xcrun simctl list runtimes | grep -q "iOS ${RUNTIME}"; then
	RUNTIME="$(xcrun simctl list runtimes | awk '/iOS [0-9]/ {gsub(/[()]/,"",$NF); print $2; exit}')"
	log "configured runtime missing; using ${RUNTIME}"
fi
if ! xcrun simctl list devicetypes | grep -q "${DEVICE}"; then
	DEVICE="$(xcrun simctl list devicetypes | awk -F'[()]' '/iPhone/ {print $1; exit}' | sed 's/[[:space:]]*$//')"
	log "configured device missing; using ${DEVICE}"
fi

TARGET="//${PACKAGE}:${VARIANT}"
log "building ${TARGET} for the simulator"
bazelisk build --compilation_mode=fastbuild --curses=no "${TARGET}" \
	--ios_simulator_device="${DEVICE}" \
	--ios_simulator_version="${RUNTIME}" &
bazel_pid=$!
while kill -0 "${bazel_pid}" 2>/dev/null; do
	sleep 30
	if kill -0 "${bazel_pid}" 2>/dev/null; then
		log "bazel still running (pid ${bazel_pid})"
	fi
done
wait "${bazel_pid}"

APP_BUNDLE="bazel-bin/${PACKAGE}/${VARIANT}_archive-root/Payload/${APP_NAME}.app"
if [[ ! -d ${APP_BUNDLE} ]]; then
	APP_BUNDLE="$(find "bazel-bin/${PACKAGE}" -maxdepth 3 -type d -name "${APP_NAME}.app" -path "*${VARIANT}*" | sort | head -n 1)"
fi
[[ -n ${APP_BUNDLE} && -d ${APP_BUNDLE} ]] || {
	log "no Prerelease ${APP_NAME}.app under bazel-bin/${PACKAGE}"
	find "bazel-bin/${PACKAGE}" -name '*.app' | head >&2 || true
	exit 1
}

ditto -c -k --sequesterRsrc --keepParent "${APP_BUNDLE}" "${APP_ZIP}"
[[ -s ${APP_ZIP} ]] || {
	log "zip missing or empty at ${APP_ZIP}"
	exit 1
}
ZIP_SIZE="$(du -h "${APP_ZIP}" | awk '{print $1}')"
log "zipped ${ZIP_SIZE}"

SHA="$(git rev-parse HEAD 2>/dev/null || echo nosha)"
printf '{"zip":"%s","app":"%s","variant":"%s","sha":"%s"}\n' \
	"${APP_ZIP}" "${APP}" "${VARIANT}" "${SHA}"
