#!/usr/bin/env bash
#
# `docker` for ReviewBench's try-agent.sh, installed by run.sh. On `docker run`
# it first completes the pull request's checkout, then runs the reviewer on
# the internal network behind the egress proxy. Other commands pass through.
#
# The reviewer runs as the user of this script, who owns the mounts that
# try-agent.sh makes, not as root. It reads untrusted pull request content, so
# this limits what a prompt-injected review agent can change.
#
# try-agent.sh clones with --filter=blob:none, so git fetches missing objects
# on demand. Inside the container that fetch is refused by the proxy and the
# review fails. The benchmark mounts a complete clone, so this fetches every
# object of base and head before the run and turns on-demand fetches off.
#
# RB_REAL_DOCKER  the docker binary
# RB_NETWORK      internal Docker network of the reviewer
# RB_PROXY_URL    egress proxy, for example http://rb-egress-proxy-1:3128
# RB_PROXY_IP     egress proxy address on RB_NETWORK
# RB_EGRESS_ALLOW comma-separated hosts the reviewer may reach
set -euo pipefail

if [[ ${1-} != run ]]; then
	exec "${RB_REAL_DOCKER}" "$@"
fi
shift

repo="" base="" head="" pr="" prev=""
for arg in "$@"; do
	case "${prev}:${arg}" in
	-v:*:/work/repo) repo="${arg%:/work/repo}" ;;
	-e:RB_BASE=*) base="${arg#RB_BASE=}" ;;
	-e:RB_HEAD=*) head="${arg#RB_HEAD=}" ;;
	-e:RB_PR_NUMBER=*) pr="${arg#RB_PR_NUMBER=}" ;;
	*) ;;
	esac
	prev="${arg}"
done

if [[ -n ${repo} ]]; then
	export GIT_LFS_SKIP_SMUDGE=1
	# --no-filter: without it, fetch reuses the clone's blob:none filter.
	if ! git -C "${repo}" fetch -q --refetch --no-filter origin "${base}" "${head}" 2>/dev/null &&
		! git -C "${repo}" fetch -q --refetch --no-filter upstream "${base}" "pull/${pr}/head"; then
		echo "docker-shim: cannot fetch base ${base} and head ${head} in full" >&2
		exit 1
	fi
	missing="$(git -C "${repo}" rev-list --objects --missing=print "${base}" "${head}" | grep -c '^?' || true)"
	if [[ ${missing} -ne 0 ]]; then
		echo "docker-shim: ${missing} objects of base ${base} and head ${head} are still missing" >&2
		exit 1
	fi
	for remote in $(git -C "${repo}" remote); do
		git -C "${repo}" config "remote.${remote}.promisor" false
		git -C "${repo}" config --unset "remote.${remote}.partialclonefilter" || true
	done
fi

proxy_env=()
for name in HTTPS_PROXY https_proxy HTTP_PROXY http_proxy; do
	proxy_env+=(-e "${name}=${RB_PROXY_URL}")
done
# Clients that ignore the proxy variables (Node's HTTP/2 client in the Cursor
# SDK bridge) connect to the allowed hosts directly. Resolve those hosts to the
# proxy, whose port 443 passes TLS through to them.
hosts=()
IFS=, read -ra allowed <<<"${RB_EGRESS_ALLOW}"
for host in "${allowed[@]}"; do
	hosts+=(--add-host "${host}:${RB_PROXY_IP}")
done
uid="$(id -u)"
gid="$(id -g)"
# Node uses the proxy variables only with NODE_USE_ENV_PROXY.
exec "${RB_REAL_DOCKER}" run --user "${uid}:${gid}" --network "${RB_NETWORK}" "${proxy_env[@]}" "${hosts[@]}" -e NODE_USE_ENV_PROXY=1 \
	-e NO_PROXY=localhost,127.0.0.1 -e no_proxy=localhost,127.0.0.1 "$@"
