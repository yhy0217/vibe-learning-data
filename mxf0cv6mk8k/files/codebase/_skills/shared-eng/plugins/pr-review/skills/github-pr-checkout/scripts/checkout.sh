#!/usr/bin/env bash
set -euo pipefail

usage() {
	echo "Usage: $0 <owner/repo> <base-branch> <base-sha> <module1> [module2] ..."
	exit 1
}

if [[ $# -lt 4 ]]; then
	usage
fi

OWNER_REPO="$1"
BASE_BRANCH="$2"
BASE_SHA="$3"
shift 3
MODULES=("$@")

REPO=$(basename "${OWNER_REPO}")

# Repo-specific always-include modules
case "${REPO}" in
backend) ALWAYS_INCLUDE=(core protos settings) ;;
*) ALWAYS_INCLUDE=() ;;
esac

# Deduplicate modules
ALL_MODULES=()
for mod in "${ALWAYS_INCLUDE[@]+"${ALWAYS_INCLUDE[@]}"}" "${MODULES[@]}"; do
	case " ${ALL_MODULES[*]-} " in
	*" ${mod} "*) ;;
	*) ALL_MODULES+=("${mod}") ;;
	esac
done

clone_sparse() {
	local owner_repo="$1"
	local dest="$2"
	echo "Cloning ${owner_repo} into ${dest}"
	mkdir -p "$(dirname "${dest}")"
	git clone --sparse --filter=blob:none --depth 1 --no-checkout "git@github.com:${owner_repo}.git" "${dest}"
	git -C "${dest}" fetch --depth 1 origin "${BASE_SHA}"
	git -C "${dest}" checkout "${BASE_SHA}"
}

# Determine checkout directory and strategy
FAIRE_DIR="${HOME}/faire"

if [[ -d ${FAIRE_DIR} ]]; then
	CHECKOUT_DIR="${FAIRE_DIR}/.faire-reviews/${REPO}"
	if [[ -d "${FAIRE_DIR}/${REPO}/.git" ]]; then
		# Worktree from existing local repo
		LOCAL_REPO="${FAIRE_DIR}/${REPO}"
		if [[ -f "${LOCAL_REPO}/.git/shallow" ]]; then
			echo "⚠️  Warning: ${LOCAL_REPO} is shallow. This can break trunk, git blame, and cause ref mismatches."
			echo "   Run 'git -C ${LOCAL_REPO} fetch --unshallow' to restore full history."
		fi
		if [[ -d ${CHECKOUT_DIR} ]]; then
			echo "Updating existing worktree at ${CHECKOUT_DIR} to ${BASE_SHA} (base: ${BASE_BRANCH})"
			git -C "${LOCAL_REPO}" fetch origin "${BASE_SHA}"
			git -C "${CHECKOUT_DIR}" sparse-checkout set "${ALL_MODULES[@]}"
			git -C "${CHECKOUT_DIR}" checkout --detach "${BASE_SHA}"
		else
			echo "Creating worktree from ${LOCAL_REPO} at ${CHECKOUT_DIR} at ${BASE_SHA} (base: ${BASE_BRANCH})"
			git -C "${LOCAL_REPO}" fetch origin "${BASE_SHA}"
			mkdir -p "$(dirname "${CHECKOUT_DIR}")"
			git -C "${LOCAL_REPO}" worktree add --detach "${CHECKOUT_DIR}" "${BASE_SHA}"
			git -C "${CHECKOUT_DIR}" sparse-checkout set "${ALL_MODULES[@]}"
		fi
	else
		# No local repo — shallow/sparse clone
		if [[ -d "${CHECKOUT_DIR}/.git" ]]; then
			echo "Updating existing checkout at ${CHECKOUT_DIR} to ${BASE_SHA} (base: ${BASE_BRANCH})"
			git -C "${CHECKOUT_DIR}" fetch --depth 1 origin "${BASE_SHA}"
			git -C "${CHECKOUT_DIR}" sparse-checkout set "${ALL_MODULES[@]}"
			git -C "${CHECKOUT_DIR}" checkout "${BASE_SHA}"
		else
			clone_sparse "${OWNER_REPO}" "${CHECKOUT_DIR}"
			git -C "${CHECKOUT_DIR}" sparse-checkout set "${ALL_MODULES[@]}"
		fi
	fi
else
	CHECKOUT_DIR=".faire-reviews/${REPO}"
	if [[ -d "${CHECKOUT_DIR}/.git" ]]; then
		echo "Updating existing checkout at ${CHECKOUT_DIR} to ${BASE_SHA} (base: ${BASE_BRANCH})"
		git -C "${CHECKOUT_DIR}" fetch --depth 1 origin "${BASE_SHA}"
		git -C "${CHECKOUT_DIR}" sparse-checkout set "${ALL_MODULES[@]}"
		git -C "${CHECKOUT_DIR}" checkout "${BASE_SHA}"
	else
		clone_sparse "${OWNER_REPO}" "${CHECKOUT_DIR}"
		git -C "${CHECKOUT_DIR}" sparse-checkout set "${ALL_MODULES[@]}"
	fi
fi

# Report
FILE_COUNT=$(find "${CHECKOUT_DIR}" -type f | wc -l | tr -d ' ')
echo ""
echo "Checkout ready:"
echo "  Path: ${CHECKOUT_DIR}"
echo "  Modules: ${ALL_MODULES[*]}"
echo "  Files: ${FILE_COUNT}"
