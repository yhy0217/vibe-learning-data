#!/usr/bin/env python3
"""Pre-warm the ~/.specs/repos/ cache by cloning or refreshing Faire repos.

Reads repo registry from plugins/sdd/config.json (two dirs up from this script).
Clones missing repos as shallow blobless clones; refreshes stale ones (>= STALE_DAYS).
Prints one status line per repo so the caller can announce cache freshness.

Exit 0 always — cache warming is best-effort and must not block spec-init.
"""

import json
import os
import subprocess  # nosec B404
import sys
import time
from pathlib import Path

STALE_DAYS = 7
STALE_SECS = STALE_DAYS * 86400


def load_config(script_dir: Path) -> dict:
    config_path = script_dir.parent.parent.parent / "config.json"
    with open(config_path) as f:
        return json.load(f)


def last_fetch_age_days(cache_path: Path) -> float | None:
    """Return age of last fetch in days, or None if unavailable."""
    result = subprocess.run(  # nosec B603, B607
        ["git", "-C", str(cache_path), "log", "-1", "--format=%ct", "FETCH_HEAD"],
        capture_output=True,
        text=True,
    )
    ts = result.stdout.strip()
    if not ts:
        return None
    return (time.time() - int(ts)) / 86400


def clone_repo(github_slug: str, cache_path: Path) -> None:
    subprocess.Popen(  # nosec B603, B607
        [
            "gh",
            "repo",
            "clone",
            github_slug,
            str(cache_path),
            "--",
            "--depth",
            "1",
            "--filter=blob:none",
        ],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )


def refresh_repo(cache_path: Path) -> None:
    subprocess.Popen(  # nosec B603, B607
        ["git", "-C", str(cache_path), "fetch", "origin", "--depth", "1"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )


def main() -> None:
    script_dir = Path(__file__).parent

    try:
        config = load_config(script_dir)
    except (FileNotFoundError, json.JSONDecodeError) as e:
        print(f"prewarm-repo-cache: could not load config: {e}", file=sys.stderr)
        return

    repos = config.get("repos", {})
    if not repos:
        return

    print("🔄 Repo cache update (background):")

    for name, meta in repos.items():
        github_slug = meta.get("github", "")
        raw_cache = meta.get("cache", f"~/.specs/repos/{name}")
        cache_path = Path(os.path.expanduser(raw_cache))

        if not cache_path.exists():
            clone_repo(github_slug, cache_path)
            print(f"   {name:<20} → cloning {github_slug} (new)")
        else:
            age = last_fetch_age_days(cache_path)
            if age is None or age >= STALE_DAYS:
                refresh_repo(cache_path)
                age_str = f"{age:.0f} days old" if age is not None else "unknown age"
                print(f"   {name:<20} → refreshing ({age_str})")
            else:
                print(f"   {name:<20} → skipped ({age:.0f} days old, fresh)")

    print()
    print("Cache will be ready for /spec-explore.")


if __name__ == "__main__":
    main()
