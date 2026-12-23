# Faire Review as a ReviewBench reviewer image (AGENT_CONTRACT.md in
# review-bench/ReviewBench). Build it with build.sh, which stages the context:
#
#   shared-eng/   faire-agentic-workflows/pr-ops (with this folder) and skills
#   faire-agent/  a faire-agent release folder (binary plus _internal)
#
# Credential: ANTHROPIC_API_KEY, passed at run time, never baked in.
# Egress: api.anthropic.com only. Script dependencies are installed at build
# time, so uv runs offline.
#
# Debian trixie: glibc new enough for the faire-agent release binary, and
# Python 3.13 for the review scripts that require it. The base and uv images
# are pinned by version and digest, so that a rebuild does not change the
# reviewer between the runs that a tuning change compares.
#
# The image has no USER because only the caller knows the owner of the mounted
# checkout. docker-shim.sh runs the reviewer with --user set to that owner. The
# image works for any user: HOME and the uv cache are writable by all.
#
# checkov:skip=CKV_DOCKER_2:One container per pull request that exits when done; nothing to health-check.
# checkov:skip=CKV_DOCKER_3:The caller sets the user with --user, to the owner of the mounted checkout.
FROM python:3.13.18-slim-trixie@sha256:76baad6037690d6e8c4397fbcaef17bca6f19eecef822b708fe8fa3417d30bb5

RUN apt-get update \
    && apt-get install -y --no-install-recommends git ca-certificates \
    && rm -rf /var/lib/apt/lists/*

COPY --from=ghcr.io/astral-sh/uv:0.13.1@sha256:4a1f3666816dafadd20ceb71eac9a7d56d7ef30279f7d64048519ab901ada336 /uv /usr/local/bin/uv

# CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC stops the Claude Code CLI's
# telemetry, which the egress allowlist would refuse. HOME is /tmp because a
# --user with no passwd entry gets HOME=/, which it cannot write.
ENV HOME=/tmp \
    UV_CACHE_DIR=/opt/uv-cache \
    UV_PYTHON_DOWNLOADS=never \
    FAIRE_AGENT_BIN=/opt/faire-agent/faire-agent \
    CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1

# Managed settings outrank every other Claude Code setting. They take away the
# web tools, which can run on Anthropic's servers, past the egress proxy.
COPY shared-eng/faire-agentic-workflows/pr-ops/reviewbench/claude-managed-settings.json /etc/claude-code/managed-settings.json

# The script dependencies come from the script headers and their .py.lock
# files; without the lock, uv installs other versions than the ones it asks for
# offline at run time. Copy them before the rest of the tree, so that a prompt
# or skill edit does not invalidate the installed dependencies.
COPY shared-eng/faire-agentic-workflows/pr-ops/reviews/scripts/*.py shared-eng/faire-agentic-workflows/pr-ops/reviews/scripts/*.py.lock /opt/shared-eng/faire-agentic-workflows/pr-ops/reviews/scripts/
RUN for script in $(grep -l '^#!/usr/bin/env -S uv run --script' /opt/shared-eng/faire-agentic-workflows/pr-ops/reviews/scripts/*.py); do \
        uv sync --script "$script" || exit 1; \
    done \
    && chmod -R a+rwX /opt/uv-cache
ENV UV_OFFLINE=1

COPY shared-eng /opt/shared-eng

COPY faire-agent /opt/faire-agent

ENTRYPOINT ["python3", "/opt/shared-eng/faire-agentic-workflows/pr-ops/reviewbench/adapter.py"]
