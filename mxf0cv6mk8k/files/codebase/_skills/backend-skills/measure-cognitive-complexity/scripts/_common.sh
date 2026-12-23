#!/usr/bin/env bash
# Shared setup for measure-cognitive-complexity scripts. Not executable on its own -
# sourced by measure_complexity.sh and measure_project_complexity.sh.

resolve_repo_root() {
  git rev-parse --show-toplevel
}

# Always the CURRENT (HEAD) copy - see SKILL.md's "Config note" section for why: a fair
# before/after comparison needs one fixed rule config on both sides, and older refs may not
# even contain this file.
resolve_config() {
  local repo_root="$1"
  local config="$repo_root/complexity.detekt.yaml"
  if [ ! -f "$config" ]; then
    echo "error: $config not found. Run from a checkout that has it on HEAD." >&2
    exit 1
  fi
  echo "$config"
}

# Downloads (once, cached) the exact dev.detekt:detekt-cli version pinned in MODULE.bazel, read
# dynamically so this tracks the pin instead of drifting from it.
resolve_detekt_jar() {
  local repo_root="$1"
  local url
  url="$(grep -A3 'name = "detekt_cli"' "$repo_root/MODULE.bazel" | grep -oE 'https://[^"]+\.jar' | head -1)"
  if [ -z "$url" ]; then
    echo "error: could not find the pinned detekt_cli download URL in MODULE.bazel." >&2
    exit 1
  fi

  local cache_dir="${TMPDIR:-/tmp}/measure-cognitive-complexity-cache"
  mkdir -p "$cache_dir"
  local jar_path
  jar_path="$cache_dir/$(basename "$url")"
  if [ ! -f "$jar_path" ]; then
    echo "Downloading pinned Detekt CLI ($url)..." >&2
    # Unique per-invocation temp path (mktemp, not a fixed "$jar_path.tmp"): two concurrent
    # first runs racing on the same fixed name could overwrite each other's in-progress
    # download or mv a partially-written file into place. Only a fully downloaded file - one
    # curl's own - ever gets renamed onto jar_path.
    local tmp_path
    tmp_path="$(mktemp "$jar_path.XXXXXX")"
    curl -fsSL "$url" -o "$tmp_path"
    mv "$tmp_path" "$jar_path"
  fi
  echo "$jar_path"
}

# Pulls one numeric metric out of a Detekt console log's "Complexity Report:" block, e.g.
# extract_metric log.txt 'cognitive complexity' -> the number preceding that label. Matches
# `label` as a literal substring (grep -F, not a regex) since several labels contain
# parentheses, e.g. "lines of code (loc)".
extract_metric() {
  local log="$1" label="$2"
  # `|| true`: under `set -e -o pipefail`, a label the report doesn't (yet, or anymore) contain
  # would otherwise abort the whole script instead of letting the caller fall back to 0.
  grep -F -- "$label" "$log" | grep -oE '[0-9][0-9,]*' | head -1 | tr -d ',' || true
}
