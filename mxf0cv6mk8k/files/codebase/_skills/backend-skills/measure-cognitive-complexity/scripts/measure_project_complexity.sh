#!/usr/bin/env bash
# Attributes a Detekt complexity delta to a specific set of commits (typically the merge
# commits of a project's own PRs), so that a second, concurrent project touching the same
# files doesn't get folded into the result. See ../SKILL.md for why a two-ref directory diff
# (measure_complexity.sh) can't do this, and for how to resolve a project into a commit list.
#
# For each commit, this measures only the .kt files THAT COMMIT touched: the pre-image
# (parent's version of files it modified or deleted) vs. the post-image (this commit's version
# of files it modified or added). Summing those per-commit deltas isolates what the commit
# itself changed, regardless of what other commits - from other projects - did before, after,
# or to the same files in between. The "Before"/"After" totals below are therefore the sum of
# each commit's own pre/post state, not one coherent snapshot of the tree at a single time -
# only their difference (the Delta row) is a meaningful "this project changed complexity by X".
set -euo pipefail

# measure_tree() below uses `local -n` namerefs, which need bash 4.3+. macOS ships bash 3.2 as
# /bin/bash by default, where this fails with a syntax error instead of a clear message.
if [ "${BASH_VERSINFO[0]}" -lt 4 ] || { [ "${BASH_VERSINFO[0]}" -eq 4 ] && [ "${BASH_VERSINFO[1]}" -lt 3 ]; }; then
  echo "error: bash 4.3+ required (macOS default is 3.2 - install a newer bash, e.g. 'brew install bash')." >&2
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=./_common.sh
source "$SCRIPT_DIR/_common.sh"

usage() {
  cat <<'EOF'
Usage: measure_project_complexity.sh <commits-file>

commits-file: one commit SHA per line (typically each PR's merge commit on main - shared-
service PRs, add-and-wire PRs, and final cleanup PRs all belong in the same file if they're
all part of one project). Blank lines and lines starting with # are ignored; anything after
a # on a non-comment line is stripped, so you can annotate each SHA
(e.g. "abc1234 # DIS2-1234 CartPageRecentlyViewed cleanup").

Prints a before/after diff of aggregate LOC / cyclomatic complexity / cognitive complexity,
summed across every commit's own file-scoped delta - see the top of this script for why that
sum is what isolates one project from concurrent work in the same directories.

Only .kt files are considered. A commit with no *.kt changes is skipped (and counted in the
final "skipped" total) rather than treated as an error - most PRs also touch BUILD.bazel,
test golden files, docs, etc., and those never carry complexity signal.
EOF
}

if [ "$#" -lt 1 ]; then
  usage >&2
  exit 1
fi

COMMITS_FILE="$1"
if [ ! -f "$COMMITS_FILE" ]; then
  echo "error: commits file not found: $COMMITS_FILE" >&2
  exit 1
fi

REPO_ROOT="$(resolve_repo_root)"
cd "$REPO_ROOT"
CONFIG="$(resolve_config "$REPO_ROOT")"
JAR_PATH="$(resolve_detekt_jar "$REPO_ROOT")"

# See measure_complexity.sh for why this lives inside the repo rather than under the system
# tmp dir: complexity.detekt.yaml excludes "**/tmp/**", which would otherwise silently zero
# out every finding for anything materialized under /tmp.
WORK_ROOT="$(mktemp -d -p "$REPO_ROOT" .measure-complexity-project.XXXXXX)"
trap 'rm -rf "$WORK_ROOT"' EXIT

OUT_DIR="$(mktemp -d -t measure-complexity-project-XXXXXX)"
CSV="$OUT_DIR/per_commit.csv"
echo "commit,files_changed,before_loc,after_loc,before_mcc,after_mcc,before_cognitive,after_cognitive" >"$CSV"

# Runs Detekt against a directory tree if it has any .kt files, else echoes zeros. $2/$3/$4
# are nameref-style out-vars via `declare -n` so the caller gets loc/mcc/cognitive back
# without parsing a combined string. Aborts the whole script if Detekt fails to produce a
# report - a bad JAR, config error, or other execution failure must never be silently recorded
# as a legitimate 0, since that would fold a fabricated delta into the project total instead of
# surfacing that the measurement is invalid (matches measure_complexity.sh's Mode 1 behavior).
measure_tree() {
  local dir="$1"
  local -n out_loc="$2" out_mcc="$3" out_cog="$4"
  out_loc=0
  out_mcc=0
  out_cog=0
  if [ -z "$(find "$dir" -name '*.kt' -print -quit 2>/dev/null)" ]; then
    return 0
  fi
  local log="$dir.detekt.log"
  java -jar "$JAR_PATH" --input "$dir" --config "$CONFIG" >"$log" 2>&1 || true
  if ! grep -q '^Complexity Report:' "$log"; then
    echo "error: Detekt produced no Complexity Report for $dir - aborting rather than recording a fabricated 0. Full output:" >&2
    cat "$log" >&2
    exit 1
  fi
  out_loc="$(extract_metric "$log" 'lines of code (loc)')"
  out_mcc="$(extract_metric "$log" 'cyclomatic complexity (mcc)')"
  out_cog="$(extract_metric "$log" 'cognitive complexity')"
  out_loc="${out_loc:-0}"
  out_mcc="${out_mcc:-0}"
  out_cog="${out_cog:-0}"
}

TOTAL_BEFORE_LOC=0
TOTAL_AFTER_LOC=0
TOTAL_BEFORE_MCC=0
TOTAL_AFTER_MCC=0
TOTAL_BEFORE_COG=0
TOTAL_AFTER_COG=0
COMMIT_COUNT=0
SKIPPED_COUNT=0

while IFS= read -r raw_line || [ -n "$raw_line" ]; do
  line="${raw_line%%#*}"
  # xargs trims leading/trailing whitespace without needing a separate trim utility.
  commit="$(echo "$line" | xargs || true)"
  [ -z "$commit" ] && continue

  if ! full_sha="$(git rev-parse --verify "${commit}^{commit}" 2>/dev/null)"; then
    echo "warning: '$commit' does not resolve to a commit - skipping." >&2
    continue
  fi
  if ! parent="$(git rev-parse --verify "${full_sha}^" 2>/dev/null)"; then
    echo "warning: '$commit' has no parent (root commit?) - skipping." >&2
    continue
  fi

  # --no-renames: this turns a rename into a plain delete-of-old-path + add-of-new-path,
  # which is exactly the before/after split wanted here - the old path's complexity should
  # leave the "before" total once the file's gone under that name, and the new path's
  # complexity should enter "after". Trying to track "this is really the same file" across
  # a rename would only complicate the sum without changing the result.
  changes="$(git diff --no-renames --name-status "$parent" "$full_sha" -- '*.kt' || true)"
  if [ -z "$changes" ]; then
    SKIPPED_COUNT=$((SKIPPED_COUNT + 1))
    continue
  fi

  commit_dir="$WORK_ROOT/${full_sha:0:12}"
  before_dir="$commit_dir/before"
  after_dir="$commit_dir/after"
  mkdir -p "$before_dir" "$after_dir"

  file_count=0
  while IFS=$'\t' read -r status path; do
    [ -z "$path" ] && continue
    file_count=$((file_count + 1))
    case "$status" in
    A)
      mkdir -p "$after_dir/$(dirname "$path")"
      git show "${full_sha}:${path}" >"$after_dir/$path"
      ;;
    D)
      mkdir -p "$before_dir/$(dirname "$path")"
      git show "${parent}:${path}" >"$before_dir/$path"
      ;;
    M | T)
      mkdir -p "$before_dir/$(dirname "$path")" "$after_dir/$(dirname "$path")"
      git show "${parent}:${path}" >"$before_dir/$path"
      git show "${full_sha}:${path}" >"$after_dir/$path"
      ;;
    *)
      echo "warning: unhandled diff status '$status' for '$path' at $full_sha - skipping this file." >&2
      ;;
    esac
  done <<<"$changes"

  before_loc=0
  before_mcc=0
  before_cog=0
  after_loc=0
  after_mcc=0
  after_cog=0
  measure_tree "$before_dir" before_loc before_mcc before_cog
  measure_tree "$after_dir" after_loc after_mcc after_cog

  echo "$full_sha,$file_count,$before_loc,$after_loc,$before_mcc,$after_mcc,$before_cog,$after_cog" >>"$CSV"

  TOTAL_BEFORE_LOC=$((TOTAL_BEFORE_LOC + before_loc))
  TOTAL_AFTER_LOC=$((TOTAL_AFTER_LOC + after_loc))
  TOTAL_BEFORE_MCC=$((TOTAL_BEFORE_MCC + before_mcc))
  TOTAL_AFTER_MCC=$((TOTAL_AFTER_MCC + after_mcc))
  TOTAL_BEFORE_COG=$((TOTAL_BEFORE_COG + before_cog))
  TOTAL_AFTER_COG=$((TOTAL_AFTER_COG + after_cog))
  COMMIT_COUNT=$((COMMIT_COUNT + 1))

  # Free space as we go - the CSV row already has everything this commit contributed.
  rm -rf "$commit_dir"
done <"$COMMITS_FILE"

if [ "$COMMIT_COUNT" -eq 0 ]; then
  echo "error: no commit in $COMMITS_FILE produced a measurable .kt diff." >&2
  exit 1
fi

printf '\n=== Project complexity delta (%d commits measured, %d skipped: no .kt changes) ===\n' \
  "$COMMIT_COUNT" "$SKIPPED_COUNT"
printf '%-28s %12s %12s %12s\n' "Metric" "Before" "After" "Delta"
printf '%-28s %12s %12s %+12d\n' "LOC" "$TOTAL_BEFORE_LOC" "$TOTAL_AFTER_LOC" "$((TOTAL_AFTER_LOC - TOTAL_BEFORE_LOC))"
printf '%-28s %12s %12s %+12d\n' "Cyclomatic complexity (mcc)" "$TOTAL_BEFORE_MCC" "$TOTAL_AFTER_MCC" "$((TOTAL_AFTER_MCC - TOTAL_BEFORE_MCC))"
printf '%-28s %12s %12s %+12d\n' "Cognitive complexity" "$TOTAL_BEFORE_COG" "$TOTAL_AFTER_COG" "$((TOTAL_AFTER_COG - TOTAL_BEFORE_COG))"

echo
echo "Note: Before/After are the sum of each commit's own pre/post state, not one snapshot -"
echo "only the Delta column is meaningful as this project's own contribution (see header comment)."
echo
echo "Per-commit breakdown: $CSV"
