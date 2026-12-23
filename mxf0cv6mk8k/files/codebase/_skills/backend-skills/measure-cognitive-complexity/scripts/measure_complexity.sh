#!/usr/bin/env bash
# Diffs Detekt complexity metrics (cognitive complexity, cyclomatic complexity, LOC, ...)
# for one or more directories between two git refs. See ../SKILL.md for the methodology
# and caveats (path renames, migration scaffolding, shared/amortized-cost layers, and when
# to use measure_project_complexity.sh instead - two overlapping projects in the same
# directory at the same time need per-commit attribution, not a two-ref directory diff).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=./_common.sh
source "$SCRIPT_DIR/_common.sh"

usage() {
  cat <<'EOF'
Usage: measure_complexity.sh <before-ref> <after-ref> <dir> [dir...]

Runs Detekt's complexity-only ruleset (repo root complexity.detekt.yaml) against the given
directories at two git refs and prints a before/after diff of the aggregate Complexity Report
(LOC, cyclomatic complexity, cognitive complexity, ...).

Directories are relative to the repo root and are applied to BOTH refs. If a directory was
renamed or moved between the two refs, this script cannot follow the rename automatically -
run it once per historical path and sum the totals yourself.

This compares two whole snapshots, so if more than one project touched these directories
between the two refs, the result is their COMBINED effect - it cannot tell you what either
project contributed individually. Use measure_project_complexity.sh instead when you need to
isolate one project's own commits from other concurrent work in the same files.

Always uses the CURRENT (HEAD) copy of complexity.detekt.yaml and the Detekt CLI version
currently pinned in MODULE.bazel for both refs, so the two runs are measured with an
identical toolchain - older refs are not expected to carry either file themselves.

Example:
  measure_complexity.sh june-2026-snapshot main \
    core/core-layout/src/main/kotlin/com/faire/layout/server_driven_ui_converters \
    layout/layout-migrating/src/main/kotlin/com/faire/layout/server_driven_ui_converters
EOF
}

if [ "$#" -lt 3 ]; then
  usage >&2
  exit 1
fi

BEFORE_REF="$1"
AFTER_REF="$2"
shift 2
DIRS=("$@")

REPO_ROOT="$(resolve_repo_root)"
cd "$REPO_ROOT"
CONFIG="$(resolve_config "$REPO_ROOT")"
JAR_PATH="$(resolve_detekt_jar "$REPO_ROOT")"

# Deliberately placed inside the repo (not under the system tmp dir): complexity.detekt.yaml
# excludes "**/tmp/**" to skip generated-code tmp folders, and that glob also matches any path
# with a literal "tmp" segment - including a worktree living under /tmp - which would silently
# zero out every finding while leaving the aggregate LOC/complexity totals untouched (those come
# from file statistics, not rule filtering, so the discrepancy is easy to miss).
WORK_DIR="$(mktemp -d -p "$REPO_ROOT" .measure-complexity-worktrees.XXXXXX)"
# Findings/report logs, unlike WORK_DIR's worktree checkouts, are kept around after this
# script exits so the caller can inspect the raw Detekt output afterwards.
OUT_DIR="$(mktemp -d -t measure-complexity-XXXXXX)"
cleanup() {
  for label in before after; do
    if [ -d "$WORK_DIR/$label" ]; then
      git worktree remove --force "$WORK_DIR/$label" 2>/dev/null || true
    fi
  done
  rm -rf "$WORK_DIR"
}
trap cleanup EXIT

# Runs Detekt for one ref and echoes the path to its console log. Detekt exits non-zero when
# it finds violations (the normal case here, not a script failure) - only a missing/invalid
# config would abort the run, so failures are surfaced by grepping the log, not the exit code.
run_detekt_for_ref() {
  local label="$1" ref="$2"
  local wt_dir="$WORK_DIR/$label"
  git worktree add --detach --quiet "$wt_dir" "$ref" >&2

  local inputs=()
  for d in "${DIRS[@]}"; do
    if [ -d "$wt_dir/$d" ]; then
      inputs+=("$wt_dir/$d")
    else
      echo "warning: '$d' does not exist at $ref ($label) - skipping it for this ref." >&2
    fi
  done
  if [ "${#inputs[@]}" -eq 0 ]; then
    echo "error: none of the given directories exist at $ref ($label)." >&2
    exit 1
  fi
  local input_joined
  input_joined="$(
    IFS=:
    echo "${inputs[*]}"
  )"

  local log="$OUT_DIR/${label}_console.log"
  java -jar "$JAR_PATH" --input "$input_joined" --config "$CONFIG" >"$log" 2>&1 || true

  if ! grep -q '^Complexity Report:' "$log"; then
    echo "error: Detekt did not produce a Complexity Report for $ref ($label). Full output:" >&2
    cat "$log" >&2
    exit 1
  fi
  echo "$log"
}

echo "Measuring '$BEFORE_REF' (this may download the Detekt CLI on first run)..." >&2
BEFORE_LOG="$(run_detekt_for_ref before "$BEFORE_REF")"
echo "Measuring '$AFTER_REF'..." >&2
AFTER_LOG="$(run_detekt_for_ref after "$AFTER_REF")"

METRICS=(
  "lines of code (loc)|LOC"
  "source lines of code (sloc)|SLOC"
  "logical lines of code (lloc)|LLOC"
  "comment lines of code (cloc)|CLOC"
  "cyclomatic complexity (mcc)|Cyclomatic complexity (mcc)"
  "cognitive complexity|Cognitive complexity"
  "number of total findings|Findings"
)

printf '\n=== Complexity diff: %s -> %s ===\n' "$BEFORE_REF" "$AFTER_REF"
printf 'Directories: %s\n\n' "${DIRS[*]}"
printf '%-28s %12s %12s %12s\n' "Metric" "Before" "After" "Delta"
for entry in "${METRICS[@]}"; do
  pattern="${entry%%|*}"
  display="${entry##*|}"
  before_val="$(extract_metric "$BEFORE_LOG" "$pattern")"
  after_val="$(extract_metric "$AFTER_LOG" "$pattern")"
  before_val="${before_val:-0}"
  after_val="${after_val:-0}"
  delta=$((after_val - before_val))
  printf '%-28s %12s %12s %+12d\n' "$display" "$before_val" "$after_val" "$delta"
done

echo
echo "Full Detekt output (per-finding detail) saved to:"
echo "  before: $BEFORE_LOG"
echo "  after:  $AFTER_LOG"
