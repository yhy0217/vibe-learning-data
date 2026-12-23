#!/usr/bin/env bash
set -euo pipefail

MODE="auto"
SLUG="request"
REPO_ROOT=""
CAPABILITIES_DIR="/tmp/faire-cli"
SKIP_S3="false"
AUTH_MODE="auto"
CAPABILITIES_STATUS="skipped"
CLONE_IF_MISSING="true"
CLONE_URL="${DATA_SEEDER_CLONE_URL:-git@github.com:Faire/data-seeder.git}"
REQUESTED_DATA_SEEDER_REPO_ROOT="${DATA_SEEDER_REPO_ROOT-}"
DATA_SEEDER_CLONED="false"

usage() {
	cat <<'EOF'
Usage: setup-data-seeder-workspace.sh [options]

Options:
  --mode local|persistent|auto   local writes under ./tmp/data-seeder; persistent requires data-seeder checkout
  --slug <name>                  request slug for the generated working directory
  --repo-root <path>             known data-seeder checkout root
  --clone-url <url>              clone URL for data-seeder when persistent checkout is missing
  --no-clone                     do not clone data-seeder automatically in persistent mode
  --capabilities-dir <path>      S3 capabilities cache directory (default: /tmp/faire-cli)
  --skip-s3                      do not fetch S3 capabilities
  --auth-mode local|cloud|auto   local uses Faire SSO; cloud uses E2E admin secrets
  -h, --help                     show this help

Outputs shell-style KEY=VALUE lines that agents can reuse.
EOF
}

while [[ $# -gt 0 ]]; do
	case "$1" in
	--mode)
		MODE="${2-}"
		shift 2
		;;
	--slug)
		SLUG="${2-}"
		shift 2
		;;
	--repo-root)
		REPO_ROOT="${2-}"
		shift 2
		;;
	--clone-url)
		CLONE_URL="${2-}"
		shift 2
		;;
	--no-clone)
		CLONE_IF_MISSING="false"
		shift
		;;
	--capabilities-dir)
		CAPABILITIES_DIR="${2-}"
		shift 2
		;;
	--skip-s3)
		SKIP_S3="true"
		shift
		;;
	--auth-mode)
		AUTH_MODE="${2-}"
		shift 2
		;;
	-h | --help)
		usage
		exit 0
		;;
	*)
		echo "ERROR=unknown_argument:$1" >&2
		usage >&2
		exit 2
		;;
	esac
done

case "${MODE}" in
auto | local | persistent) ;;
*)
	echo "ERROR=invalid_mode:${MODE}" >&2
	exit 2
	;;
esac

case "${AUTH_MODE}" in
auto | local | cloud) ;;
*)
	echo "ERROR=invalid_auth_mode:${AUTH_MODE}" >&2
	exit 2
	;;
esac

if [[ ${AUTH_MODE} == "auto" ]]; then
	if [[ ${CI-} == "true" || -n ${E2E_ADMIN_PASSWORD-} || -n ${E2E_ADMIN_USER_TOKEN-} ]]; then
		AUTH_MODE="cloud"
	else
		AUTH_MODE="local"
	fi
fi

SLUG="$(printf '%s\n' "${SLUG:-request}" | tr '[:upper:]' '[:lower:]' | tr -cs 'a-z0-9._-' '-' | sed 's/^-//; s/-$//')"
SLUG="${SLUG:-request}"

is_data_seeder_repo() {
	local candidate="$1"

	if [[ ! -d ${candidate} ]]; then
		return 1
	fi

	[[ -d "${candidate}/data/common" ]] || [[ -d "${candidate}/data/prerelease" ]] || [[ -d "${candidate}/data/sandbox" ]]
}

current_repo_root() {
	if git rev-parse --show-toplevel >/dev/null 2>&1; then
		git rev-parse --show-toplevel
	else
		pwd
	fi
}

data_seeder_clone_target() {
	local current_root
	current_root="$(current_repo_root)"
	printf '%s/data-seeder\n' "$(dirname "${current_root}")"
}

find_data_seeder_repo() {
	local candidates=()
	local current_root
	current_root="$(current_repo_root)"

	if [[ -n ${REPO_ROOT} ]]; then
		candidates+=("${REPO_ROOT}")
	fi

	if [[ -n ${REQUESTED_DATA_SEEDER_REPO_ROOT} ]]; then
		candidates+=("${REQUESTED_DATA_SEEDER_REPO_ROOT}")
	fi

	candidates+=("${PWD}" "${current_root}" "$(dirname "${current_root}")/data-seeder" "../data-seeder")

	for candidate in "${candidates[@]}"; do
		is_data_seeder_repo "${candidate}"
		local is_repo=$?
		if [[ ${is_repo} -eq 0 ]]; then
			cd "${candidate}"
			pwd
			return 0
		fi
	done

	return 1
}

clone_data_seeder_repo() {
	local target="$1"

	if [[ -e ${target} ]]; then
		echo "ERROR=invalid_data_seeder_clone_target" >&2
		echo "DETAIL=${target} already exists but is not a valid data-seeder checkout." >&2
		return 1
	fi

	echo "INFO=cloning_data_seeder:${target}" >&2
	if git clone "${CLONE_URL}" "${target}"; then
		DATA_SEEDER_CLONED="true"
		return 0
	fi

	if [[ ${CLONE_URL} == "git@github.com:Faire/data-seeder.git" ]]; then
		echo "WARN=data_seeder_ssh_clone_failed_retrying_https" >&2
		if git clone "https://github.com/Faire/data-seeder.git" "${target}"; then
			DATA_SEEDER_CLONED="true"
			return 0
		fi
	fi

	return 1
}

DATA_SEEDER_REPO_ROOT=""
set +e
DATA_SEEDER_REPO_ROOT="$(find_data_seeder_repo)"
find_repo_status=$?
set -e
if [[ ${find_repo_status} -ne 0 ]]; then
	DATA_SEEDER_REPO_ROOT=""
fi

if [[ ${MODE} == "auto" ]]; then
	MODE="local"
fi

if [[ ${MODE} == "persistent" && -z ${DATA_SEEDER_REPO_ROOT} && ${CLONE_IF_MISSING} == "true" ]]; then
	clone_target="$(data_seeder_clone_target)"
	set +e
	clone_data_seeder_repo "${clone_target}"
	clone_status=$?
	set -e
	if [[ ${clone_status} -eq 0 ]]; then
		set +e
		DATA_SEEDER_REPO_ROOT="$(find_data_seeder_repo)"
		find_repo_status=$?
		set -e
		if [[ ${find_repo_status} -ne 0 ]]; then
			DATA_SEEDER_REPO_ROOT=""
		fi
	fi
fi

if [[ ${MODE} == "persistent" && -z ${DATA_SEEDER_REPO_ROOT} ]]; then
	clone_target="$(data_seeder_clone_target)"
	echo "ERROR=missing_data_seeder_checkout" >&2
	echo "DETAIL=Persistent mode requires a data-seeder checkout with data/common, data/prerelease, or data/sandbox. Automatic clone target: ${clone_target}." >&2
	exit 3
fi

if [[ ${SKIP_S3} != "true" ]]; then
	mkdir -p "${CAPABILITIES_DIR}"
	if [[ ! -f "${CAPABILITIES_DIR}/faire-cli-capabilities.json" ]]; then
		if aws s3 cp s3://faire-us-east-1-tools2-data-seeder-data/faire-cli/ "${CAPABILITIES_DIR}/" --recursive --no-progress; then
			CAPABILITIES_STATUS="available"
		else
			CAPABILITIES_STATUS="missing"
			if [[ ${AUTH_MODE} == "cloud" ]]; then
				echo "WARN=capabilities_fetch_failed" >&2
				echo "DETAIL=Cloud mode does not run Faire SSO; use frontend-source or CLI-help discovery fallback." >&2
			fi
		fi
	else
		CAPABILITIES_STATUS="available"
	fi
fi

if [[ ${MODE} == "persistent" ]]; then
	DATA_SEEDER_WORK_DIR="${DATA_SEEDER_REPO_ROOT}/data"
	DATA_SEEDER_OUTPUT_ROOT="${DATA_SEEDER_REPO_ROOT}"
	DATA_SEEDER_SCRIPT_FORMAT="create_data_from_template"
else
	DATA_SEEDER_OUTPUT_ROOT="${PWD}/tmp/data-seeder"
	DATA_SEEDER_WORK_DIR="${DATA_SEEDER_OUTPUT_ROOT}/${SLUG}"
	mkdir -p "${DATA_SEEDER_WORK_DIR}"
	DATA_SEEDER_SCRIPT_FORMAT="direct_faire_create_data"
fi

if [[ ${SKIP_S3} != "true" && ! -f "${CAPABILITIES_DIR}/faire-cli-capabilities.json" && ${AUTH_MODE} != "cloud" ]]; then
	echo "ERROR=missing_capabilities_file" >&2
	echo "DETAIL=Expected ${CAPABILITIES_DIR}/faire-cli-capabilities.json after S3 sync." >&2
	exit 4
fi

if [[ ${SKIP_S3} != "true" && -f "${CAPABILITIES_DIR}/faire-cli-capabilities.json" ]]; then
	CAPABILITIES_STATUS="available"
fi

if [[ -n ${DATA_SEEDER_REPO_ROOT} ]]; then
	DATA_SEEDER_CAN_PERSIST="true"
else
	DATA_SEEDER_CAN_PERSIST="false"
fi

cat <<EOF
DATA_SEEDER_MODE=${MODE}
DATA_SEEDER_WORK_DIR=${DATA_SEEDER_WORK_DIR}
DATA_SEEDER_OUTPUT_ROOT=${DATA_SEEDER_OUTPUT_ROOT}
DATA_SEEDER_REPO_ROOT=${DATA_SEEDER_REPO_ROOT}
DATA_SEEDER_SCRIPT_FORMAT=${DATA_SEEDER_SCRIPT_FORMAT}
FAIRE_CLI_CAPABILITIES=${CAPABILITIES_DIR}/faire-cli-capabilities.json
DATA_SEEDER_AUTH_MODE=${AUTH_MODE}
DATA_SEEDER_CAPABILITIES_STATUS=${CAPABILITIES_STATUS}
DATA_SEEDER_CAN_PERSIST=${DATA_SEEDER_CAN_PERSIST}
DATA_SEEDER_CLONED=${DATA_SEEDER_CLONED}
EOF
