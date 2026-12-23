#!/usr/bin/env python3
r"""
filter_generated_files.py — Split a PR's changed files into reviewable vs generated.

The Code Review Orchestrator must never *assess generated code for correctness*,
while still letting reviewer sub-agents *open* generated files for context. This
script is the deterministic gate that makes that split: it reads the full
`changed_files.txt` and classifies each path as either reviewable (hand-authored
source the reviewers walk and may emit findings on) or generated (codegen output,
lockfiles, vendored third-party — context-only, never assessed).

Detection has two layers:

  1. `git check-attr` — a file is generated if git resolves either
     `linguist-generated` or `linguist-vendored` to a truthy value for it. This is
     the same signal GitHub uses to collapse files in diffs, and delegating to git
     means we inherit its exact `.gitattributes` semantics: root + nested files,
     pattern anchoring, and last-match-wins precedence (including explicit unsets).
     It is also fast — one subprocess that reads `.gitattributes`, with no
     work-tree walk. Each repo already owns its own list.

     Attributes are read from the PR's **base** revision (`--source=<base_sha>`),
     not the checked-out head, so a PR cannot mark its own changed files generated
     to dodge review. The base tree is fetched on demand if it isn't local (PR
     checkouts fetch only the head); if the base is genuinely unreachable we log
     and fall back to the head revision rather than crash.
  2. A built-in fallback (see `FALLBACK_*`) for universal lockfiles and well-known
     vendored directories a repo may not have marked. Only consulted for files git
     left unspecified, so a repo's `.gitattributes` always wins.

Usage:
    python3 filter_generated_files.py --changed-files <path> --repo-dir <path> \
                                      --reviewable-out <path> --generated-out <path> \
                                      --diff <path> --trimmed-diff-out <path>

Outputs (the two file lists are lexically sorted, newline-delimited, one
repo-relative path per line, matching the `changed_files.txt` format; an empty
list yields an empty file):
  --reviewable-out  hand-authored files the reviewers should assess
  --generated-out   generated/vendored files, surfaced to reviewers as context-only
  --trimmed-diff-out
                    a copy of `--diff` without the hash, integrity and
                    download-URL lines of generated `uv.lock`, `poetry.lock` and
                    `yarn.lock` hunks (see `LOCKFILE_HASH_LINE_PATTERNS`). A
                    lockfile hunk that loses lines is split at each left-out run,
                    so every remaining line keeps its line numbers. Every other
                    file section is byte-identical to `--diff`.

A JSON summary is printed to stdout:
    {"reviewable_count": N, "generated_count": K, "lockfile_hash_lines_omitted": L}

`changed_files.txt` and `pr.diff` are left untouched — they remain the canonical
full artifacts for context and debugging.

Exit codes:
    0 — Success.
    1 — Fatal error: invalid arguments, unreadable changed-files list, or I/O error.
"""

from __future__ import annotations

import argparse
import json
import logging
import re
import shutil
import subprocess  # nosec B404
import sys
from dataclasses import dataclass, field
from pathlib import Path, PurePosixPath

from repo_paths import normalize_diff_path, normalize_path

logger = logging.getLogger(__name__)

# `.gitattributes` attributes that mark a path as not-hand-authored. A file is
# generated when git resolves either to a truthy value.
_GENERATED_ATTRS = ("linguist-generated", "linguist-vendored")
# git check-attr emits these values when the attribute is "on": `attr` → "set",
# `attr=true` → "true". An explicit *off* (`-attr` → "unset", `attr=false` →
# "false") is a deliberate repo override that must beat the built-in fallback.
_TRUTHY_ATTR_VALUES = frozenset({"set", "true"})
_FALSEY_ATTR_VALUES = frozenset({"unset", "false"})

# Fallback layer (only consulted when git leaves a path unspecified): universal
# lockfiles and well-known vendored trees a repo may not have marked.
FALLBACK_LOCKFILE_NAMES = frozenset(
    {
        "yarn.lock",
        "package-lock.json",
        "pnpm-lock.yaml",
        "Podfile.lock",
        "Package.resolved",
        "maven_install.json",
        "MODULE.bazel.lock",
    }
)
FALLBACK_LOCKFILE_SUFFIX = ".lock"
FALLBACK_VENDORED_DIRS = frozenset(
    {"node_modules", "vendor", "third_party", "Carthage", "Pods", "protos-vendor"}
)

# uv.lock `sdist = { ... }` / `wheels` entries and poetry.lock `files` entries.
_TOML_ARTIFACT_KEY_VALUE = r'(?:url|file|path|hash|size|upload-time) = (?:"[^"]*"|\d+)'
_TOML_ARTIFACT_ENTRY = re.compile(
    rf'\s*(?:sdist = )?\{{(?=.*\bhash = ") ?{_TOML_ARTIFACT_KEY_VALUE}'
    rf"(?:, {_TOML_ARTIFACT_KEY_VALUE})* ?\}},?\s*"
)
_POETRY_CONTENT_HASH = re.compile(r'content-hash = "[0-9a-f]+"\s*')
# Yarn 1 lockfiles.
_YARN_INTEGRITY = re.compile(r"  integrity (?:sha\d+-[A-Za-z0-9+/=]+ ?)+\s*")
_YARN_REGISTRY_RESOLVED = re.compile(
    r'  resolved "[^"\s]+/-/[^"\s/]+\.tgz(?:#[0-9a-f]+)?"\s*'
)
# Yarn 2+ (Berry) lockfiles.
_YARN_CHECKSUM = re.compile(r"  checksum: (?:[0-9a-z]+/)?[0-9a-f]+\s*")

# Per lockfile name, the diff-line contents left out of generated lockfile hunks
# in `--trimmed-diff-out`.
LOCKFILE_HASH_LINE_PATTERNS: dict[str, tuple[re.Pattern[str], ...]] = {
    "uv.lock": (_TOML_ARTIFACT_ENTRY,),
    "poetry.lock": (_TOML_ARTIFACT_ENTRY, _POETRY_CONTENT_HASH),
    "yarn.lock": (_YARN_INTEGRITY, _YARN_REGISTRY_RESOLVED, _YARN_CHECKSUM),
}

_HUNK_HEADER_RE = re.compile(r"@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@(.*)")


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def is_fallback_generated(path: str) -> bool:
    """True if `path` is a universal lockfile or sits under a known vendored dir.

    Pure stdlib — no globs. Only meaningful for paths git left unspecified.
    """
    parts = PurePosixPath(path).parts
    if not parts:
        return False
    name = parts[-1]
    if name in FALLBACK_LOCKFILE_NAMES or name.endswith(FALLBACK_LOCKFILE_SUFFIX):
        return True
    return any(segment in FALLBACK_VENDORED_DIRS for segment in parts[:-1])


def _run_check_attr(
    repo_dir: Path, paths: list[str], source: str | None
) -> subprocess.CompletedProcess[str]:
    """Run `git check-attr` for both generated attrs, optionally against a tree-ish.

    `-z` makes both the stdin path list and the output NUL-delimited, which is
    robust to paths containing spaces or colons. Raises on a non-zero exit.
    """
    cmd = ["git", "-C", str(repo_dir), "check-attr"]
    if source:
        cmd.append(f"--source={source}")
    cmd += ["-z", "--stdin", *_GENERATED_ATTRS]
    return subprocess.run(  # nosec B603 B607
        cmd,
        input="\0".join(paths) + "\0",
        text=True,
        capture_output=True,
        check=True,
    )


def _ensure_source_present(repo_dir: Path, source: str) -> None:
    """Fetch `source` when its commit object is not available locally.

    `git check-attr --source=<missing-sha>` can exit successfully while reporting
    every attribute as unspecified, so its exit code cannot detect this case.
    """
    present = subprocess.run(  # nosec B603 B607
        ["git", "-C", str(repo_dir), "cat-file", "-e", f"{source}^{{commit}}"],
        check=False,
        text=True,
        capture_output=True,
    )
    if present.returncode == 0:
        return

    subprocess.run(  # nosec B603 B607
        ["git", "-C", str(repo_dir), "fetch", "--quiet", "origin", source],
        check=True,
        text=True,
        capture_output=True,
    )


def _parse_check_attr_output(stdout: str) -> dict[str, bool]:
    """Parse NUL-delimited (path, attr, value) triples into per-path verdicts.

    A truthy value on either attribute wins over a falsey one; paths git left
    fully unspecified are omitted so callers defer to the fallback layer.
    """
    tokens = stdout.split("\0")
    truthy: set[str] = set()
    falsey: set[str] = set()
    for i in range(0, len(tokens) - 2, 3):
        path, _attr, value = tokens[i], tokens[i + 1], tokens[i + 2]
        key = normalize_path(path)
        if value in _TRUTHY_ATTR_VALUES:
            truthy.add(key)
        elif value in _FALSEY_ATTR_VALUES:
            falsey.add(key)
    return {key: True for key in truthy} | {key: False for key in falsey - truthy}


def gitattributes_verdicts(
    repo_dir: Path, paths: list[str], *, source: str | None = None
) -> dict[str, bool]:
    """Explicit git `.gitattributes` verdicts per path.

    Maps a normalized repo-relative path to `True` (git marks it
    generated/vendored) or `False` (git *explicitly* un-marks it — a deliberate
    repo override). Paths git leaves fully unspecified are omitted so callers fall
    back to the heuristic layer.

    When `source` (a tree-ish, normally the PR base SHA) is given, attributes are
    read from that revision instead of the working tree, so a PR cannot suppress
    review of its own files by editing `.gitattributes`. If the base object is not
    present locally it is fetched once; if it is still unreachable we fall back to
    the working-tree (head) revision. Returns an empty map — deferring entirely to
    the fallback layer — only if git is unavailable or `repo_dir` is not a git repo,
    so the pipeline never crashes on this stage.
    """
    if not paths:
        return {}

    try:
        if source:
            _ensure_source_present(repo_dir, source)
        result = _run_check_attr(repo_dir, paths, source)
    except (OSError, subprocess.CalledProcessError):
        if source:
            try:
                result = _run_check_attr(repo_dir, paths, None)
            except (OSError, subprocess.CalledProcessError):
                logger.warning(
                    "git check-attr failed in %s; falling back to "
                    "lockfile/vendored heuristics only",
                    repo_dir,
                    exc_info=True,
                )
                return {}
            logger.warning(
                "Could not read .gitattributes from base %s in %s; "
                "falling back to the checked-out (head) revision",
                source,
                repo_dir,
                exc_info=True,
            )
        else:
            logger.warning(
                "git check-attr failed in %s; falling back to "
                "lockfile/vendored heuristics only",
                repo_dir,
                exc_info=True,
            )
            return {}

    return _parse_check_attr_output(result.stdout)


def classify(
    changed_files: list[str], repo_dir: Path, *, source: str | None = None
) -> tuple[list[str], list[str]]:
    """Split changed files into (reviewable, generated), both lexically sorted.

    Precedence: an explicit `.gitattributes` verdict always wins (including an
    explicit un-mark, which keeps a file reviewable even if the heuristic fallback
    would otherwise flag it); only paths git left unspecified consult the fallback.
    `source` selects the revision whose `.gitattributes` are consulted (see
    `gitattributes_verdicts`).
    """
    verdicts = gitattributes_verdicts(repo_dir, changed_files, source=source)

    reviewable: list[str] = []
    generated: list[str] = []
    for path in changed_files:
        verdict = verdicts.get(normalize_path(path))
        if verdict is True:
            generated.append(path)
        elif verdict is False:
            reviewable.append(path)  # explicit repo override beats the fallback
        elif is_fallback_generated(path):
            generated.append(path)
        else:
            reviewable.append(path)
    return sorted(reviewable), sorted(generated)


@dataclass
class _SubHunk:
    """A run of kept hunk lines and the pre-/post-image line its first line is at."""

    old_start: int
    new_start: int
    lines: list[str] = field(default_factory=list)

    def header(self, section_heading: str) -> str:
        old_count = sum(1 for line in self.lines if line.startswith((" ", "-")))
        new_count = sum(1 for line in self.lines if line.startswith((" ", "+")))
        # A side with no lines names the line before the hunk.
        old_start = self.old_start if old_count else self.old_start - 1
        new_start = self.new_start if new_count else self.new_start - 1
        return (
            f"@@ -{old_start},{old_count} +{new_start},{new_count} @@{section_heading}"
        )


def _hunk_count(value: str | None) -> int:
    return 1 if value is None else int(value)


def _section_path(lines: list[str], start: int) -> str | None:
    """Repo-relative path of the file section whose `diff --git` line is `lines[start]`."""
    old_path: str | None = None
    for index in range(start + 1, len(lines)):
        line = lines[index]
        if line.startswith(("diff --git ", "@@ ")):
            break
        if line.startswith("+++ ") and line[4:].strip() != "/dev/null":
            return normalize_diff_path(line[4:])
        if line.startswith("--- ") and line[4:].strip() != "/dev/null":
            old_path = normalize_diff_path(line[4:]).removeprefix("a/")
    return old_path


def _hash_line_patterns(
    path: str | None, generated_paths: set[str]
) -> tuple[re.Pattern[str], ...]:
    if path is None or path not in generated_paths:
        return ()
    return LOCKFILE_HASH_LINE_PATTERNS.get(PurePosixPath(path).name, ())


def _hunk_body_end(lines: list[str], start: int, old_count: int, new_count: int) -> int:
    """Index just past the hunk body that starts at `lines[start]`."""
    index = start
    while index < len(lines) and (old_count > 0 or new_count > 0):
        tag = lines[index][:1]
        if tag == " ":
            old_count -= 1
            new_count -= 1
        elif tag == "-":
            old_count -= 1
        elif tag == "+":
            new_count -= 1
        elif tag != "\\":
            break
        index += 1
    if index < len(lines) and lines[index].startswith("\\"):
        index += 1
    return index


def _rewrite_hunk(
    header: re.Match[str], body: list[str], patterns: tuple[re.Pattern[str], ...]
) -> tuple[list[str], int]:
    """Hunk lines without the lines matching `patterns`, and how many were left out.

    Returns the hunk unchanged when no line matches.
    """
    old_count = _hunk_count(header.group(2))
    new_count = _hunk_count(header.group(4))
    old_position = int(header.group(1)) + (0 if old_count else 1)
    new_position = int(header.group(3)) + (0 if new_count else 1)

    sub_hunks: list[_SubHunk] = []
    current: _SubHunk | None = None
    omitted = 0
    previous_omitted = False
    for line in body:
        if line.startswith("\\"):
            if current is not None and not previous_omitted:
                current.lines.append(line)
            continue
        previous_omitted = any(pattern.fullmatch(line[1:]) for pattern in patterns)
        if previous_omitted:
            omitted += 1
            current = None
        else:
            if current is None:
                current = _SubHunk(old_position, new_position)
                sub_hunks.append(current)
            current.lines.append(line)
        if line.startswith((" ", "-")):
            old_position += 1
        if line.startswith((" ", "+")):
            new_position += 1

    if not omitted:
        return [header.string, *body], 0
    rewritten: list[str] = []
    for index, sub_hunk in enumerate(sub_hunks):
        rewritten.append(sub_hunk.header(header.group(5) if index == 0 else ""))
        rewritten.extend(sub_hunk.lines)
    return rewritten, omitted


def omit_lockfile_hash_lines(diff_text: str, generated: list[str]) -> tuple[str, int]:
    """Copy of `diff_text` without generated lockfile hash lines, and their count.

    Only file sections whose path is in `generated` and whose file name is a key
    of `LOCKFILE_HASH_LINE_PATTERNS` change; every other line is copied as is.
    """
    generated_paths = {normalize_path(path) for path in generated}
    lines = diff_text.split("\n")
    out: list[str] = []
    omitted_total = 0
    patterns: tuple[re.Pattern[str], ...] = ()
    index = 0
    while index < len(lines):
        line = lines[index]
        if line.startswith("diff --git "):
            patterns = _hash_line_patterns(_section_path(lines, index), generated_paths)
        header = _HUNK_HEADER_RE.fullmatch(line) if patterns else None
        if header is None:
            out.append(line)
            index += 1
            continue
        body_end = _hunk_body_end(
            lines,
            index + 1,
            _hunk_count(header.group(2)),
            _hunk_count(header.group(4)),
        )
        rewritten, omitted = _rewrite_hunk(
            header, lines[index + 1 : body_end], patterns
        )
        out.extend(rewritten)
        omitted_total += omitted
        index = body_end
    return "\n".join(out), omitted_total


def _read_changed_files(path: Path) -> list[str]:
    return [
        normalized
        for line in path.read_text(encoding="utf-8").splitlines()
        if (normalized := normalize_path(line))
    ]


def _write_lines(path: Path, lines: list[str]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    body = "\n".join(lines)
    path.write_text(body + "\n" if body else "", encoding="utf-8")


def _write_trimmed_diff(diff_path: Path, out_path: Path, generated: list[str]) -> int:
    """Write `diff_path` without generated lockfile hash lines to `out_path`; return their count.

    On any error, writes an unchanged copy of `diff_path` instead and returns 0.
    An error from that copy is raised.
    """
    try:
        # surrogateescape round-trips bytes that are not valid UTF-8 unchanged.
        diff_text = diff_path.read_bytes().decode("utf-8", errors="surrogateescape")
        trimmed, omitted = omit_lockfile_hash_lines(diff_text, generated)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_bytes(trimmed.encode("utf-8", errors="surrogateescape"))
    except Exception:
        logger.warning(
            "Could not leave lockfile hash lines out of %s; copying it unchanged",
            diff_path,
            exc_info=True,
        )
        out_path.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(diff_path, out_path)
        return 0
    logger.info("Left %d lockfile hash lines out of %s", omitted, out_path)
    return omitted


def _read_base_sha(summary_path: Path | None) -> str | None:
    """Read `base_sha` from a `pr_summary.json` (written in both PR and SHA mode).

    Returns None when no summary is provided/readable or `base_sha` is absent, in
    which case classification reads the working-tree (head) revision.
    """
    if summary_path is None or not summary_path.is_file():
        return None
    try:
        data = json.loads(summary_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        logger.warning("Could not read base_sha from %s", summary_path, exc_info=True)
        return None
    base_sha = data.get("base_sha") if isinstance(data, dict) else None
    return base_sha if isinstance(base_sha, str) and base_sha.strip() else None


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--changed-files", required=True, type=Path)
    parser.add_argument("--repo-dir", required=True, type=Path)
    parser.add_argument("--reviewable-out", required=True, type=Path)
    parser.add_argument("--generated-out", required=True, type=Path)
    parser.add_argument("--diff", required=True, type=Path)
    parser.add_argument("--trimmed-diff-out", required=True, type=Path)
    parser.add_argument(
        "--summary",
        required=False,
        type=Path,
        default=None,
        help=(
            "Optional pr_summary.json; its `base_sha` selects the revision whose "
            ".gitattributes are read (so a PR can't suppress its own files). "
            "Omitted/unreadable → read the checked-out (head) revision."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    changed_files_path: Path = args.changed_files
    repo_dir: Path = args.repo_dir

    if not changed_files_path.is_file():
        logger.error("Changed files path is not a file: %s", changed_files_path)
        return 1
    if not repo_dir.is_dir():
        logger.error("Repo dir is not a directory: %s", repo_dir)
        return 1

    try:
        changed_files = _read_changed_files(changed_files_path)
        base_sha = _read_base_sha(args.summary)
        logger.info(
            "Classifying generated files using %s revision",
            f"base {base_sha}" if base_sha else "working-tree (head)",
        )
        reviewable, generated = classify(changed_files, repo_dir, source=base_sha)
        _write_lines(args.reviewable_out, reviewable)
        _write_lines(args.generated_out, generated)
    except OSError:
        logger.exception("Fatal I/O error during generated-file filtering")
        return 1
    except Exception:
        logger.exception("Unexpected fatal error during generated-file filtering")
        return 1

    try:
        hash_lines_omitted = _write_trimmed_diff(
            args.diff, args.trimmed_diff_out, generated
        )
    except OSError:
        logger.exception("Could not write %s", args.trimmed_diff_out)
        return 1

    print(
        json.dumps(
            {
                "reviewable_count": len(reviewable),
                "generated_count": len(generated),
                "lockfile_hash_lines_omitted": hash_lines_omitted,
            }
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
