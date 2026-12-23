#!/usr/bin/env bash
#
# Scores the findings of a run.sh run with the leaderboard's judge model
# (Claude Sonnet 5), so offline scores compare with leaderboard scores.
#
#   judge.sh <run-dir> [more `npm run judge` options, for example --limit 1]
#
# REVIEWBENCH_DIR    ReviewBench checkout, with `npm ci` done.
# ANTHROPIC_API_KEY  Judge credential.
#
# Writes <run-dir>/scoring/results.json and results.details.json. Run it again
# to resume an interrupted judge run.
set -euo pipefail

[[ $# -ge 1 ]] || {
	sed -n '6p' "$0" | sed 's/^# \{0,1\}/usage: /' >&2
	exit 2
}
run_dir="$(cd "$1" && pwd)"
shift
: "${REVIEWBENCH_DIR:?set REVIEWBENCH_DIR to a ReviewBench checkout}"
: "${ANTHROPIC_API_KEY:?set ANTHROPIC_API_KEY for the judge}"

# The judge's bundled model list does not have claude-sonnet-5 yet
# (docs/OFFLINE_EVAL.md, "Use the leaderboard's judge model"). Without
# forceAdaptiveThinking the client sends `thinking.type.enabled`, which
# claude-sonnet-5 rejects with a 400 that the judge reports as invalid JSON.
judge_home="${run_dir}/.judge"
mkdir -p "${judge_home}" "${run_dir}/scoring"
cat >"${judge_home}/models.json" <<'EOF'
{
  "providers": {
    "anthropic": {
      "apiKey": "ANTHROPIC_API_KEY",
      "models": [
        {
          "id": "claude-sonnet-5", "reasoning": true, "contextWindow": 1000000, "maxTokens": 64000,
          "compat": { "forceAdaptiveThinking": true }
        }
      ]
    }
  }
}
EOF

cd "${REVIEWBENCH_DIR}"
PI_CODING_AGENT_DIR="${judge_home}" npm run judge -- \
	--candidate "${run_dir}/findings" \
	--provider anthropic --model claude-sonnet-5 \
	--output "${run_dir}/scoring/results.json" \
	--repo-dir "${REVIEWBENCH_DIR}/.reviewbench-repos" \
	--concurrency 4 "$@"
