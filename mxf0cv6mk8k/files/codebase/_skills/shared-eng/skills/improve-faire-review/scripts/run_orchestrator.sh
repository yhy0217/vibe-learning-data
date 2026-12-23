#!/usr/bin/env bash
# Run the code-review-orchestrator once, in SHA mode, mode=local.
#
# Usage:
#   run_orchestrator.sh <repo> <commit_sha> <base_sha>
#
# <repo>        short repo name, e.g. backend, frontend (also the sibling checkout dir)
# <commit_sha>  full 40-char head SHA of the frozen diff
# <base_sha>    full 40-char base SHA (must be an ancestor of commit_sha)
#
# Env overrides (auto-detected if unset):
#   SHARED_ENG       path to the shared-eng checkout that holds the profile you're editing
#   TARGET_REPO_DIR  path to the target repo checkout (default: <SHARED_ENG>/../<repo>)
#   FAIRE_AGENT      path to the faire-agent binary
#   <cursor_api_key_env_var>  the profile's Cursor key variable; CURSOR_API_KEY when unset
#
# Prints the artifact directory and the final findings path on success. See
# references/running.md for details.
set -euo pipefail

if [[ $# -ne 3 ]]; then
	echo "usage: $0 <repo> <commit_sha> <base_sha>" >&2
	exit 2
fi
repo="$1"
commit_sha="$2"
base_sha="$3"

for sha in "${commit_sha}" "${base_sha}"; do
	if [[ ! ${sha} =~ ^[0-9a-f]{40}$ ]]; then
		echo "ERROR: '${sha}' is not a full 40-char hex SHA. SHA mode needs full SHAs;" >&2
		echo "       canonicalize with: git -C <target-repo> rev-parse <ref>" >&2
		exit 2
	fi
done

# --- locate shared-eng (holds the profile being edited) ---
script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [[ -z ${SHARED_ENG-} ]]; then
	# skills/improve-faire-review/scripts -> repo root is three levels up; fall back to git.
	SHARED_ENG="$(cd "${script_dir}/../../.." 2>/dev/null && pwd || true)"
	if [[ ! -f "${SHARED_ENG}/faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml" ]]; then
		SHARED_ENG="$(git -C "${script_dir}" rev-parse --show-toplevel 2>/dev/null || true)"
	fi
fi
profile="${SHARED_ENG}/faire-agentic-workflows/pr-ops/code-review-orchestrator.yaml"
if [[ ! -f ${profile} ]]; then
	echo "ERROR: orchestrator profile not found at ${profile}" >&2
	echo "       set SHARED_ENG to your shared-eng checkout." >&2
	exit 1
fi

# --- locate target repo checkout ---
target="${TARGET_REPO_DIR:-$(dirname "${SHARED_ENG}")/${repo}}"
if [[ ! -d ${target} ]]; then
	echo "ERROR: target repo checkout not found at ${target}" >&2
	echo "       set TARGET_REPO_DIR to the ${repo} checkout." >&2
	exit 1
fi

# --- locate the runner ---
faire_agent="${FAIRE_AGENT-}"
if [[ -z ${faire_agent} ]]; then
	# The PyInstaller distribution unpacks to a `faire-agent/` directory whose
	# binary is `faire-agent/faire-agent`, so `~/.local/bin/faire-agent` is often
	# a DIRECTORY. Require a regular file (-f), not just -x (true for dirs too).
	for cand in \
		"$(command -v faire-agent 2>/dev/null || true)" \
		"${HOME}/.local/bin/faire-agent/faire-agent" \
		"${HOME}/.local/bin/faire-agent" \
		"/tmp/faire-agent/faire-agent/faire-agent"; do
		if [[ -n ${cand} && -f ${cand} && -x ${cand} ]]; then
			faire_agent="${cand}"
			break
		fi
	done
	if [[ -z ${faire_agent} ]]; then
		echo "ERROR: faire-agent binary not found. See references/running.md to install it," >&2
		echo "       or set FAIRE_AGENT to its path." >&2
		exit 1
	fi
fi

# --- correct a non-ancestor base to the merge-base ---
# A comment-derived base_sha is usually the base branch's CURRENT tip, which has
# moved past the finding's commit — so it isn't an ancestor and SHA mode would
# reject it. The merge-base is the PR's real fork point and yields the PR's own
# diff. Fetch both objects, then substitute if needed.
git -C "${target}" fetch --quiet origin "${commit_sha}" "${base_sha}" 2>/dev/null || true
if ! git -C "${target}" merge-base --is-ancestor "${base_sha}" "${commit_sha}" 2>/dev/null; then
	mb="$(git -C "${target}" merge-base "${base_sha}" "${commit_sha}" 2>/dev/null || true)"
	if [[ -n ${mb} ]]; then
		echo "NOTE: base_sha is not an ancestor of commit_sha; using merge-base ${mb}" >&2
		base_sha="${mb}"
	else
		echo "WARNING: base_sha is not an ancestor and no merge-base found; SHA mode may reject it" >&2
	fi
fi
# Guard against an empty diff. If the PR is already MERGED, the comment commit is contained
# in the current base, so the merge-base above collapses to commit_sha itself — `base..commit`
# is empty, the orchestrator emits zero findings, and a suppress assertion falsely "passes"
# because the noisy finding can't be reproduced. Fail loudly instead.
if [[ ${base_sha} == "${commit_sha}" ]]; then
	echo "ERROR: base_sha == commit_sha, so the diff is empty — nothing to review." >&2
	echo "       The PR is likely already merged (its commit is contained in the current base)." >&2
	echo "       Supply an explicit historical fork-point base_sha (the commit the PR branched" >&2
	echo "       from) so the eval reviews the real diff." >&2
	exit 1
fi

# --- bake a target-repo reviewing-skill edit into the eval commits (SKILL_PATCH) ---
# The orchestrator's restore_trusted_skills step (CREV-279) resets every skill directory
# the target repo tracks to base_sha before reviewing, so an uncommitted edit to such a
# skill would be reverted and the pass would test the original skill. Instead, build two
# local-only commits: an eval base (base_sha with the patched skill) and an eval head (a
# child of it whose tree is commit_sha's with the same patched skill). restore then
# restores the patched skill from the eval base, and `eval_base..eval_head` is still the
# PR's own diff. checkout_sha skips its fetch when both commits are local. Pass
# SKILL_PATCH=<file>, a `git diff` of the skill change against the skill at commit_sha.
# Shared skills symlinked from shared-eng are not git blobs here and need no patch.
if [[ -n ${SKILL_PATCH-} ]]; then
	case ${SKILL_PATCH} in
	/*) skill_patch_abs=${SKILL_PATCH} ;;
	*) skill_patch_abs="$(pwd)/${SKILL_PATCH}" ;;
	esac
	[[ -f ${skill_patch_abs} ]] || {
		echo "ERROR: SKILL_PATCH=${SKILL_PATCH} not found" >&2
		exit 1
	}
	echo "baking skill patch into eval commits: ${skill_patch_abs}" >&2
	# Only skill directories are baked in, under the same roots restore_trusted_skills
	# resets; a hunk anywhere else would be silently dropped, so it is an error.
	skill_dir_re='^((.*/)?\.(agents|claude|cursor)/skills/[^/]+)/'
	patched_paths="$(git -C "${target}" apply --numstat "${skill_patch_abs}" |
		awk -F'\t' 'NF==3 && $3!="" {print $3}')"
	outside="$(grep -vE "${skill_dir_re}" <<<"${patched_paths}" || true)"
	if [[ -n ${outside} ]]; then
		echo "ERROR: SKILL_PATCH touches paths outside a .agents|.claude|.cursor/skills/<name>/ directory:" >&2
		echo "${outside}" >&2
		exit 1
	fi
	skill_dirs="$(sed -nE "s#${skill_dir_re}.*#\1#p" <<<"${patched_paths}" | sort -u)"
	if [[ -z ${skill_dirs} ]]; then
		echo "ERROR: SKILL_PATCH changes no files" >&2
		exit 1
	fi
	# Both eval commits carry the same patched skill, so a PR that changes that skill
	# itself would lose its own skill change from the reviewed diff.
	while IFS= read -r d; do
		diff_status=0
		git -C "${target}" diff --quiet "${base_sha}" "${commit_sha}" -- "${d}" || diff_status=$?
		if [[ ${diff_status} -eq 1 ]]; then
			echo "ERROR: the PR itself changes ${d}; baking the patch would hide that change from the review" >&2
			exit 1
		elif [[ ${diff_status} -ne 0 ]]; then
			echo "ERROR: could not compare ${d} between ${base_sha:0:12} and ${commit_sha:0:12} (git exit ${diff_status})" >&2
			exit 1
		fi
	done <<<"${skill_dirs}"
	eval_index="$(mktemp)"
	trap 'rm -f "${eval_index}"' EXIT
	export GIT_AUTHOR_NAME="${GIT_AUTHOR_NAME:-faire-review eval}" GIT_AUTHOR_EMAIL="${GIT_AUTHOR_EMAIL:-faire-review-eval@users.noreply.github.com}"
	export GIT_COMMITTER_NAME="${GIT_COMMITTER_NAME:-${GIT_AUTHOR_NAME}}" GIT_COMMITTER_EMAIL="${GIT_COMMITTER_EMAIL:-${GIT_AUTHOR_EMAIL}}"
	GIT_INDEX_FILE="${eval_index}" git -C "${target}" read-tree "${commit_sha}"
	GIT_INDEX_FILE="${eval_index}" git -C "${target}" apply --cached "${skill_patch_abs}" ||
		{
			echo "ERROR: failed to apply SKILL_PATCH (does it match the skill at commit_sha?)" >&2
			exit 1
		}
	patched_tree="$(GIT_INDEX_FILE="${eval_index}" git -C "${target}" write-tree)"
	# graft_skills <commit>: that commit's tree with every patched skill dir replaced.
	# Every step returns non-zero on failure: it runs inside $(...), where errexit does not
	# apply, and a silent failure would bake the original skill into the eval commits.
	# `rm -f` because the checkout may still hold a previous pass's patched skill, which
	# `rm --cached` would otherwise refuse to drop from this scratch index.
	graft_skills() {
		GIT_INDEX_FILE="${eval_index}" git -C "${target}" read-tree "$1" || return 1
		while IFS= read -r d; do
			GIT_INDEX_FILE="${eval_index}" git -C "${target}" rm -r -q -f --cached --ignore-unmatch -- "${d}" >/dev/null || return 1
			GIT_INDEX_FILE="${eval_index}" git -C "${target}" read-tree --prefix="${d}/" "${patched_tree}:${d}" || return 1
		done <<<"${skill_dirs}"
		GIT_INDEX_FILE="${eval_index}" git -C "${target}" write-tree
	}
	base_tree="$(graft_skills "${base_sha}")"
	head_tree="$(graft_skills "${commit_sha}")"
	eval_base="$(git -C "${target}" commit-tree "${base_tree}" -p "${base_sha}" -m "eval base: ${base_sha:0:12} with the skill patch")"
	head_message="$(git -C "${target}" log -1 --format=%B "${commit_sha}")"
	eval_head="$(git -C "${target}" commit-tree "${head_tree}" -p "${eval_base}" -m "${head_message}")"
	for d in ${skill_dirs}; do
		baked="$(git -C "${target}" rev-parse "${eval_head}:${d}")"
		wanted="$(git -C "${target}" rev-parse "${patched_tree}:${d}")"
		if [[ ${baked} != "${wanted}" ]]; then
			echo "ERROR: eval commits do not carry the patched ${d}" >&2
			exit 1
		fi
	done
	echo "eval commits: base ${eval_base:0:12} (from ${base_sha:0:12}), head ${eval_head:0:12} (from ${commit_sha:0:12})" >&2
	base_sha="${eval_base}"
	commit_sha="${eval_head}"
fi

# --- check out the target commit first ---
# faire-agent's checkout_sha repeats this, but doing it here lets the skill symlinks
# below correctly skip names the target repo tracks itself. Remove stale untracked
# skill symlinks from prior eval runs so they don't block the checkout
# ('untracked working tree files would be overwritten by checkout').
#
# This DETACHES HEAD at commit_sha. Capture the branch the target was on (if any) so we can
# warn afterward: if you evaluate a target-repo reviewing-skill fix against the same checkout
# that holds your feature branch, the Step-5 `git commit --allow-empty` run-markers and the
# final push would otherwise land on this detached eval commit instead of your branch.
orig_ref="$(git -C "${target}" symbolic-ref --quiet --short HEAD 2>/dev/null || true)"
find "${target}/.agents/skills" -maxdepth 1 -type l -delete 2>/dev/null || true
git -C "${target}" checkout --quiet --detach "${commit_sha}"
if [[ -n ${orig_ref} ]]; then
	echo "NOTE: ${target} was on branch '${orig_ref}' — HEAD is now DETACHED at ${commit_sha:0:12} for the eval." >&2
	echo "      Record audit-trail/delivery commits and push from a SEPARATE checkout, not this one" >&2
	echo "      (use a dedicated/throwaway TARGET_REPO_DIR for evals). Re-attach: git -C '${target}' checkout ${orig_ref}" >&2
fi

# --- mirror production skill discovery: symlink shared-eng skills into the target ---
# Runs AFTER checkout so link_skills skips skills the target already tracks
# (merge-stack, session-reflect, …) and only adds shared-eng-only skills.
link_skills() {
	local src="$1" dst="$2"
	[[ -d ${src} ]] || return 0
	mkdir -p "${dst}"
	local d name link
	for d in "${src}"/*/; do
		[[ -d ${d} ]] || continue
		name="$(basename "${d}")"
		link="${dst}/${name}"
		[[ -e ${link} || -L ${link} ]] && continue
		ln -s "${d}" "${link}"
	done
}
for src in \
	"${SHARED_ENG}/skills" \
	"${SHARED_ENG}/faire-agentic-workflows/skills" \
	"${SHARED_ENG}/faire-agentic-workflows/pr-ops/skills"; do
	link_skills "${src}" "${target}/.agents/skills"
done

# --- Cursor key: the profile's cursor_api_key_env_var first, then CURSOR_API_KEY ---
# cursor_key.py owns the rule (shared with run_local.py's prerequisite check), so
# faire-agent runs with the key that check tested.
if cursor_key="$(python3 "${script_dir}/cursor_key.py" key "${profile}")"; then
	cursor_key_vars="$(python3 "${script_dir}/cursor_key.py" vars "${profile}")"
	while IFS= read -r var; do
		export "${var}=${cursor_key}"
	done <<<"${cursor_key_vars}"
fi

# --- clean slate so a stale artifact can't mask this run ---
rm -rf "${target}/.stored_answers"
short12="${commit_sha:0:12}"
artifact_dir="${target}/.stored_answers/code-review-orchestrator/${repo}_sha_${short12}"
mkdir -p "${artifact_dir}"

echo "profile:     ${profile}" >&2
echo "working-dir: ${target}" >&2
echo "runner:      ${faire_agent}" >&2
echo "artifacts:   ${artifact_dir}" >&2
echo "--- faire-agent execute-profile (SHA mode, local) ---" >&2

# The orchestrator's own log goes to stderr and to faire-agent.log in the artifact
# dir, so stdout stays the artifact path and a caller that keeps the artifacts keeps
# the log of the pass that produced them.
"${faire_agent}" execute-profile \
	"${profile}" \
	--working-dir "${target}" \
	--output "${artifact_dir}/operations.json" \
	--template-var "repo=${repo}" \
	--template-var "commit_sha=${commit_sha}" \
	--template-var "base_sha=${base_sha}" \
	--template-var "mode=local" 2>&1 | tee "${artifact_dir}/faire-agent.log" >&2

final="${artifact_dir}/conflict/surviving_findings.json"
echo "" >&2
if [[ ! -f ${final} ]]; then
	echo "ERROR: ${final} not found — the orchestrator pass did not reach conflict resolution." >&2
	echo "       Its log: ${artifact_dir}/faire-agent.log (last lines above)." >&2
	# Still name the artifact dir on stdout so a caller can keep that log.
	echo "${artifact_dir}"
	exit 1
fi
echo "FINAL findings: ${final}" >&2
if command -v jq >/dev/null 2>&1; then
	count="$(jq '.findings | length' "${final}" 2>/dev/null || echo '?')"
	echo "surviving finding count: ${count}" >&2
fi
report="${artifact_dir}/local_review.txt"
[[ -f ${report} ]] && {
	echo "--- local_review.txt ---" >&2
	cat "${report}" >&2
}

# Emit the artifact dir on stdout so callers can capture it.
echo "${artifact_dir}"
