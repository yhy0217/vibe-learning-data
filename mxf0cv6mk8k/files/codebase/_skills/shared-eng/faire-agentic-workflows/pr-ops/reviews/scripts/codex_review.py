#!/usr/bin/env python3
"""
codex_review.py — Drive `codex exec review` as a per-skill review augmenter.

Calls codex's built-in review subcommand (not the generic `exec` with a
custom prompt + output schema). Codex's review prompt is hardcoded into
the binary, and unlike `codex exec` the review subcommand does NOT
accept `--output-schema` — its findings come back as markdown inside an
`agent_message` item, not as a structured `ReviewFinding[]`.

JSONL envelope (as of codex-cli 0.130.0):

    {"type":"thread.started","thread_id":"..."}
    {"type":"turn.started"}
    {"type":"item.started","item":{"type":"command_execution",...}}
    {"type":"item.completed","item":{"type":"command_execution",...}}
    {"type":"item.completed","item":{"type":"agent_message","text":"..."}}
    {"type":"turn.completed","usage":{...}}

The last `item.completed` whose `item.type == "agent_message"` carries
the review summary in `item.text`. We scan stdout for that event, then
parse the markdown body — each finding is a single bullet:

    - [P{0..3}] {title} — {/abs/path}:{start}-{end}
      {body paragraph(s), 2-space indented}

Lines before the first matching bullet are codex's prose preamble and
are dropped — only bulleted findings flow downstream. `apply_threshold_filter`
reads the resulting file from the shared `findings/` directory with no
special-casing.

This is a deliberate intermediate step. The long-term home is a typed
Codex SDK operation inside the ai-executor library; until then, this
script encapsulates everything an orchestrator op would need.

Invocation contract:

    python3 codex_review.py
        --repo <repo>
        --pr-summary <pr_summary.json>
        --findings-out <findings/codex_review.json>
        [--commit-sha <sha>]
        [--base-sha <sha>]
        [--model gpt-5.5]
        [--reasoning-effort high]
        [--skill-id codex_review]

Base-branch handling: `codex exec review --base <BRANCH>` takes a
branch, not a SHA.

  - PR mode: pass `origin/<base_ref>` (already fetched by the repo
    clone in the CI checkout phase).
  - SHA mode: synthesize a temporary local branch
    `codex-review-base-<short>` at `base_sha` for the duration of the
    review, then delete it on exit.

Field mapping (codex markdown bullet → our finding):

    /abs/path:start-end → file_path (made repo-relative), line_range [start, end]
    title + body        → description
    (not emitted)       → confidence (defaults to 0.5)
    [P{0..3}]           → severity (1.0/0.75/0.5/0.25)

Fail-soft posture: every codex failure path — missing CLI, non-zero
exit, missing `agent_message` event, unreadable inputs — writes an
empty findings file (still well-formed for downstream consumers) and
exits 0. The codex augmenter is best-effort breadth; halting the
orchestrator on a single augmenter's failure would poison the pipeline.

A successful run that legitimately found nothing (codex emitted an
agent_message saying "no issues") returns an empty findings list tagged
with the normal `triggered_by`, not the failure sentinel — distinct
from the case where no agent_message ever arrived.

Exit codes:
    0 — Success, including all fail-soft paths.
    1 — `git` failed creating the temp branch (SHA mode).
    2 — Invalid CLI arguments (argparse default).
"""

from __future__ import annotations

import argparse
import contextlib
import json
import logging
import re
import shutil
import subprocess  # nosec B404
import sys
from collections.abc import Iterator
from pathlib import Path
from typing import Any

from findings_line_range import try_normalize_comment_line_range

logger = logging.getLogger(__name__)

DEFAULT_SKILL_ID = "codex_review"
TEMP_BRANCH_PREFIX = "codex-review-base-"
DEFAULT_MODEL = "gpt-5.5"
DEFAULT_REASONING_EFFORT = "high"

# Keep this slightly under the orchestrator op's `timeout_ms` so a
# hung codex raises `TimeoutExpired` with the codex argv in the
# traceback before the runner sends SIGTERM with no diagnostic.
# A timeout is intentionally NOT fail-soft — let it propagate so the
# runner records the codex_review op as FAILED and a `codex hang`
# incident stays visible. Paired with `timeout_ms: 720000` on the
# codex_review op.
_CODEX_SUBPROCESS_TIMEOUT_S = 700.0

# Codex's P0..P3 priorities map to our 0..1 severity scale. Missing or
# out-of-range priorities fall through to mid-scale so the finding
# isn't silently dropped by downstream thresholds — better to surface
# at 0.5 and let calibration filter than to zero-out and lose it.
_PRIORITY_TO_SEVERITY: dict[int, float] = {
    0: 1.0,
    1: 0.75,
    2: 0.5,
    3: 0.25,
}
_DEFAULT_SEVERITY = 0.5
_DEFAULT_CONFIDENCE = 0.5

# codex emits each finding as a single markdown bullet of the form
#     - [P1] Title text — /abs/path/file.ext:42-47
#       Body paragraphs, 2-space indented...
# The separator is U+2014 EM DASH (codex's hardcoded prompt). The
# line-range anchors the regex at end-of-line so titles that happen
# to contain colons or em dashes don't pull the path/range match
# left into them.
_AGENT_MESSAGE_TYPE = "agent_message"
_ITEM_COMPLETED_TYPE = "item.completed"

# Filenames under `--artifacts-dir`. raw_stream.jsonl preserves codex's
# full unfiltered event stream for debugging (parser regressions,
# envelope changes between codex-cli versions). review_message.md
# preserves the human-readable markdown review body codex emitted,
# before our regex parse drops everything outside the bullet shape.
# Both are diagnostic — the canonical pipeline input remains
# `findings-out`.
_RAW_STREAM_FILENAME = "raw_stream.jsonl"
_REVIEW_MESSAGE_FILENAME = "review_message.md"
_SHELL_SNAPSHOT_DISABLE_FEATURE = "shell_snapshot"

_FINDING_HEADER_RE = re.compile(
    r"""
    ^\s*-\s+\[P(?P<priority>\d)\]\s+    # bullet + [Pn]
    (?P<title>.+?)                       # title (lazy)
    \s+—\s+                              # em-dash separator
    (?P<path>\S.*?)                      # file path (no leading whitespace)
    :(?P<start>\d+)-(?P<end>\d+)\s*$     # :start-end at EOL
    """,
    re.VERBOSE,
)


def _configure_logging() -> None:
    logging.basicConfig(
        stream=sys.stderr,
        level=logging.INFO,
        format="%(levelname)s %(message)s",
    )


def _run(
    argv: list[str], *, timeout: float | None = None
) -> subprocess.CompletedProcess[str]:
    return subprocess.run(  # nosec B603
        argv, check=True, text=True, capture_output=True, timeout=timeout
    )


def _run_unchecked(argv: list[str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(  # nosec B603
        argv, check=False, text=True, capture_output=True
    )


def _append_codex_disable(argv: list[str], feature: str) -> None:
    """Append `--disable <feature>` unless that pair is already present."""
    if any(
        arg == "--disable" and idx + 1 < len(argv) and argv[idx + 1] == feature
        for idx, arg in enumerate(argv)
    ):
        return
    argv += ["--disable", feature]


@contextlib.contextmanager
def _resolved_base_branch(
    pr_summary: dict[str, Any], base_sha: str
) -> Iterator[str | None]:
    """Yield the base-branch ref for `codex exec review --base`.

    SHA mode (`base_sha` non-empty): synthesize a temporary local
    branch at `base_sha` and clean it up on exit. Codex review takes
    a branch, not a SHA.

    Critical: `git branch <name> <sha>` only creates a ref — HEAD is
    NOT moved. The orchestrator's `checkout_sha` puts the working tree
    at `commit_sha` (super-step 1), and we run on super-step 3 in
    parallel with `perform_reviews`. If we switched HEAD here, the
    parallel perform_reviews iterations would see the wrong code.
    Never replace this with `git checkout -b` or `git switch -c`.

    PR mode: yield `origin/<base_ref>` — the remote-tracking ref is
    fetched by the repo clone in the CI checkout phase and reachable
    from the working tree.

    Yields `None` when no base can be determined (PR mode with a
    missing base_ref). Callers fail-soft on `None`.
    """
    if base_sha:
        branch_name = f"{TEMP_BRANCH_PREFIX}{base_sha[:12]}"
        # `git branch` (not `checkout`/`switch`) — see docstring.
        _run(["git", "branch", "--force", "--no-track", branch_name, base_sha])
        try:
            yield branch_name
        finally:
            result = _run_unchecked(
                ["git", "branch", "--delete", "--force", branch_name]
            )
            if result.returncode != 0:
                logger.warning(
                    "Failed to delete temporary codex base branch %s: %s",
                    branch_name,
                    (result.stderr or "").strip(),
                )
        return

    base_ref = pr_summary.get("base_ref")
    if not isinstance(base_ref, str) or not base_ref:
        yield None
        return
    yield f"origin/{base_ref}"


def _build_review_argv(
    *,
    base_branch: str,
    title: str | None,
    model: str,
    reasoning_effort: str,
    mode: str,
) -> list[str]:
    argv = [
        "codex",
        "exec",
        "review",
        "--json",
        "--ephemeral",
        "--model",
        model,
        "-c",
        f"model_reasoning_effort={reasoning_effort}",
        "--base",
        base_branch,
    ]
    if mode.strip() == "local":
        argv += ["-c", "sandbox_mode=read-only"]
    else:
        argv.append("--dangerously-bypass-approvals-and-sandbox")
    if title:
        argv += ["--title", title]
    _append_codex_disable(argv, _SHELL_SNAPSHOT_DISABLE_FEATURE)
    return argv


def _map_priority_to_severity(priority: Any) -> float:
    if isinstance(priority, bool) or not isinstance(priority, int):
        return _DEFAULT_SEVERITY
    return _PRIORITY_TO_SEVERITY.get(priority, _DEFAULT_SEVERITY)


def _to_repo_relative(path: str, repo_root: Path) -> str:
    """Codex emits absolute paths in `code_location.absolute_file_path`.

    Downstream stages (diff parsing, render_local_comments) expect
    repo-relative paths matching the diff header. Convert here; pass
    through unchanged when the path is already relative or resolves
    outside the repo (defensive — codex shouldn't cite out-of-repo
    paths but we don't crash if it does).
    """
    p = Path(path)
    if not p.is_absolute():
        return path
    try:
        return str(p.resolve().relative_to(repo_root.resolve()))
    except ValueError:
        return path


def _extract_review_message(stdout: str) -> str | None:
    """Return the text of the last `item.completed` event whose `item`
    is an `agent_message`. Codex 0.130.0 may emit several agent messages
    over a turn (intermediate model talk); the review summary lands in
    the last one. Malformed lines and unrelated event types are skipped
    silently — the stream emits many event types, only one carries the
    review prose.
    """
    last_text: str | None = None
    for line in stdout.splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            event = json.loads(line)
        except json.JSONDecodeError:
            continue
        if not isinstance(event, dict):
            continue
        if event.get("type") != _ITEM_COMPLETED_TYPE:
            continue
        item = event.get("item")
        if not isinstance(item, dict):
            continue
        if item.get("type") != _AGENT_MESSAGE_TYPE:
            continue
        text = item.get("text")
        if isinstance(text, str):
            last_text = text
    return last_text


def _build_finding(
    *,
    priority: str,
    title: str,
    path: str,
    start: str,
    end: str,
    body: str,
    repo_root: Path,
) -> dict[str, Any] | None:
    try:
        priority_int = int(priority)
        start_int = int(start)
        end_int = int(end)
    except (TypeError, ValueError):
        return None
    path = path.strip()
    if not path:
        return None
    title = title.strip()
    body = body.strip()
    if title and body:
        description = f"{title}\n\n{body}"
    else:
        description = title or body
    normalized = try_normalize_comment_line_range(start_int, end_int)
    if normalized is None:
        return None
    norm_start, norm_end = normalized
    return {
        "file_path": _to_repo_relative(path, repo_root),
        "line_range": [norm_start, norm_end],
        "description": description,
        "confidence": _DEFAULT_CONFIDENCE,
        "severity": _map_priority_to_severity(priority_int),
    }


def _parse_findings_from_markdown(text: str, repo_root: Path) -> list[dict[str, Any]]:
    """Parse codex's review markdown into our per-skill findings shape.

    Each finding is a bullet starting with `- [P{n}] ... — path:start-end`
    followed by optional indented body lines, separated from the next
    finding by a blank line. Text before the first matching bullet is
    codex's prose preamble and is dropped.
    """
    findings: list[dict[str, Any]] = []
    current: dict[str, str] | None = None
    body_lines: list[str] = []

    def _flush() -> None:
        if current is None:
            return
        finding = _build_finding(
            priority=current["priority"],
            title=current["title"],
            path=current["path"],
            start=current["start"],
            end=current["end"],
            body="\n".join(body_lines),
            repo_root=repo_root,
        )
        if finding is not None:
            findings.append(finding)

    for line in text.splitlines():
        m = _FINDING_HEADER_RE.match(line)
        if m:
            _flush()
            current = m.groupdict()
            body_lines = []
            continue
        if current is None:
            continue
        # Codex indents body lines by 2 spaces; strip that prefix but
        # leave deeper indents (e.g. nested code blocks) intact.
        if line.startswith("  "):
            body_lines.append(line[2:])
        else:
            body_lines.append(line)
    _flush()

    return findings


def _persist_codex_artifacts(
    *,
    artifacts_dir: Path | None,
    raw_stream: str | None,
    review_message: str | None,
) -> None:
    """Drop diagnostic codex artifacts under `artifacts_dir`.

    `raw_stream.jsonl` is written whenever codex produced any stdout —
    even on non-zero exit, because a partial stream is exactly what
    debugging a hang or a parser regression needs. `review_message.md`
    is written only when we successfully extracted the agent_message
    text. Both are best-effort: a write failure is logged at WARNING
    and the run continues — the canonical pipeline input is the
    findings file, not these.

    No-op when `artifacts_dir` is None (the YAML op opts in by passing
    `--artifacts-dir`; older callers and tests can omit it).
    """
    if artifacts_dir is None:
        return
    try:
        artifacts_dir.mkdir(parents=True, exist_ok=True)
    except OSError as e:
        logger.warning("Failed to create codex artifacts dir %s: %s", artifacts_dir, e)
        return

    if raw_stream:
        raw_path = artifacts_dir / _RAW_STREAM_FILENAME
        try:
            raw_path.write_text(raw_stream, encoding="utf-8")
        except OSError as e:
            logger.warning("Failed to write %s: %s", raw_path, e)

    if review_message is not None:
        msg_path = artifacts_dir / _REVIEW_MESSAGE_FILENAME
        try:
            msg_path.write_text(review_message, encoding="utf-8")
        except OSError as e:
            logger.warning("Failed to write %s: %s", msg_path, e)


def _write_findings(
    *,
    out_path: Path,
    skill_id: str,
    triggered_by: list[str],
    findings: list[dict[str, Any]],
) -> None:
    payload = {
        "skill_id": skill_id,
        "triggered_by": triggered_by,
        "findings": findings,
    }
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def _emit_failure_artifact(
    *,
    findings_out: Path,
    skill_id: str,
    reason: str,
) -> None:
    """Write the empty-findings sentinel; tag the failure reason on
    `triggered_by` so observability can distinguish a real zero-finding
    review from an augmenter that didn't run."""
    _write_findings(
        out_path=findings_out,
        skill_id=skill_id,
        triggered_by=[f"codex_review:{reason}"],
        findings=[],
    )


def _emit_summary(
    *,
    findings_count: int,
    model: str,
    reasoning_effort: str,
    skill_id: str,
    invocation_failed: bool,
) -> None:
    summary = {
        "findings_count": findings_count,
        "model": model,
        "reasoning_effort": reasoning_effort,
        "skill_id": skill_id,
        "invocation_failed": invocation_failed,
    }
    json.dump(summary, sys.stdout, indent=2)
    sys.stdout.write("\n")


def run(
    *,
    repo: str,
    pr_summary_path: Path,
    base_sha: str,
    findings_out: Path,
    artifacts_dir: Path | None,
    model: str,
    reasoning_effort: str,
    mode: str,
    skill_id: str,
) -> int:
    """Run a codex-driven review and persist findings.

    Returns 0 on success and all fail-soft paths. Returns 1 only when
    temp-branch setup fails such that we cannot proceed even to the
    fail-soft empty-artifact path.
    """
    try:
        pr_summary = json.loads(pr_summary_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as e:
        logger.error("Failed to read pr_summary.json at %s: %s", pr_summary_path, e)
        _emit_failure_artifact(
            findings_out=findings_out,
            skill_id=skill_id,
            reason="pr_summary_unreadable",
        )
        _emit_summary(
            findings_count=0,
            model=model,
            reasoning_effort=reasoning_effort,
            skill_id=skill_id,
            invocation_failed=True,
        )
        return 0

    title = pr_summary.get("title")
    title = title if isinstance(title, str) and title else None

    try:
        with _resolved_base_branch(pr_summary, base_sha) as base_branch:
            if base_branch is None:
                logger.warning(
                    "Could not resolve a base branch for codex review "
                    "(PR mode with missing base_ref)"
                )
                _emit_failure_artifact(
                    findings_out=findings_out,
                    skill_id=skill_id,
                    reason="no_base_branch",
                )
                _emit_summary(
                    findings_count=0,
                    model=model,
                    reasoning_effort=reasoning_effort,
                    skill_id=skill_id,
                    invocation_failed=True,
                )
                return 0

            argv = _build_review_argv(
                base_branch=base_branch,
                title=title,
                model=model,
                reasoning_effort=reasoning_effort,
                mode=mode,
            )
            # `subprocess.TimeoutExpired` is intentionally not caught: a
            # hung codex is a loud failure worth surfacing to the runner
            # (and the temp branch cleanup in `_resolved_base_branch`
            # still runs via the context manager's `finally`).
            try:
                result = _run(argv, timeout=_CODEX_SUBPROCESS_TIMEOUT_S)
            except subprocess.CalledProcessError as e:
                logger.warning(
                    "codex exec review failed (exit %s): %s",
                    e.returncode,
                    (e.stderr or "").strip(),
                )
                # Persist partial stdout for debugging — a non-zero exit
                # often still leaves diagnostic events in the stream.
                _persist_codex_artifacts(
                    artifacts_dir=artifacts_dir,
                    raw_stream=e.stdout,
                    review_message=None,
                )
                _emit_failure_artifact(
                    findings_out=findings_out,
                    skill_id=skill_id,
                    reason="invocation_failed",
                )
                _emit_summary(
                    findings_count=0,
                    model=model,
                    reasoning_effort=reasoning_effort,
                    skill_id=skill_id,
                    invocation_failed=True,
                )
                return 0

            review_message = _extract_review_message(result.stdout)
            _persist_codex_artifacts(
                artifacts_dir=artifacts_dir,
                raw_stream=result.stdout,
                review_message=review_message,
            )

            if review_message is None:
                logger.warning(
                    "codex stdout had no agent_message item.completed event; "
                    "treating run as failed"
                )
                _emit_failure_artifact(
                    findings_out=findings_out,
                    skill_id=skill_id,
                    reason="no_review_event",
                )
                _emit_summary(
                    findings_count=0,
                    model=model,
                    reasoning_effort=reasoning_effort,
                    skill_id=skill_id,
                    invocation_failed=True,
                )
                return 0

            findings = _parse_findings_from_markdown(review_message, Path.cwd())
    except subprocess.CalledProcessError as e:
        logger.error(
            "Failed to create temporary codex base branch: %s",
            (e.stderr or "").strip(),
        )
        return 1

    _write_findings(
        out_path=findings_out,
        skill_id=skill_id,
        triggered_by=[f"codex_review:{model}"],
        findings=findings,
    )
    _emit_summary(
        findings_count=len(findings),
        model=model,
        reasoning_effort=reasoning_effort,
        skill_id=skill_id,
        invocation_failed=False,
    )
    return 0


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--pr-summary", required=True, type=Path)
    parser.add_argument(
        "--commit-sha",
        default="",
        type=str,
        help="Head commit SHA (SHA mode only). Empty in PR mode.",
    )
    parser.add_argument(
        "--base-sha",
        default="",
        type=str,
        help="Base commit SHA (SHA mode only). Triggers temp-branch creation.",
    )
    parser.add_argument("--findings-out", required=True, type=Path)
    parser.add_argument(
        "--artifacts-dir",
        default=None,
        type=Path,
        help=(
            "Optional directory under which to persist codex's raw "
            "JSONL stream (raw_stream.jsonl) and extracted review "
            "message (review_message.md) for debugging. No artifacts "
            "are written when omitted."
        ),
    )
    parser.add_argument("--model", default=DEFAULT_MODEL, type=str)
    parser.add_argument(
        "--reasoning-effort",
        default=DEFAULT_REASONING_EFFORT,
        type=str,
    )
    parser.add_argument("--mode", default="local", type=str)
    parser.add_argument("--skill-id", default=DEFAULT_SKILL_ID, type=str)
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    _configure_logging()
    args = _parse_args(argv)

    if shutil.which("codex") is None:
        logger.warning(
            "`codex` CLI not found on PATH; emitting empty findings artifact"
        )
        _emit_failure_artifact(
            findings_out=args.findings_out,
            skill_id=args.skill_id,
            reason="codex_cli_missing",
        )
        _emit_summary(
            findings_count=0,
            model=args.model,
            reasoning_effort=args.reasoning_effort,
            skill_id=args.skill_id,
            invocation_failed=True,
        )
        return 0

    return run(
        repo=args.repo,
        pr_summary_path=args.pr_summary,
        base_sha=args.base_sha.strip(),
        findings_out=args.findings_out,
        artifacts_dir=args.artifacts_dir,
        model=args.model,
        reasoning_effort=args.reasoning_effort,
        mode=args.mode,
        skill_id=args.skill_id,
    )


if __name__ == "__main__":
    raise SystemExit(main())
