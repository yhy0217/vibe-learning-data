#!/usr/bin/env bash
#
# GitHub side of the ReviewBench workflow (.github/workflows/faire-review-reviewbench.yml),
# so that each workflow step is one command. ci.sh runs the bench and knows
# nothing about GitHub; this script knows nothing about the bench.
#
#   github.sh accept-request <pr> <commenter> <comment-id> <comment>
#       Accepts a request, `/reviewbench` (test set) or `/reviewbench full`, or
#       fails to refuse it: the commenter needs write access and the PR must
#       come from this repo, because a fork PR would run its own code with this
#       repo's secrets. Reacts 👀 on the comment and prints the PR head SHA to
#       review and the set, separated by a space.
#   github.sh install-faire-agent <dir>
#       Installs the latest faire-agent release of Faire/ai-executor in <dir>
#       and prints the folder that holds the binary.
#   github.sh fetch-baseline <set> <dir>
#       Downloads the newest reviewbench-baseline-<set> artifact (from the last
#       successful run of that set on main, scheduled or manual) to <dir>, for
#       compare.py. Prints <dir> when it found them, and nothing when not: a
#       run without a baseline still reports, without deltas.
#   github.sh post-report <pr> <report.md> <run-url>
#       Creates or updates the one report comment on the PR. A missing report
#       gives a comment that says the run failed.
#
# GH_TOKEN and GITHUB_REPOSITORY must be set. Progress goes to stderr.
set -euo pipefail

: "${GITHUB_REPOSITORY:?}"
: "${GH_TOKEN:?}"
marker="<!-- faire-review-reviewbench -->"

accept_request() {
	local pr="$1" commenter="$2" comment_id="$3" comment="$4" perm set_name pr_json head_repo head_sha
	# author_association is not enough: MEMBER and COLLABORATOR can be read-only.
	perm="$(gh api "repos/${GITHUB_REPOSITORY}/collaborators/${commenter}/permission" --jq .permission)"
	case "${perm}" in
	admin | maintain | write) ;;
	*)
		echo "github.sh: ${commenter} has ${perm} access, not write" >&2
		return 1
		;;
	esac
	set_name="$(request_set "${comment}")"
	if [[ -z ${set_name} ]]; then
		gh pr comment "${pr}" --repo "${GITHUB_REPOSITORY}" \
			--body "ReviewBench not started: comment /reviewbench for the test set, or /reviewbench full for the full set."
		return 1
	fi
	pr_json="$(gh api "repos/${GITHUB_REPOSITORY}/pulls/${pr}")"
	head_repo="$(jq -r .head.repo.full_name <<<"${pr_json}")"
	if [[ ${head_repo} != "${GITHUB_REPOSITORY}" ]]; then
		gh pr comment "${pr}" --repo "${GITHUB_REPOSITORY}" --body "ReviewBench not started: fork PRs are not supported."
		return 1
	fi
	gh api -X POST "repos/${GITHUB_REPOSITORY}/issues/comments/${comment_id}/reactions" \
		-f content=eyes >/dev/null || echo "github.sh: could not react to the comment" >&2
	head_sha="$(jq -r .head.sha <<<"${pr_json}")"
	echo "${head_sha} ${set_name}"
}

# Prints the set that the first line of a request comment asks for, or nothing for any other line.
request_set() {
	local line="${1%%$'\n'*}"
	if [[ ${line%$'\r'} =~ ^/reviewbench([[:space:]]+(test|full))?[[:space:]]*$ ]]; then
		echo "${BASH_REMATCH[2]:-test}"
	fi
}

install_faire_agent() {
	local dir="$1" asset_url
	asset_url="$(gh api repos/Faire/ai-executor/releases/latest \
		--jq '.assets[] | select(.name == "faire-agent-linux-x86_64.tar.gz") | .url')"
	[[ -n ${asset_url} ]] || {
		echo "github.sh: no faire-agent-linux-x86_64.tar.gz on the latest Faire/ai-executor release" >&2
		return 1
	}
	mkdir -p "${dir}"
	curl -sSfL -H "Authorization: Bearer ${GH_TOKEN}" -H "Accept: application/octet-stream" "${asset_url}" |
		tar -xz -C "${dir}"
	"${dir}/faire-agent/faire-agent" --version >&2
	echo "${dir}/faire-agent"
}

fetch_baseline() {
	local set="$1" dir="$2" name="reviewbench-baseline-$1" run_id
	# Only a successful baseline run uploads this artifact; the newest comes first.
	run_id="$(gh api "repos/${GITHUB_REPOSITORY}/actions/artifacts?name=${name}&per_page=1" \
		--jq '.artifacts[0] | select(.expired | not) | .workflow_run.id // empty')"
	if [[ -n ${run_id} ]] && gh run download "${run_id}" --repo "${GITHUB_REPOSITORY}" \
		--name "${name}" --dir "${dir}"; then
		echo "${dir}"
	else
		echo "github.sh: no ${set}-set baseline run yet; the report has no deltas" >&2
	fi
}

post_report() {
	local pr="$1" report="$2" run_url="$3" body existing text
	if [[ -f ${report} ]]; then
		text="$(cat "${report}")"
		body="$(printf '%s\n%s\n\n[Workflow run](%s)\n' "${marker}" "${text}" "${run_url}")"
	else
		body="$(printf '%s\nReviewBench run failed before the report. See the [workflow run](%s).\n' "${marker}" "${run_url}")"
	fi
	# sed reads all of its input, so gh never writes into a closed pipe.
	existing="$(gh api --paginate "repos/${GITHUB_REPOSITORY}/issues/${pr}/comments?per_page=100" \
		--jq ".[] | select(.body | startswith(\"${marker}\")) | .id" | sed -n 1p)"
	if [[ -n ${existing} ]]; then
		gh api -X PATCH "repos/${GITHUB_REPOSITORY}/issues/comments/${existing}" -f body="${body}" >/dev/null
	else
		gh pr comment "${pr}" --repo "${GITHUB_REPOSITORY}" --body "${body}"
	fi
}

command="${1-}"
shift || true
case "${command}" in
accept-request) accept_request "$@" ;;
install-faire-agent) install_faire_agent "$@" ;;
fetch-baseline) fetch_baseline "$@" ;;
post-report) post_report "$@" ;;
*)
	sed -n '7,23p' "$0" >&2
	exit 2
	;;
esac
