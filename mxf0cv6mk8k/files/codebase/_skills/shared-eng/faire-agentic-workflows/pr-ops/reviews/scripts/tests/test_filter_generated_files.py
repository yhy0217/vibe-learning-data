"""Tests for filter_generated_files.py."""

from __future__ import annotations

import io
import json
import re
import subprocess
from contextlib import redirect_stdout
from pathlib import Path

import filter_generated_files as fgf
import pytest


def _git_repo(tmp_path: Path, gitattributes: dict[str, str] | None = None) -> Path:
    """Build a real git repo with optional `.gitattributes` files.

    `gitattributes` maps a directory (relative to repo root, "" for root) to the
    contents of the `.gitattributes` placed there. Files are staged so
    `git check-attr` resolves them deterministically.
    """
    repo = tmp_path / "repo"
    repo.mkdir()
    subprocess.run(["git", "init", "-q", str(repo)], check=True)
    for reldir, contents in (gitattributes or {}).items():
        d = repo / reldir if reldir else repo
        d.mkdir(parents=True, exist_ok=True)
        (d / ".gitattributes").write_text(contents, encoding="utf-8")
    subprocess.run(["git", "-C", str(repo), "add", "-A"], check=True)
    return repo


# --- fallback layer (pure stdlib, no git) ----------------------------------------


def test_fallback_lockfiles() -> None:
    assert fgf.is_fallback_generated("yarn.lock")
    assert fgf.is_fallback_generated("ios/Package.resolved")
    assert fgf.is_fallback_generated("MODULE.bazel.lock")
    assert fgf.is_fallback_generated("some/dir/foo.lock")
    assert not fgf.is_fallback_generated("src/main.kt")


def test_fallback_vendored_directories() -> None:
    assert fgf.is_fallback_generated("frontend/node_modules/pkg/index.js")
    assert fgf.is_fallback_generated("vendor/lib/foo.go")
    assert fgf.is_fallback_generated("Carthage/Build/foo.swift")
    assert fgf.is_fallback_generated("Pods/foo.swift")
    assert fgf.is_fallback_generated("protos/protos-vendor/k8s/foo.proto")
    assert not fgf.is_fallback_generated("src/protos/foo.proto")


# --- gitattributes via git check-attr --------------------------------------------


def test_gitattributes_root_and_nested_markers(tmp_path: Path) -> None:
    repo = _git_repo(
        tmp_path,
        {
            "": "yarn.lock linguist-generated=true\n"
            "**/__generated__/** linguist-generated=true\n",
            # email-template style: a nested .gitattributes marking specific files.
            "templates": "order.html linguist-generated\n",
        },
    )

    verdicts = fgf.gitattributes_verdicts(
        repo,
        [
            "yarn.lock",
            "src/__generated__/api.ts",
            "templates/order.html",
            "templates/hand_written.html",
            "src/a.ts",
        ],
    )

    # Marked paths resolve True; unspecified paths are omitted (defer to fallback).
    assert verdicts == {
        "yarn.lock": True,
        "src/__generated__/api.ts": True,
        "templates/order.html": True,
    }


def test_gitattributes_matches_nonexistent_paths(tmp_path: Path) -> None:
    # check-attr matches patterns, not the work tree — deleted/new paths still resolve.
    repo = _git_repo(tmp_path, {"": "**/__generated__/** linguist-generated=true\n"})
    verdicts = fgf.gitattributes_verdicts(repo, ["src/__generated__/deleted.ts"])
    assert verdicts == {"src/__generated__/deleted.ts": True}


def test_explicit_unset_beats_fallback(tmp_path: Path) -> None:
    # A repo can un-mark a path the fallback would otherwise flag; git's
    # last-match-wins resolves it to an explicit False, which keeps it reviewable.
    repo = _git_repo(
        tmp_path,
        {"": "*.lock linguist-generated=true\nkeepme.lock -linguist-generated\n"},
    )

    verdicts = fgf.gitattributes_verdicts(repo, ["other.lock", "keepme.lock"])
    assert verdicts == {"other.lock": True, "keepme.lock": False}

    # And the override survives classify even though `keepme.lock` matches the
    # `.lock` fallback heuristic.
    reviewable, generated = fgf.classify(["other.lock", "keepme.lock"], repo)
    assert reviewable == ["keepme.lock"]
    assert generated == ["other.lock"]


# --- base-revision attributes (PR can't suppress its own files) ------------------


def _commit_all(repo: Path, message: str) -> str:
    """Stage everything and commit; return the new HEAD sha."""
    subprocess.run(["git", "-C", str(repo), "add", "-A"], check=True)
    subprocess.run(
        [
            "git",
            "-C",
            str(repo),
            "-c",
            "user.email=test@example.com",
            "-c",
            "user.name=test",
            "commit",
            "-q",
            "-m",
            message,
        ],
        check=True,
    )
    return subprocess.run(
        ["git", "-C", str(repo), "rev-parse", "HEAD"],
        check=True,
        text=True,
        capture_output=True,
    ).stdout.strip()


def test_attributes_read_from_base_not_head(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    subprocess.run(["git", "init", "-q", str(repo)], check=True)
    # Base revision marks nothing generated.
    (repo / ".gitattributes").write_text("", encoding="utf-8")
    (repo / "src").mkdir()
    (repo / "src" / "a.kt").write_text("x\n", encoding="utf-8")
    base_sha = _commit_all(repo, "base")
    # Head tries to hide its own source from review.
    (repo / ".gitattributes").write_text(
        "src/** linguist-generated=true\n", encoding="utf-8"
    )
    _commit_all(repo, "head marks src generated")

    # Base source: the head marking is ignored, so src stays reviewable.
    reviewable, generated = fgf.classify(["src/a.kt"], repo, source=base_sha)
    assert reviewable == ["src/a.kt"]
    assert generated == []

    # Head (no source) would honor the marking — demonstrates the difference.
    _reviewable_head, generated_head = fgf.classify(["src/a.kt"], repo)
    assert generated_head == ["src/a.kt"]


def test_missing_base_is_fetched_before_checking_attributes(tmp_path: Path) -> None:
    remote = tmp_path / "remote"
    remote.mkdir()
    subprocess.run(["git", "init", "-q", str(remote)], check=True)
    (remote / ".gitattributes").write_text(
        "packages/*/*-api/src/** linguist-generated=true\n", encoding="utf-8"
    )
    base_sha = _commit_all(remote, "base marks api sources generated")

    repo = tmp_path / "repo"
    repo.mkdir()
    subprocess.run(["git", "init", "-q", str(repo)], check=True)
    (repo / "README.md").write_text("local head\n", encoding="utf-8")
    head_sha = _commit_all(repo, "local head")
    subprocess.run(
        ["git", "-C", str(repo), "remote", "add", "origin", str(remote)],
        check=True,
    )

    generated_path = "packages/web-api/web-api/src/indigofair/data/IUserEvent.ts"
    assert (
        subprocess.run(
            ["git", "-C", str(repo), "cat-file", "-e", f"{base_sha}^{{commit}}"],
            check=False,
            capture_output=True,
        ).returncode
        != 0
    )

    verdicts = fgf.gitattributes_verdicts(repo, [generated_path], source=base_sha)

    assert verdicts == {generated_path: True}
    subprocess.run(
        ["git", "-C", str(repo), "cat-file", "-e", f"{base_sha}^{{commit}}"],
        check=True,
        capture_output=True,
    )
    assert (
        subprocess.run(
            ["git", "-C", str(repo), "rev-parse", "HEAD"],
            check=True,
            text=True,
            capture_output=True,
        ).stdout.strip()
        == head_sha
    )


def test_unreachable_base_falls_back_to_head(tmp_path: Path) -> None:
    # A bogus source can't be resolved or fetched (no `origin`), so verdicts
    # degrade to the head revision rather than crashing.
    repo = _git_repo(tmp_path, {"": "x.gen linguist-generated=true\n"})
    verdicts = fgf.gitattributes_verdicts(repo, ["x.gen"], source="0" * 40)
    assert verdicts == {"x.gen": True}


# --- classify (git + fallback combined) ------------------------------------------


def test_classify_combines_gitattributes_and_fallback(tmp_path: Path) -> None:
    repo = _git_repo(tmp_path, {"": "**/__generated__/** linguist-generated=true\n"})
    reviewable, generated = fgf.classify(
        [
            "src/b.ts",
            "src/__generated__/api.ts",  # gitattributes
            "src/a.ts",
            "yarn.lock",  # fallback lockfile
            "Pods/x.swift",  # fallback vendored
        ],
        repo,
    )

    assert reviewable == ["src/a.ts", "src/b.ts"]
    assert generated == ["Pods/x.swift", "src/__generated__/api.ts", "yarn.lock"]


def test_all_generated_pr_yields_empty_reviewable(tmp_path: Path) -> None:
    repo = _git_repo(tmp_path, {"": "**/__generated__/** linguist-generated=true\n"})
    reviewable, generated = fgf.classify(
        ["src/__generated__/api.ts", "yarn.lock", "Pods/foo.swift"], repo
    )

    assert reviewable == []
    assert generated == ["Pods/foo.swift", "src/__generated__/api.ts", "yarn.lock"]


# --- graceful degradation when git is unavailable --------------------------------


def test_non_git_repo_falls_back_to_heuristics(tmp_path: Path) -> None:
    plain = tmp_path / "plain"
    plain.mkdir()

    # git check-attr fails (not a repo) → empty map, no crash.
    assert fgf.gitattributes_verdicts(plain, ["yarn.lock", "src/a.kt"]) == {}

    # classify still works via the fallback layer.
    reviewable, generated = fgf.classify(["yarn.lock", "src/a.kt"], plain)
    assert reviewable == ["src/a.kt"]
    assert generated == ["yarn.lock"]


def test_empty_paths_skips_git(tmp_path: Path) -> None:
    repo = _git_repo(tmp_path, {"": "yarn.lock linguist-generated=true\n"})
    assert fgf.gitattributes_verdicts(repo, []) == {}


# --- main() / CLI ----------------------------------------------------------------


def _diff_args(tmp_path: Path, diff: bytes = b"") -> list[str]:
    diff_path = tmp_path / "pr.diff"
    diff_path.write_bytes(diff)
    return [
        "--diff",
        str(diff_path),
        "--trimmed-diff-out",
        str(tmp_path / "out" / "pr_trimmed.diff"),
    ]


def _run_main(
    repo: Path, tmp_path: Path, changed: list[str], diff: bytes = b""
) -> tuple[int, dict]:
    changed_path = tmp_path / "changed_files.txt"
    body = "\n".join(changed)
    changed_path.write_text(body + "\n" if body else "", encoding="utf-8")
    reviewable_out = tmp_path / "out" / "reviewable_files.txt"
    generated_out = tmp_path / "out" / "generated_files.txt"
    buf = io.StringIO()
    with redirect_stdout(buf):
        rc = fgf.main(
            [
                "--changed-files",
                str(changed_path),
                "--repo-dir",
                str(repo),
                "--reviewable-out",
                str(reviewable_out),
                "--generated-out",
                str(generated_out),
                *_diff_args(tmp_path, diff),
            ]
        )
    summary = json.loads(buf.getvalue().strip()) if rc == 0 else {}
    return rc, {
        "summary": summary,
        "reviewable": reviewable_out,
        "generated": generated_out,
        "trimmed_diff": tmp_path / "out" / "pr_trimmed.diff",
    }


def test_main_writes_split_artifacts_and_summary(tmp_path: Path) -> None:
    repo = _git_repo(tmp_path, {"": "**/build/generated/** linguist-generated=true\n"})
    rc, out = _run_main(
        repo, tmp_path, ["src/a.kt", "module/build/generated/Gen.kt", "yarn.lock"]
    )

    assert rc == 0
    assert out["summary"] == {
        "reviewable_count": 1,
        "generated_count": 2,
        "lockfile_hash_lines_omitted": 0,
    }
    assert out["reviewable"].read_text() == "src/a.kt\n"
    assert out["generated"].read_text() == "module/build/generated/Gen.kt\nyarn.lock\n"


def test_main_copies_diff_unchanged_when_hash_trimming_fails(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    def fail(*_args: object) -> tuple[str, int]:
        raise RuntimeError("trimming failed")

    monkeypatch.setattr(fgf, "omit_lockfile_hash_lines", fail)
    repo = _git_repo(tmp_path, {"": ""})
    diff = b"diff --git a/uv.lock b/uv.lock\n@@ -1,1 +1,1 @@\n-a\n+b\n"
    rc, out = _run_main(repo, tmp_path, ["src/a.kt", "uv.lock"], diff)

    assert rc == 0
    assert out["summary"]["lockfile_hash_lines_omitted"] == 0
    assert out["trimmed_diff"].read_bytes() == diff


def test_main_fails_when_fallback_copy_fails(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    def fail_trim(*_args: object) -> tuple[str, int]:
        raise RuntimeError("trimming failed")

    def fail_copy(*_args: object) -> None:
        raise OSError("copy failed")

    monkeypatch.setattr(fgf, "omit_lockfile_hash_lines", fail_trim)
    monkeypatch.setattr(fgf.shutil, "copyfile", fail_copy)
    repo = _git_repo(tmp_path, {"": ""})
    rc, _ = _run_main(repo, tmp_path, ["src/a.kt"], b"diff --git a/a b/a\n")

    assert rc == 1


def test_main_uses_base_sha_from_summary(tmp_path: Path) -> None:
    repo = tmp_path / "repo"
    repo.mkdir()
    subprocess.run(["git", "init", "-q", str(repo)], check=True)
    (repo / ".gitattributes").write_text("", encoding="utf-8")
    (repo / "gen.kt").write_text("x\n", encoding="utf-8")
    base_sha = _commit_all(repo, "base")
    (repo / ".gitattributes").write_text(
        "gen.kt linguist-generated=true\n", encoding="utf-8"
    )
    _commit_all(repo, "head marks gen.kt generated")

    summary = tmp_path / "pr_summary.json"
    summary.write_text(json.dumps({"base_sha": base_sha}), encoding="utf-8")
    changed = tmp_path / "changed_files.txt"
    changed.write_text("gen.kt\n", encoding="utf-8")
    reviewable_out = tmp_path / "out" / "reviewable_files.txt"
    generated_out = tmp_path / "out" / "generated_files.txt"

    rc = fgf.main(
        [
            "--changed-files",
            str(changed),
            "--repo-dir",
            str(repo),
            "--summary",
            str(summary),
            "--reviewable-out",
            str(reviewable_out),
            "--generated-out",
            str(generated_out),
            *_diff_args(tmp_path),
        ]
    )

    assert rc == 0
    # Base didn't mark gen.kt; the head marking is ignored, so it stays reviewable.
    assert reviewable_out.read_text() == "gen.kt\n"
    assert generated_out.read_text() == ""


def test_main_empty_changed_files_writes_empty_outputs(tmp_path: Path) -> None:
    repo = _git_repo(tmp_path)
    rc, out = _run_main(repo, tmp_path, [])

    assert rc == 0
    assert out["summary"] == {
        "reviewable_count": 0,
        "generated_count": 0,
        "lockfile_hash_lines_omitted": 0,
    }
    assert out["reviewable"].read_text() == ""
    assert out["generated"].read_text() == ""


def test_main_missing_changed_files_is_error(tmp_path: Path) -> None:
    repo = _git_repo(tmp_path)
    rc = fgf.main(
        [
            "--changed-files",
            str(tmp_path / "nope.txt"),
            "--repo-dir",
            str(repo),
            "--reviewable-out",
            str(tmp_path / "r.txt"),
            "--generated-out",
            str(tmp_path / "g.txt"),
            *_diff_args(tmp_path),
        ]
    )
    assert rc == 1


def test_main_missing_repo_dir_is_error(tmp_path: Path) -> None:
    changed = tmp_path / "changed.txt"
    changed.write_text("src/a.kt\n", encoding="utf-8")
    rc = fgf.main(
        [
            "--changed-files",
            str(changed),
            "--repo-dir",
            str(tmp_path / "missing"),
            "--reviewable-out",
            str(tmp_path / "r.txt"),
            "--generated-out",
            str(tmp_path / "g.txt"),
            *_diff_args(tmp_path),
        ]
    )
    assert rc == 1


# --- diff copy without lockfile hash lines ----------------------------------------


def _diff_lines(*lines: str) -> str:
    return "\n".join(lines) + "\n"


_UV_LOCK_SECTION = _diff_lines(
    "diff --git a/uv.lock b/uv.lock",
    "index 1111111..2222222 100644",
    "--- a/uv.lock",
    "+++ b/uv.lock",
    "@@ -10,12 +10,12 @@ wheels = [",
    " ",
    " [[package]]",
    ' name = "starlette"',
    '-version = "1.2.1"',
    '+version = "1.10.0"',
    ' source = { registry = "https://pypi.org/simple" }',
    " dependencies = [",
    '     { name = "anyio" },',
    " ]",
    '-sdist = { url = "https://files.example/starlette-1.2.1.tar.gz", hash = "sha256:aa", size = 2580846, upload-time = "2025-04-13T13:56:17.942Z" }',
    '+sdist = { url = "https://files.example/starlette-1.10.0.tar.gz", hash = "sha256:bb", size = 2580999, upload-time = "2025-09-13T13:56:17.942Z" }',
    " wheels = [",
    '-    { url = "https://files.example/starlette-1.2.1-py3-none-any.whl", hash = "sha256:cc", size = 72037, upload-time = "2025-04-13T13:56:16.000Z" },',
    '+    { url = "https://files.example/starlette-1.10.0-py3-none-any.whl", hash = "sha256:dd", size = 72100, upload-time = "2025-09-13T13:56:16.000Z" },',
    " ]",
)
_POETRY_LOCK_SECTION = _diff_lines(
    "diff --git a/services/api/poetry.lock b/services/api/poetry.lock",
    "index 3333333..4444444 100644",
    "--- a/services/api/poetry.lock",
    "+++ b/services/api/poetry.lock",
    '@@ -20,10 +20,10 @@ reference = "faire-pypi"',
    " ",
    " [[package]]",
    ' name = "starlette"',
    '-version = "1.2.1"',
    '+version = "1.10.0"',
    ' description = "The little ASGI library that shines."',
    " optional = false",
    " files = [",
    '-    {file = "starlette-1.2.1-py3-none-any.whl", hash = "sha256:aa"},',
    '-    {file = "starlette-1.2.1.tar.gz", hash = "sha256:bb"},',
    '+    {file = "starlette-1.10.0-py3-none-any.whl", hash = "sha256:cc"},',
    '+    {file = "starlette-1.10.0.tar.gz", hash = "sha256:dd"},',
    " ]",
    '@@ -900,4 +900,4 @@ python-versions = ">=3.13"',
    " [metadata]",
    ' lock-version = "2.1"',
    ' python-versions = ">=3.13"',
    '-content-hash = "aaaa1111"',
    '+content-hash = "bbbb2222"',
)
_YARN_BERRY_LOCK_SECTION = _diff_lines(
    "diff --git a/yarn.lock b/yarn.lock",
    "index 5555555..6666666 100644",
    "--- a/yarn.lock",
    "+++ b/yarn.lock",
    "@@ -38717,6 +38717,13 @@ __metadata:",
    "   languageName: node",
    "   linkType: hard",
    " ",
    '+"@simple-git/args-pathspec@npm:^1.0.3":',
    "+  version: 1.0.4",
    '+  resolution: "@simple-git/args-pathspec@npm:1.0.4"',
    "+  checksum: 10c0/f62c09daf6a17734",
    "+  languageName: node",
    "+  linkType: hard",
    "+",
    ' "@sinclair/typebox@npm:0.25.24":',
    "   version: 0.25.24",
    '   resolution: "@sinclair/typebox@npm:0.25.24"',
)
_YARN_V1_LOCK_SECTION = _diff_lines(
    "diff --git a/github-actions/yarn.lock b/github-actions/yarn.lock",
    "index 7777777..8888888 100644",
    "--- a/github-actions/yarn.lock",
    "+++ b/github-actions/yarn.lock",
    "@@ -2296,8 +2296,8 @@",
    " ",
    '-"@sanity/client@^8.16.0":',
    '-  version "8.16.0"',
    '-  resolved "https://registry.yarnpkg.com/@sanity/client/-/client-8.16.0.tgz#0123abcd"',
    "-  integrity sha512-AAAA==",
    '+"@sanity/client@^8.17.0":',
    '+  version "8.17.0"',
    '+  resolved "https://registry.yarnpkg.com/@sanity/client/-/client-8.17.0.tgz#4567ef01"',
    "+  integrity sha512-BBBB==",
    "   dependencies:",
    '     eventsource "^5.1.4"',
    '     get-it "^9.7.0"',
    "@@ -3000,4 +3000,4 @@",
    ' "forked-lib@github:faire/forked-lib":',
    '   version "1.0.0"',
    '-  resolved "https://codeload.github.com/faire/forked-lib/tar.gz/1111111111"',
    '+  resolved "https://codeload.github.com/faire/forked-lib/tar.gz/2222222222"',
    " ",
)
_GENERATED_LOCKFILE_DIFF = (
    _UV_LOCK_SECTION
    + _POETRY_LOCK_SECTION
    + _YARN_BERRY_LOCK_SECTION
    + _YARN_V1_LOCK_SECTION
)
_GENERATED_LOCKFILES = [
    "uv.lock",
    "services/api/poetry.lock",
    "yarn.lock",
    "github-actions/yarn.lock",
]


def _diff_sections(diff: bytes) -> dict[bytes, bytes]:
    """File sections of a diff, keyed by their `diff --git` line."""
    sections = re.split(rb"(?m)^(?=diff --git )", diff)
    return {
        section.split(b"\n", 1)[0]: section
        for section in sections
        if section.startswith(b"diff --git ")
    }


def _hunk_lines(diff: str) -> dict[tuple[str, str, int], str]:
    """(file section, side, line number) to line text, numbered from hunk headers."""
    numbered: dict[tuple[str, str, int], str] = {}
    section = ""
    in_hunk = False
    old_line = new_line = 0
    for line in diff.split("\n"):
        if line.startswith("diff --git "):
            section = line
            in_hunk = False
            continue
        header = re.match(r"@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@", line)
        if header:
            in_hunk = True
            old_line = int(header.group(1)) + (1 if header.group(2) == "0" else 0)
            new_line = int(header.group(3)) + (1 if header.group(4) == "0" else 0)
            continue
        if not in_hunk:
            continue
        if line.startswith((" ", "-")):
            numbered[(section, "old", old_line)] = line[1:]
            old_line += 1
        if line.startswith((" ", "+")):
            numbered[(section, "new", new_line)] = line[1:]
            new_line += 1
    return numbered


def test_diff_copy_leaves_non_generated_sections_byte_identical(
    tmp_path: Path,
) -> None:
    repo = _git_repo(tmp_path, {"": "keep/yarn.lock -linguist-generated\n"})
    reviewable_lockfile_section = _diff_lines(
        "diff --git a/keep/yarn.lock b/keep/yarn.lock",
        "index bbbbbbb..ccccccc 100644",
        "--- a/keep/yarn.lock",
        "+++ b/keep/yarn.lock",
        "@@ -1,3 +1,3 @@",
        ' "left-pad@^1.3.0":',
        '   version "1.3.0"',
        "-  integrity sha512-AAAA==",
        "+  integrity sha512-BBBB==",
    ).encode()
    source_section = (
        b"diff --git a/src/app.py b/src/app.py\n"
        b"index 9999999..aaaaaaa 100644\n"
        b"--- a/src/app.py\n"
        b"+++ b/src/app.py\n"
        b"@@ -1,3 +1,5 @@\n"
        b" WHEELS = [\r\n"
        b'+    { url = "https://example.com/a.whl", hash = "sha256:abcd" },\r\n'
        b"+\x0c\r\n"
        b" ]\r\n"
        b" NAME = '\xff'\n"
    )

    rc, out = _run_main(
        repo,
        tmp_path,
        ["src/app.py", "keep/yarn.lock", *_GENERATED_LOCKFILES],
        source_section
        + reviewable_lockfile_section
        + _GENERATED_LOCKFILE_DIFF.encode(),
    )

    assert rc == 0
    generated_headers = {
        f"diff --git a/{path} b/{path}".encode() for path in _GENERATED_LOCKFILES
    }
    assert {
        header: section
        for header, section in _diff_sections(out["trimmed_diff"].read_bytes()).items()
        if header not in generated_headers
    } == _diff_sections(source_section + reviewable_lockfile_section)


def test_diff_copy_keeps_the_line_numbers_of_every_kept_lockfile_line() -> None:
    copy, omitted = fgf.omit_lockfile_hash_lines(
        _GENERATED_LOCKFILE_DIFF, _GENERATED_LOCKFILES
    )

    assert omitted > 0
    assert _hunk_lines(copy).items() <= _hunk_lines(_GENERATED_LOCKFILE_DIFF).items()


def test_diff_copy_keeps_lockfile_version_lines() -> None:
    copy, _omitted = fgf.omit_lockfile_hash_lines(
        _GENERATED_LOCKFILE_DIFF, _GENERATED_LOCKFILES
    )

    assert {
        '-version = "1.2.1"',
        '+version = "1.10.0"',
        "+  version: 1.0.4",
        '+  resolution: "@simple-git/args-pathspec@npm:1.0.4"',
        '+  version "8.17.0"',
        '+  resolved "https://codeload.github.com/faire/forked-lib/tar.gz/2222222222"',
    } <= set(copy.split("\n"))
