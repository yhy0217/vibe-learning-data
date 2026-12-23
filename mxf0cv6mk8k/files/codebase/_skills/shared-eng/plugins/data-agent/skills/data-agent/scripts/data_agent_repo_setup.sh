#!/usr/bin/env bash
# Sparse-clone Faire/data-agent (config/ + context/) into ~/.cache/data_agent_repo.
# Refresh from origin when the last successful sync is older than
# DATA_AGENT_REFRESH_SECS (default 86400).
#
# Assumes: bash, git 2.25+ (sparse-checkout + partial clone), write access to
# ~/.cache, and GitHub auth for the private Faire/data-agent repo (gh, HTTPS,
# or SSH). Does not need uv, Python, or a developer checkout of data-agent.

#
# Prints data_agent_sync=<cloned|refreshed|cached|stale|clone_failed> and
# appends one content-free JSONL event per run to
# ~/.ai-tracking/data-agent/sync-events.jsonl. On success it also prints
# data_agent_sha (12-char HEAD of the cache) and data_agent_session, which the
# skill copies into each query's agent_tag.

set -euo pipefail

DATA_AGENT_GH_REPO="Faire/data-agent"
CACHE="${HOME}/.cache/data_agent_repo"
REFRESH_SECS="${DATA_AGENT_REFRESH_SECS:-86400}"
SPARSE_PATHS=(config context)
SYNC_STAMP="${CACHE}/.git/data_agent_synced"
SYNC_EVENTS="${HOME}/.ai-tracking/data-agent/sync-events.jsonl"
PLUGIN_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"

export GIT_TERMINAL_PROMPT=0
export GH_PROMPT_DISABLED=1
export GIT_SSH_COMMAND="${GIT_SSH_COMMAND:-ssh -o BatchMode=yes}"

if ! command -v git >/dev/null 2>&1; then
	echo "git is required to clone ${DATA_AGENT_GH_REPO}." >&2
	exit 1
fi

file_mtime() {
	if stat -c %Y "$1" >/dev/null 2>&1; then
		stat -c %Y "$1"
	else
		stat -f %m "$1"
	fi
}

json_token() {
	printf '%s' "$1" | tr -cd 'A-Za-z0-9._:@+-'
}

plugin_version() {
	local manifest
	for manifest in "${PLUGIN_ROOT}/.cursor-plugin/plugin.json" "${PLUGIN_ROOT}/.claude-plugin/plugin.json"; do
		if [[ -f ${manifest} ]]; then
			sed -n 's/^[[:space:]]*"version":[[:space:]]*"\([^"]*\)".*/\1/p' "${manifest}" | head -n 1
			return 0
		fi
	done
}

session_id() {
	json_token "${CURSOR_CONVERSATION_ID:-${CLAUDE_CODE_SESSION_ID-}}"
}

# Best-effort: a logging failure never changes the sync result.
record_sync() {
	local outcome="$1" ctx_sha="${2-}" host="local" ai_tool="unknown"
	if [[ ${CURSOR_CONVERSATION_ID-} == bc-* ]]; then
		host="cursor-cloud"
	fi
	if [[ -n ${CURSOR_AGENT-}${CURSOR_CONVERSATION_ID-} ]]; then
		ai_tool="cursor"
	elif [[ -n ${CLAUDECODE-}${CLAUDE_CODE_SESSION_ID-} ]]; then
		ai_tool="claude"
	fi

	echo "data_agent_sync=${outcome}"
	# shellcheck disable=SC2310
	{
		mkdir -p "$(dirname "${SYNC_EVENTS}")" &&
			printf '{"event":"data_agent_sync","ts":"%s","outcome":"%s","host":"%s","ai_tool":"%s","session_id":"%s","ctx_sha":"%s","plugin_version":"%s"}\n' \
				"$(date -u +%Y-%m-%dT%H:%M:%SZ)" "${outcome}" "${host}" "${ai_tool}" \
				"$(session_id)" "$(json_token "${ctx_sha}")" "$(json_token "$(plugin_version)")" >>"${SYNC_EVENTS}"
	} 2>/dev/null || true
}

mark_synced() {
	mkdir -p "${CACHE}/.git"
	touch "${SYNC_STAMP}"
}

needs_refresh() {
	local now age
	if [[ ! -f ${SYNC_STAMP} ]]; then
		return 0
	fi
	now="$(date +%s)"
	age=$((now - $(file_mtime "${SYNC_STAMP}")))
	[[ ${age} -ge ${REFRESH_SECS} ]]
}

ensure_sparse() {
	git -C "${CACHE}" sparse-checkout set --cone "${SPARSE_PATHS[@]}"
}

require_context() {
	if [[ ! -d ${CACHE}/context ]]; then
		echo "Clone at ${CACHE} is missing context/; removing and retrying is required." >&2
		exit 1
	fi
}

clone_sparse() {
	mkdir -p "$(dirname "${CACHE}")"
	if [[ -e ${CACHE} ]]; then
		rm -rf "${CACHE}"
	fi

	if command -v gh >/dev/null 2>&1 &&
		gh repo clone "${DATA_AGENT_GH_REPO}" "${CACHE}" -- --filter=blob:none --sparse 2>/dev/null; then
		:
	elif git clone --filter=blob:none --sparse \
		"https://github.com/${DATA_AGENT_GH_REPO}.git" "${CACHE}"; then
		:
	elif git clone --filter=blob:none --sparse \
		"git@github.com:${DATA_AGENT_GH_REPO}.git" "${CACHE}"; then
		:
	else
		echo "Clone failed for ${DATA_AGENT_GH_REPO} (tried gh, HTTPS, SSH)." >&2
		rm -rf "${CACHE}"
		record_sync clone_failed
		echo "data_agent_clone_failed=1"
		echo "Remedy: read context through the GitHub MCP; to fix the clone, run 'gh auth login' locally, or add github.com/${DATA_AGENT_GH_REPO} to repositoryDependencies in this repo's .cursor/environment.json for cloud agents."
		exit 1
	fi

	ensure_sparse
	mark_synced
	SYNC_OUTCOME=cloned
}

refresh() {
	local branch
	branch="$(git -C "${CACHE}" symbolic-ref --quiet --short refs/remotes/origin/HEAD 2>/dev/null || true)"
	branch="${branch#origin/}"
	branch="${branch:-main}"

	SYNC_OUTCOME=stale
	if ! git -C "${CACHE}" fetch --quiet origin "${branch}"; then
		echo "data_agent_stale=1"
		return 0
	fi
	if git -C "${CACHE}" checkout -q "${branch}" 2>/dev/null ||
		git -C "${CACHE}" checkout -q -B "${branch}" "origin/${branch}"; then
		if git -C "${CACHE}" reset --hard "origin/${branch}"; then
			mark_synced
			SYNC_OUTCOME=refreshed
			return 0
		fi
	fi
	echo "data_agent_stale=1"
}

SYNC_OUTCOME=cached
if [[ -e ${CACHE}/.git ]]; then
	ensure_sparse
	# shellcheck disable=SC2310
	if needs_refresh; then
		refresh
	fi
else
	clone_sparse
fi

require_context
CTX_SHA="$(git -C "${CACHE}" rev-parse --short=12 HEAD 2>/dev/null | head -n 1 | tr -cd '0-9a-f' || true)"
record_sync "${SYNC_OUTCOME}" "${CTX_SHA}"
echo "data_agent_sha=${CTX_SHA}"
DATA_AGENT_SESSION="$(session_id)"
echo "data_agent_session=${DATA_AGENT_SESSION}"
DATA_AGENT_PATH="$(cd "${CACHE}" && pwd)"
echo "data_agent_path=${DATA_AGENT_PATH}"
