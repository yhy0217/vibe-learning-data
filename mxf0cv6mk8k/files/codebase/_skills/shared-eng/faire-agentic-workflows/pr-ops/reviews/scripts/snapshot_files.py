"""Stage changed files as they were at an earlier commit, for agents to `Read`.

Review agents can run without a shell, so `git show <sha>:<path>` is not
available to them. `fetch_pr_metadata` and `fetch_sha_metadata` use this module
to write each changed file, as it was at a snapshot commit, to
`<out_dir>/<path>`:

- `review_base/` (incremental rounds only): the commit Faire Review last
  reviewed, so agents can see the version the last review saw. `pr.diff` cannot
  show it: it is the whole-PR diff narrowed to this round's hunks, so its `-`
  lines show the code before the PR.
- `pr_base/`: the merge base of the PR's base branch and head, so agents can
  read a file as it was before the PR.

A file renamed between the snapshot and head (an `R` entry of
`git diff -M <snapshot> <head>`) is staged under its new path with the content
of its old path at the snapshot.

A changed file is not staged when:

- it does not exist at the snapshot (added since then),
- it is not a regular file there (a symlink, a submodule, or a directory),
- its blob is larger than `MAX_FILE_BYTES` or looks binary (a NUL byte in its
  first 8000 bytes, the same check git uses), or
- its path is unsafe: absolute, with an empty, `.` or `..` part, inside a
  `.agents`, `.claude` or `.cursor` directory (the snapshot can be PR-controlled
  content and must not plant skills), or resolving outside `out_dir`. For a
  renamed file, the old path and the new path must both be safe.

A staged directory always holds a generated `.gitignore` with the line `*`.
The directory sits inside the reviewed repo's checkout, and not every repo
ignores `.stored_answers/`, so without it a `Grep` or `Glob` over the repo
would also match old code. `Read` still opens the copies. A changed root
`.gitignore` is therefore not staged.

A PR can change thousands of files, so git is not started once per file or
per folder. A snapshot starts one `diff` for renames, one `ls-tree` per
`_LS_TREE_CHUNK_PATHS` paths for the file modes (the only count that grows
with the PR, by one per thousand paths), one `cat-file --batch-check` for
object ids, types and sizes, and one `cat-file --batch` for every kept blob.
The blobs are streamed: each one is read by its reported size, written, and
released before the next is read, so only one blob (at most `MAX_FILE_BYTES`)
is in memory at a time, whatever the PR's total size. Every path is read from
the repository root, also when the current directory is a subdirectory, and
glob characters in a path are literal.
"""

from __future__ import annotations

import logging
import os
import shutil
import subprocess  # nosec B404
import tempfile
from collections.abc import Callable
from pathlib import Path, PurePosixPath
from typing import IO, TypedDict

logger = logging.getLogger(__name__)

MAX_FILE_BYTES = 1024 * 1024
# git's own binary heuristic: a NUL byte in the first 8000 bytes.
_BINARY_PROBE_BYTES = 8000
_REGULAR_FILE_MODES = frozenset({"100644", "100755"})
_SKILL_PARENT_NAMES = frozenset({".agents", ".claude", ".cursor"})
_IGNORE_FILE = ".gitignore"
# Keeps each `ls-tree` command line well under the OS argument limit.
_LS_TREE_CHUNK_PATHS = 1000


class StageResult(TypedDict):
    staged: int
    skipped: int


def _start_git(
    argv: list[str], stdin: int | IO[bytes], stderr: int
) -> subprocess.Popen[bytes]:
    """Start one git process. Every git process in this module starts here."""
    return subprocess.Popen(  # nosec B603 B607
        ["git", *argv], stdin=stdin, stdout=subprocess.PIPE, stderr=stderr
    )


def _git_bytes(
    argv: list[str], stdin: bytes | None = None
) -> subprocess.CompletedProcess[bytes]:
    """Run git to completion and collect its whole output."""
    with _start_git(argv, subprocess.PIPE, subprocess.PIPE) as process:
        stdout, stderr = process.communicate(stdin)
    return subprocess.CompletedProcess(
        ["git", *argv], process.returncode, stdout, stderr
    )


def _clear(out_dir: Path) -> None:
    if out_dir.is_symlink() or out_dir.is_file():
        out_dir.unlink()
    elif out_dir.is_dir():
        shutil.rmtree(out_dir)


def _is_safe_path(path: str) -> bool:
    # A newline would split a `cat-file --batch-check` input line.
    if not path or any(char in path for char in "\\\0\n"):
        return False
    pure = PurePosixPath(path)
    if pure.is_absolute():
        return False
    parts = path.split("/")
    if any(part in ("", ".", "..") for part in parts):
        return False
    return not any(part in _SKILL_PARENT_NAMES for part in parts[:-1])


def _renamed_from(snapshot_sha: str, head_sha: str) -> dict[str, str]:
    """`{new path: old path}` for the files renamed from the snapshot to head.

    Empty when git fails, so the renamed files are then skipped as files that
    do not exist at the snapshot.
    """
    result = _git_bytes(["diff", "-M", "--name-status", "-z", snapshot_sha, head_sha])
    if result.returncode != 0:
        logger.warning(
            "Could not list renames from %s to %s; renamed files are not staged",
            snapshot_sha,
            head_sha,
        )
        return {}
    fields = [f.decode("utf-8", errors="replace") for f in result.stdout.split(b"\0")]
    renames: dict[str, str] = {}
    i = 0
    while i < len(fields) and fields[i]:
        status = fields[i]
        if status[0] in "RC":
            if status[0] == "R" and i + 2 < len(fields):
                renames[fields[i + 2]] = fields[i + 1]
            i += 3
        else:
            i += 2
    return renames


def _modes(snapshot_sha: str, sources: list[str]) -> dict[str, str]:
    """`{path: mode}` for each of `sources` that exists at the snapshot.

    `--full-tree` reads the paths from the repository root, whatever the
    current directory is, and `--literal-pathspecs` matches them literally, so
    a path with `*` or `[` names only itself. Only exact path matches are
    kept. A failed call leaves its paths without a mode, so they are skipped.
    """
    modes: dict[str, str] = {}
    wanted = set(sources)
    for start in range(0, len(sources), _LS_TREE_CHUNK_PATHS):
        chunk = sources[start : start + _LS_TREE_CHUNK_PATHS]
        result = _git_bytes(
            ["--literal-pathspecs", "ls-tree", "-r", "-z", "--full-tree"]
            + [snapshot_sha, "--", *chunk]
        )
        if result.returncode != 0:
            logger.warning("Could not list file modes at %s", snapshot_sha)
            continue
        for record in result.stdout.split(b"\0"):
            meta, _, name = record.partition(b"\t")
            path = name.decode("utf-8", errors="replace")
            fields = meta.decode("ascii", errors="replace").split()
            if path in wanted and len(fields) == 3:
                modes[path] = fields[0]
    return modes


def _objects(snapshot_sha: str, sources: list[str]) -> dict[str, tuple[str, str, int]]:
    """`{path: (object id, type, size)}` for each of `sources` at the snapshot.

    `<sha>:<path>` names the path literally, from the repository root. One
    `cat-file --batch-check` call answers every path, one output line per
    input line; a path absent at the snapshot answers `missing`.
    """
    if not sources:
        return {}
    stdin = "".join(f"{snapshot_sha}:{source}\n" for source in sources)
    result = _git_bytes(["cat-file", "--batch-check"], stdin.encode("utf-8"))
    if result.returncode != 0:
        logger.warning("Could not read objects at %s", snapshot_sha)
        return {}
    # Responses are framed by LF only. `splitlines()` would also split on a CR
    # or a Unicode line separator inside a `<path> missing` echo, shift every
    # later response, and stage one file's bytes under another's path.
    lines = result.stdout.split(b"\n")
    objects: dict[str, tuple[str, str, int]] = {}
    for source, line in zip(sources, lines, strict=False):
        fields = line.decode("utf-8", errors="replace").split(" ")
        if len(fields) == 3 and fields[2].isdigit():
            objects[source] = (fields[0], fields[1], int(fields[2]))
    return objects


def _read_exactly(stream: IO[bytes], size: int) -> bytes:
    chunks: list[bytes] = []
    remaining = size
    while remaining > 0:
        chunk = stream.read(remaining)
        if not chunk:
            break
        chunks.append(chunk)
        remaining -= len(chunk)
    return b"".join(chunks)


def _stream_blobs(oids: list[str], on_blob: Callable[[str, bytes], None]) -> None:
    """Call `on_blob(oid, content)` for each blob, from one `cat-file --batch`.

    The object ids go in through a temporary file, so writing them cannot
    block on unread output. Each object comes out as a `<oid> <type> <size>`
    header line, the content and a newline; the content is read by the
    reported size, never split on lines, because a blob can hold any bytes.
    Only one blob is held at a time. When git stops early or exits nonzero,
    the blobs read so far are kept, the rest are not passed on, and the
    process is always stopped and reaped.
    """
    if not oids:
        return
    with tempfile.TemporaryFile() as request:
        request.write("".join(f"{oid}\n" for oid in oids).encode("ascii"))
        request.seek(0)
        process = _start_git(["cat-file", "--batch"], request, subprocess.DEVNULL)
    read = 0
    try:
        # Popen with stdout=PIPE always sets it; the guard is for the type.
        stdout = process.stdout
        for _ in oids if stdout is not None else []:
            header = stdout.readline()
            if not header.endswith(b"\n"):
                break
            fields = header.split()
            if len(fields) != 3 or not fields[2].isdigit():
                continue  # `<oid> missing`: no content follows.
            size = int(fields[2])
            content = _read_exactly(stdout, size)
            if len(content) != size or stdout.read(1) != b"\n":
                break
            read += 1
            on_blob(fields[0].decode("ascii"), content)
            # Release this blob before the next one is read.
            del content
    finally:
        if process.poll() is None:
            process.kill()
        process.wait()
        if process.stdout is not None:
            process.stdout.close()
    if read < len(oids) or process.returncode not in (0, -9):
        logger.warning(
            "cat-file --batch returned %d of %d blob(s) (exit %s)",
            read,
            len(oids),
            process.returncode,
        )


def _write_inside(root: Path, path: str, content: bytes) -> bool:
    target = root / path
    target.parent.mkdir(parents=True, exist_ok=True)
    try:
        target.parent.resolve().relative_to(root.resolve())
    except ValueError:
        return False
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0)
    fd = os.open(target, flags, 0o644)
    with os.fdopen(fd, "wb") as handle:
        handle.write(content)
    return True


def stage_snapshot(
    out_dir: Path,
    snapshot_sha: str | None,
    paths: list[str],
    head_sha: str,
) -> StageResult:
    """Replace `out_dir` with the version of each of `paths` at `snapshot_sha`.

    `snapshot_sha` is None when nothing may be staged: a first review or an
    old-base round for `review_base/`, or no merge base for `pr_base/`.
    `out_dir` is always cleared first, so a file left by an earlier run is
    never mistaken for this run's snapshot. Git and write errors skip the file;
    they never fail the run.
    """
    _clear(out_dir)
    if snapshot_sha is None or not paths:
        return {"staged": 0, "skipped": 0}
    out_dir.mkdir(parents=True)
    (out_dir / _IGNORE_FILE).write_text("*\n", encoding="utf-8")
    renamed_from = _renamed_from(snapshot_sha, head_sha)

    # (staged path, snapshot path it is staged from) for every safe path; the
    # other paths are skipped.
    candidates: list[tuple[str, str]] = []
    for path in paths:
        source = renamed_from.get(path, path)
        if path != _IGNORE_FILE and _is_safe_path(path) and _is_safe_path(source):
            candidates.append((path, source))

    sources = sorted({source for _path, source in candidates})
    modes = _modes(snapshot_sha, sources)
    objects = _objects(snapshot_sha, sources)
    # Staged paths by blob, for regular files within the size limit; the
    # other candidates are skipped unread.
    paths_by_oid: dict[str, list[str]] = {}
    for path, source in candidates:
        oid, kind, size = objects.get(source, ("", "", -1))
        if modes.get(source) in _REGULAR_FILE_MODES and kind == "blob":
            if 0 <= size <= MAX_FILE_BYTES:
                paths_by_oid.setdefault(oid, []).append(path)

    staged = 0

    def write_blob(oid: str, content: bytes) -> None:
        nonlocal staged
        if b"\0" in content[:_BINARY_PROBE_BYTES]:
            return
        for path in paths_by_oid.get(oid, []):
            try:
                if _write_inside(out_dir, path, content):
                    staged += 1
            except OSError as exc:
                logger.warning("Could not stage %s at %s: %s", path, snapshot_sha, exc)

    _stream_blobs(sorted(paths_by_oid), write_blob)
    skipped = len(paths) - staged
    logger.info(
        "Staged %d changed file(s) at %s in %s; skipped %d",
        staged,
        snapshot_sha,
        out_dir,
        skipped,
    )
    return {"staged": staged, "skipped": skipped}


def stage_snapshot_or_skip(
    out_dir: Path,
    snapshot_sha: str | None,
    paths: list[str],
    head_sha: str,
) -> StageResult:
    """`stage_snapshot`, but a failure never fails the caller.

    The staged files are optional evidence: the prompts tell agents that a
    missing file is not available. So when clearing or creating `out_dir`, or
    running git, raises (for example a full disk or a permission error), log a
    warning, try to remove the partial directory, and report nothing staged.
    """
    try:
        return stage_snapshot(out_dir, snapshot_sha, paths, head_sha)
    except (OSError, subprocess.SubprocessError) as exc:
        logger.warning("Could not stage %s; continuing without it: %s", out_dir, exc)
        try:
            _clear(out_dir)
        except OSError:
            logger.warning("Could not remove the partial %s", out_dir)
        return {"staged": 0, "skipped": 0}


def write_text_or_skip(path: Path, content: str) -> None:
    """Write optional evidence such as `pr_full.diff`; a failure never fails
    the caller. A partial file is removed so it is not mistaken for the diff.
    """
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
    except OSError as exc:
        logger.warning("Could not write %s; continuing without it: %s", path, exc)
        try:
            path.unlink(missing_ok=True)
        except OSError:
            logger.warning("Could not remove the partial %s", path)
