"""Tests for codex_review.py."""

from __future__ import annotations

import json
import os
import subprocess as _subprocess
from pathlib import Path
from typing import Any

import codex_review
import pytest

_HEAD = "abc123def456abcdef0123456789abcdef012345"  # 40 hex
_BASE = "0123456789ab0123456789abcdef0123456789ab"  # 40 hex
_BASE_SHORT = _BASE[:12]
_TEMP_BRANCH = f"codex-review-base-{_BASE_SHORT}"


# --- helpers -----------------------------------------------------------------


def _finding_md(
    *,
    file_path: str,
    start: int = 10,
    end: int = 12,
    title: str = "Logic error",
    body: str = "The condition is inverted.",
    priority: int = 1,
) -> str:
    r"""Render one codex finding bullet exactly as `codex exec review`
    emits it: `- [P{n}] {title} — {path}:{start}-{end}\n  {body}` with
    a 2-space body indent. The em dash is U+2014 (codex's hardcoded
    separator)."""
    return f"- [P{priority}] {title} — {file_path}:{start}-{end}\n  {body}"


def _codex_stream(
    *finding_bullets: str,
    preamble: str = "Overall assessment paragraph.",
    include_full_review_header: bool = True,
) -> str:
    """Render the full codex JSONL stream as emitted by `codex exec
    review --json`: thread.started → turn.started → item.completed
    (agent_message) → turn.completed.

    The `agent_message` text follows codex's prose-with-bullets shape:
    one preamble paragraph, then optionally a "Full review comments:"
    header, then the bullets separated by blank lines."""
    body = preamble
    if finding_bullets:
        if include_full_review_header:
            body = f"{preamble}\n\nFull review comments:\n\n" + "\n\n".join(
                finding_bullets
            )
        else:
            body = f"{preamble}\n\n" + "\n\n".join(finding_bullets)
    return "\n".join(
        [
            json.dumps({"type": "thread.started", "thread_id": "t1"}),
            json.dumps({"type": "turn.started"}),
            json.dumps(
                {
                    "type": "item.completed",
                    "item": {
                        "id": "msg_1",
                        "type": "agent_message",
                        "text": body,
                    },
                }
            ),
            json.dumps({"type": "turn.completed", "usage": {}}),
        ]
    )


def _write_pr_summary(tmp_path: Path, **overrides: Any) -> Path:
    pr_summary = tmp_path / "pr_summary.json"
    pr_summary.write_text(
        json.dumps(
            {
                "title": "feat: add codex review op",
                "base_ref": "main",
                "head_ref": "feature/codex",
                "body": "Adds the codex review path.",
                **overrides,
            }
        ),
        encoding="utf-8",
    )
    return pr_summary


def _argv(
    pr_summary: Path,
    findings_out: Path,
    *,
    commit_sha: str = "",
    base_sha: str = "",
    artifacts_dir: Path | None = None,
    mode: str = "",
) -> list[str]:
    argv = [
        "--repo",
        "backend",
        "--pr-summary",
        str(pr_summary),
        "--findings-out",
        str(findings_out),
    ]
    if commit_sha:
        argv += ["--commit-sha", commit_sha]
    if base_sha:
        argv += ["--base-sha", base_sha]
    if artifacts_dir is not None:
        argv += ["--artifacts-dir", str(artifacts_dir)]
    if mode:
        argv += ["--mode", mode]
    return argv


def _install_shim(monkeypatch, *, codex_stdout: str = "", codex_exit: int = 0):
    """Replace subprocess.run with a shim that records every argv and
    pretends to be either git (always 0) or codex (configurable stdout
    + exit). Returns the captured argv list so tests can assert on it.
    """
    captured: list[tuple[str, ...]] = []

    def shim(argv, *_a, **kwargs):
        captured.append(tuple(argv))
        if argv[0] == "codex":
            if codex_exit != 0 and kwargs.get("check"):
                raise _subprocess.CalledProcessError(
                    codex_exit, argv, codex_stdout, "codex failed"
                )
            return _subprocess.CompletedProcess(argv, codex_exit, codex_stdout, "")
        # git or any other tool — succeed with empty output.
        return _subprocess.CompletedProcess(argv, 0, "", "")

    monkeypatch.setattr(codex_review.subprocess, "run", shim)
    monkeypatch.setattr(codex_review.shutil, "which", lambda _: "/usr/bin/codex")
    return captured


def _codex_disable_values(argv: tuple[str, ...]) -> list[str]:
    return [
        argv[idx + 1]
        for idx, arg in enumerate(argv)
        if arg == "--disable" and idx + 1 < len(argv)
    ]


# --- argv construction -------------------------------------------------------


def test_local_mode_codex_argv_omits_sandbox_bypass(monkeypatch, tmp_path):
    """The codex invocation must be `codex exec review --base <branch>
    --json --ephemeral -m <model> -c model_reasoning_effort=<effort>`;
    local mode must use read-only sandboxing without bypassing approvals."""
    captured = _install_shim(monkeypatch, codex_stdout=_codex_stream())
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0

    codex_call = next(c for c in captured if c[0] == "codex")
    # Subcommand path: exec review (not plain `exec`).
    assert codex_call[1] == "exec"
    assert codex_call[2] == "review"
    assert "--json" in codex_call
    assert "--ephemeral" in codex_call
    assert "--base" in codex_call
    assert _codex_disable_values(codex_call).count("shell_snapshot") == 1
    model_idx = codex_call.index("--model")
    assert codex_call[model_idx + 1] == "gpt-5.5"
    # Reasoning effort + local sandbox mode go through -c config overrides.
    c_indices = [i for i, tok in enumerate(codex_call) if tok == "-c"]
    c_values = {codex_call[i + 1] for i in c_indices}
    assert "model_reasoning_effort=high" in c_values
    assert "sandbox_mode=read-only" in c_values
    assert "--dangerously-bypass-approvals-and-sandbox" not in codex_call
    # We no longer pass a prompt or output-schema or output-last-message.
    assert "--output-schema" not in codex_call
    assert "--output-last-message" not in codex_call


def test_non_local_mode_codex_argv_uses_sandbox_bypass(monkeypatch, tmp_path):
    """CI-backed modes need codex's explicit sandbox and approval bypass flag."""
    captured = _install_shim(monkeypatch, codex_stdout=_codex_stream())
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out, mode="production"))
    assert code == 0

    codex_call = next(c for c in captured if c[0] == "codex")
    c_indices = [i for i, tok in enumerate(codex_call) if tok == "-c"]
    c_values = {codex_call[i + 1] for i in c_indices}
    assert "sandbox_mode=read-only" not in c_values
    assert _codex_disable_values(codex_call).count("shell_snapshot") == 1
    assert "--dangerously-bypass-approvals-and-sandbox" in codex_call


def test_codex_disable_append_is_idempotent():
    argv = ["codex", "exec", "review", "--disable", "shell_snapshot"]

    codex_review._append_codex_disable(argv, "shell_snapshot")

    assert argv == ["codex", "exec", "review", "--disable", "shell_snapshot"]


def test_pr_mode_passes_origin_base_ref(monkeypatch, tmp_path):
    """In PR mode, `--base` is `origin/<base_ref>` — the remote-tracking
    ref fetched by `gh pr checkout`."""
    captured = _install_shim(monkeypatch, codex_stdout=_codex_stream())
    pr_summary = _write_pr_summary(tmp_path, base_ref="release-2026-05")
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0

    codex_call = next(c for c in captured if c[0] == "codex")
    base_idx = codex_call.index("--base")
    assert codex_call[base_idx + 1] == "origin/release-2026-05"


def test_pr_mode_passes_pr_title(monkeypatch, tmp_path):
    """The PR title flows into `--title` so codex's review header
    references the change under review."""
    captured = _install_shim(monkeypatch, codex_stdout=_codex_stream())
    pr_summary = _write_pr_summary(tmp_path, title="fix(api): null guard")
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0

    codex_call = next(c for c in captured if c[0] == "codex")
    title_idx = codex_call.index("--title")
    assert codex_call[title_idx + 1] == "fix(api): null guard"


# --- temp branch lifecycle (SHA mode) ----------------------------------------


def test_sha_mode_creates_and_deletes_temp_branch(monkeypatch, tmp_path):
    """SHA mode synthesizes a local branch at `base_sha`, hands its name
    to codex, then deletes the branch on exit."""
    captured = _install_shim(monkeypatch, codex_stdout=_codex_stream())
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(
        _argv(pr_summary, findings_out, commit_sha=_HEAD, base_sha=_BASE)
    )
    assert code == 0

    assert (
        "git",
        "branch",
        "--force",
        "--no-track",
        _TEMP_BRANCH,
        _BASE,
    ) in captured
    assert ("git", "branch", "--delete", "--force", _TEMP_BRANCH) in captured

    create_idx = captured.index(
        ("git", "branch", "--force", "--no-track", _TEMP_BRANCH, _BASE)
    )
    codex_idx = next(i for i, c in enumerate(captured) if c[0] == "codex")
    delete_idx = captured.index(("git", "branch", "--delete", "--force", _TEMP_BRANCH))
    assert create_idx < codex_idx < delete_idx

    # And codex got the temp branch name, not origin/<base_ref>.
    codex_call = next(c for c in captured if c[0] == "codex")
    base_idx = codex_call.index("--base")
    assert codex_call[base_idx + 1] == _TEMP_BRANCH


def test_sha_mode_never_moves_head(monkeypatch, tmp_path):
    """SHA mode must NOT switch HEAD — `perform_reviews` runs in parallel
    and reads the working tree at `commit_sha` (set by `checkout_sha`).
    Lock the invariant by asserting no `git checkout`/`git switch` shows
    up in the captured argv, only `git branch` ref creation/deletion."""
    captured = _install_shim(monkeypatch, codex_stdout=_codex_stream())
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(
        _argv(pr_summary, findings_out, commit_sha=_HEAD, base_sha=_BASE)
    )
    assert code == 0

    for call in captured:
        if call[0] == "git":
            assert call[1] not in {
                "checkout",
                "switch",
            }, f"codex_review must not move HEAD; saw {' '.join(call)}"


def test_sha_mode_deletes_branch_even_when_codex_fails(monkeypatch, tmp_path):
    """If codex exits non-zero, the temp branch must still be cleaned up
    and the fail-soft sentinel must still be written."""
    captured = _install_shim(
        monkeypatch,
        codex_stdout="",
        codex_exit=1,
    )
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(
        _argv(pr_summary, findings_out, commit_sha=_HEAD, base_sha=_BASE)
    )
    assert code == 0
    assert ("git", "branch", "--delete", "--force", _TEMP_BRANCH) in captured

    payload = json.loads(findings_out.read_text())
    assert payload["findings"] == []
    assert "codex_review:invocation_failed" in payload["triggered_by"]


# --- finding mapping ---------------------------------------------------------


def test_finding_mapping_translates_codex_markdown_to_pipeline_shape(
    monkeypatch, tmp_path
):
    """A single codex markdown bullet should land as our pipeline finding
    with: repo-relative path, line_range list, description combining
    title+body, default confidence (codex doesn't emit one in markdown),
    priority→severity."""
    repo_root = tmp_path
    monkeypatch.chdir(repo_root)
    file_abs = str(repo_root / "src" / "service.py")
    _install_shim(
        monkeypatch,
        codex_stdout=_codex_stream(
            _finding_md(
                file_path=file_abs,
                start=42,
                end=47,
                title="Off-by-one",
                body="Loop bound excludes the last index.",
                priority=1,
            )
        ),
    )
    pr_summary = _write_pr_summary(repo_root)
    findings_out = repo_root / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0

    payload = json.loads(findings_out.read_text())
    assert len(payload["findings"]) == 1
    finding = payload["findings"][0]
    # Absolute path resolved to repo-relative against cwd.
    assert finding["file_path"] == os.path.join("src", "service.py")
    # Six-line spans are clamped to a single anchor line at post time.
    assert finding["line_range"] == [47, 47]
    assert "Off-by-one" in finding["description"]
    assert "Loop bound excludes the last index." in finding["description"]
    # codex's review markdown carries no confidence_score; default 0.5.
    assert finding["confidence"] == pytest.approx(0.5)
    # Priority 1 (P1) → severity 0.75 per the documented mapping.
    assert finding["severity"] == pytest.approx(0.75)


@pytest.mark.parametrize(
    "priority,expected_severity",
    [
        (0, 1.0),
        (1, 0.75),
        (2, 0.5),
        (3, 0.25),
        (None, 0.5),
        (99, 0.5),  # out-of-range falls through to default
        ("P0", 0.5),  # wrong type falls through to default
    ],
)
def test_priority_to_severity_mapping(priority, expected_severity):
    """Codex P0..P3 → 1.0/0.75/0.5/0.25; anything missing or malformed
    defaults to 0.5 rather than zeroing out the finding."""
    assert codex_review._map_priority_to_severity(priority) == pytest.approx(
        expected_severity
    )


def test_findings_artifact_shape_matches_perform_reviews(monkeypatch, tmp_path):
    """The per-skill artifact must match
    apply_threshold_filter._load_skill_payload's contract: dict with
    `skill_id`, `triggered_by` list, and `findings` list."""
    monkeypatch.chdir(tmp_path)
    _install_shim(
        monkeypatch,
        codex_stdout=_codex_stream(_finding_md(file_path=str(tmp_path / "a.py"))),
    )
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert set(payload.keys()) == {"skill_id", "triggered_by", "findings"}
    assert payload["skill_id"] == codex_review.DEFAULT_SKILL_ID
    assert payload["triggered_by"] == ["codex_review:gpt-5.5"]
    finding = payload["findings"][0]
    for key in (
        "file_path",
        "line_range",
        "description",
        "confidence",
        "severity",
    ):
        assert key in finding


def test_prose_preamble_before_bullets_is_dropped(monkeypatch, tmp_path):
    """Codex prefaces the bullets with a 1-2 sentence overall-assessment
    paragraph. That preamble must not leak into any finding's body."""
    monkeypatch.chdir(tmp_path)
    _install_shim(
        monkeypatch,
        codex_stdout=_codex_stream(
            _finding_md(
                file_path=str(tmp_path / "a.py"),
                title="X",
                body="Y",
            ),
            preamble="DO_NOT_LEAK_PREAMBLE_TOKEN.",
        ),
    )
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert len(payload["findings"]) == 1
    assert "DO_NOT_LEAK_PREAMBLE_TOKEN" not in payload["findings"][0]["description"]


def test_multiparagraph_body_is_preserved(monkeypatch, tmp_path):
    """Codex bodies can be multiple paragraphs separated by blank lines,
    each 2-space indented. The full body (minus indent) must flow into
    description."""
    monkeypatch.chdir(tmp_path)
    # Build the bullet by hand to include a blank line between body
    # paragraphs — both paragraph lines are 2-space indented.
    bullet = (
        "- [P2] Title — "
        + str(tmp_path / "x.py")
        + ":3-5\n"
        + "  First paragraph of the body.\n"
        + "  \n"
        + "  Second paragraph with more context."
    )
    _install_shim(monkeypatch, codex_stdout=_codex_stream(bullet))
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert len(payload["findings"]) == 1
    desc = payload["findings"][0]["description"]
    assert "First paragraph of the body." in desc
    assert "Second paragraph with more context." in desc


def test_no_bullets_is_success_with_empty_findings(monkeypatch, tmp_path):
    """When codex reviews a clean diff it emits an agent_message that's
    pure prose — no bullets. That's success with zero findings, NOT a
    failure: we did receive the review event, codex just had nothing to
    flag. Distinct from `no_review_event` (no agent_message at all)."""
    monkeypatch.chdir(tmp_path)
    _install_shim(
        monkeypatch,
        codex_stdout=_codex_stream(
            preamble="The diff only adds a single line; no issues identified.",
        ),
    )
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert payload["findings"] == []
    # Normal triggered_by, not the failure sentinel.
    assert payload["triggered_by"] == ["codex_review:gpt-5.5"]


def test_malformed_bullet_is_dropped_not_fatal(monkeypatch, tmp_path):
    """A bullet without the required `:start-end` line range doesn't
    match the header regex, so it's treated as prose (dropped). Sibling
    well-formed findings still come through."""
    monkeypatch.chdir(tmp_path)
    # First bullet is missing :start-end → won't match header → falls
    # into the preamble (dropped). Second bullet is well-formed.
    bullets = (
        "- [P1] Bad bullet missing line range "
        + "— "
        + str(tmp_path / "missing.py")
        + "\n"
        + "  Body of the bad bullet."
    )
    _install_shim(
        monkeypatch,
        codex_stdout=_codex_stream(
            bullets,
            _finding_md(file_path=str(tmp_path / "a.py")),
        ),
    )
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert len(payload["findings"]) == 1
    assert payload["findings"][0]["file_path"] == "a.py"


def test_invalid_line_range_bullet_is_dropped_not_fatal(monkeypatch, tmp_path) -> None:
    """A bullet with a zero or reversed line range is dropped; siblings survive."""
    monkeypatch.chdir(tmp_path)
    _install_shim(
        monkeypatch,
        codex_stdout=_codex_stream(
            _finding_md(file_path=str(tmp_path / "bad.py"), start=0, end=5),
            _finding_md(file_path=str(tmp_path / "good.py")),
        ),
    )
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert len(payload["findings"]) == 1
    assert payload["findings"][0]["file_path"] == "good.py"


# --- JSONL stream parsing ----------------------------------------------------


def test_unrelated_events_are_ignored(monkeypatch, tmp_path):
    """Codex's stream is heterogeneous: thread/turn lifecycle events,
    item.started events, command_execution item.completed events. Only
    item.completed events whose `item.type == "agent_message"` carry the
    review prose."""
    monkeypatch.chdir(tmp_path)
    review_text = (
        "Summary preamble.\n\n"
        "- [P1] Logic error — " + str(tmp_path / "x.py") + ":1-1\n"
        "  Body."
    )
    stdout = "\n".join(
        [
            json.dumps({"type": "thread.started", "thread_id": "t1"}),
            json.dumps({"type": "turn.started"}),
            "not valid json at all",
            json.dumps(
                {
                    "type": "item.started",
                    "item": {"id": "i0", "type": "command_execution"},
                }
            ),
            json.dumps(
                {
                    "type": "item.completed",
                    "item": {
                        "id": "i0",
                        "type": "command_execution",
                        "command": "git diff",
                        "exit_code": 0,
                    },
                }
            ),
            json.dumps(
                {
                    "type": "item.completed",
                    "item": {
                        "id": "msg",
                        "type": "agent_message",
                        "text": review_text,
                    },
                }
            ),
            json.dumps({"type": "turn.completed", "usage": {}}),
        ]
    )
    _install_shim(monkeypatch, codex_stdout=stdout)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert len(payload["findings"]) == 1
    assert payload["findings"][0]["file_path"] == "x.py"


def test_missing_agent_message_event_is_failsoft(monkeypatch, tmp_path):
    """If codex never emits an `agent_message` item.completed (aborted
    run, crashed mid-review) we tag the failure and emit empty findings."""
    monkeypatch.chdir(tmp_path)
    stdout = "\n".join(
        [
            json.dumps({"type": "thread.started", "thread_id": "t1"}),
            json.dumps({"type": "turn.started"}),
            json.dumps(
                {
                    "type": "item.completed",
                    "item": {"id": "i0", "type": "command_execution"},
                }
            ),
        ]
    )
    _install_shim(monkeypatch, codex_stdout=stdout)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert payload["findings"] == []
    assert "codex_review:no_review_event" in payload["triggered_by"]


def test_last_agent_message_wins(monkeypatch, tmp_path):
    """If codex emits multiple agent_message items, the last one is the
    canonical review summary — intermediate messages reflect model
    thinking and are superseded."""
    monkeypatch.chdir(tmp_path)
    stale_text = (
        "stale preamble\n\n- [P1] Stale — "
        + str(tmp_path / "stale.py")
        + ":1-1\n  stale body"
    )
    final_text = (
        "final preamble\n\n- [P1] Final — "
        + str(tmp_path / "final.py")
        + ":1-1\n  final body"
    )
    stdout = "\n".join(
        [
            json.dumps(
                {
                    "type": "item.completed",
                    "item": {
                        "id": "msg1",
                        "type": "agent_message",
                        "text": stale_text,
                    },
                }
            ),
            json.dumps(
                {
                    "type": "item.completed",
                    "item": {
                        "id": "msg2",
                        "type": "agent_message",
                        "text": final_text,
                    },
                }
            ),
        ]
    )
    _install_shim(monkeypatch, codex_stdout=stdout)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert len(payload["findings"]) == 1
    assert payload["findings"][0]["file_path"] == "final.py"


# --- fail-soft paths ---------------------------------------------------------


def test_missing_codex_cli_writes_empty_findings(monkeypatch, tmp_path):
    monkeypatch.setattr(codex_review.shutil, "which", lambda _: None)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"
    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert payload["findings"] == []
    assert "codex_review:codex_cli_missing" in payload["triggered_by"]


def test_codex_failure_is_failsoft(monkeypatch, tmp_path):
    _install_shim(monkeypatch, codex_stdout="", codex_exit=2)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert payload["findings"] == []
    assert "codex_review:invocation_failed" in payload["triggered_by"]


def test_codex_timeout_propagates(monkeypatch, tmp_path):
    """A hung codex must surface as a loud failure: `TimeoutExpired`
    propagates out of `main()` so the orchestrator records the op as
    FAILED (and a `codex hang` incident stays visible). The SHA-mode
    temp branch should still be cleaned up via the context manager's
    `finally`, but that's covered by the dedicated cleanup test."""

    def shim(argv, *_a, **kwargs):
        if argv[0] == "codex":
            raise _subprocess.TimeoutExpired(cmd=argv, timeout=1.0)
        return _subprocess.CompletedProcess(argv, 0, "", "")

    monkeypatch.setattr(codex_review.subprocess, "run", shim)
    monkeypatch.setattr(codex_review.shutil, "which", lambda _: "/usr/bin/codex")
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    with pytest.raises(_subprocess.TimeoutExpired):
        codex_review.main(_argv(pr_summary, findings_out))


def test_codex_subprocess_run_receives_timeout(monkeypatch, tmp_path):
    """Lock the script-level timeout: the codex invocation must pass a
    `timeout=` kwarg so a hung codex CLI doesn't outlive the orchestrator
    op's `timeout_ms` budget."""
    captured_kwargs: dict[str, object] = {}

    def shim(argv, *_a, **kwargs):
        if argv[0] == "codex":
            captured_kwargs.update(kwargs)
            return _subprocess.CompletedProcess(argv, 0, _codex_stream(), "")
        return _subprocess.CompletedProcess(argv, 0, "", "")

    monkeypatch.setattr(codex_review.subprocess, "run", shim)
    monkeypatch.setattr(codex_review.shutil, "which", lambda _: "/usr/bin/codex")
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    timeout = captured_kwargs.get("timeout")
    assert isinstance(timeout, (int, float))
    # Sanity bound: a few minutes minimum, well under an hour.
    assert 300 < timeout < 3600


def test_unreadable_pr_summary_is_failsoft(monkeypatch, tmp_path):
    monkeypatch.setattr(codex_review.shutil, "which", lambda _: "/usr/bin/codex")
    pr_summary = tmp_path / "pr_summary.json"
    pr_summary.write_text("{ not valid json", encoding="utf-8")
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert payload["findings"] == []
    assert "codex_review:pr_summary_unreadable" in payload["triggered_by"]


def test_pr_mode_without_base_ref_is_failsoft(monkeypatch, tmp_path):
    """PR-mode summary missing `base_ref` means we have no branch to
    pass to codex review. Fail-soft rather than crash."""
    _install_shim(monkeypatch, codex_stdout="")
    pr_summary = tmp_path / "pr_summary.json"
    pr_summary.write_text(
        json.dumps({"title": "x", "head_ref": "y", "body": ""}),
        encoding="utf-8",
    )
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    assert payload["findings"] == []
    assert "codex_review:no_base_branch" in payload["triggered_by"]


# --- end-to-end on a real codex stream sample --------------------------------


def test_parses_real_world_codex_stream(monkeypatch, tmp_path):
    """Anchor the parser against the exact shape the user observed
    locally on backend/payments. If codex changes its envelope, this
    fixture is the canary."""
    monkeypatch.chdir(tmp_path)
    real_line = json.dumps(
        {
            "type": "item.completed",
            "item": {
                "id": "item_35",
                "type": "agent_message",
                "text": (
                    "The patch has a migration ordering issue that can leave "
                    "the new table unapplied, and it records sensitive "
                    "instrument event payloads in a raw response field "
                    "exposed by the new admin API. These should be fixed "
                    "before considering the change correct.\n\n"
                    "Full review comments:\n\n"
                    "- [P1] Regenerate the migration after the latest "
                    "version — /Users/quinn.budan/faire/backend/"
                    "payments/src/main/resources/db/migration/com/faire/"
                    "payments/v202603271927__payments.sqm:1-1\n"
                    "  This migration version is older than the existing "
                    "`v202603301551__payments.sqm`, so environments that "
                    "have already applied main's latest payments migration "
                    "will not apply this new `CREATE TABLE` during normal "
                    "forward migration flow. That leaves "
                    "`instrument_link_attempts` absent, causing recording "
                    "to be silently dropped and `GetLinkingAttempts` "
                    "queries to fail; please regenerate it with a version "
                    "after the current latest migration.\n\n"
                    "- [P1] Avoid persisting raw instrument events — "
                    "/Users/quinn.budan/faire/backend/payments/src/main/"
                    "kotlin/com/faire/payments/instruments/actions/"
                    "InstrumentServiceAction.kt:512-512\n"
                    "  When successful Plaid ACH links are recorded, "
                    "`instrumentLink` is serialized directly into "
                    "`rawResponse`; that event includes sensitive "
                    "instrument fields such as bank account/routing "
                    "details, external processor tokens, and linking IP, "
                    "and the new admin endpoint returns `rawResponse` "
                    "verbatim. Please store only a sanitized diagnostic "
                    "payload (or omit raw success payloads) so enabling "
                    "the feature flag does not persist and expose full "
                    "payment instrument data."
                ),
            },
        }
    )
    stdout = "\n".join(
        [
            json.dumps({"type": "thread.started", "thread_id": "t1"}),
            json.dumps({"type": "turn.started"}),
            real_line,
            json.dumps({"type": "turn.completed", "usage": {}}),
        ]
    )
    _install_shim(monkeypatch, codex_stdout=stdout)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0
    payload = json.loads(findings_out.read_text())
    findings = payload["findings"]
    assert len(findings) == 2
    # Both findings parsed with P1 → severity 0.75.
    assert all(f["severity"] == pytest.approx(0.75) for f in findings)
    # Line ranges captured correctly.
    assert findings[0]["line_range"] == [1, 1]
    assert findings[1]["line_range"] == [512, 512]
    # Paths preserved (absolute paths outside cwd stay absolute).
    assert findings[0]["file_path"].endswith("v202603271927__payments.sqm")
    assert findings[1]["file_path"].endswith("InstrumentServiceAction.kt")
    # Body content survived the multi-line render.
    assert "instrument_link_attempts" in findings[0]["description"]
    assert "rawResponse" in findings[1]["description"]
    # Preamble didn't leak into either finding.
    assert "These should be fixed before considering" not in findings[0]["description"]
    assert "These should be fixed before considering" not in findings[1]["description"]


# --- codex artifact persistence ---------------------------------------------


def test_artifacts_dir_persists_raw_stream_and_review_message(monkeypatch, tmp_path):
    """When `--artifacts-dir` is given and codex succeeds, the full
    JSONL stream lands at raw_stream.jsonl and the extracted markdown
    review lands at review_message.md."""
    stream = _codex_stream(
        _finding_md(priority=1, title="t", file_path=str(tmp_path / "f.py"))
    )
    _install_shim(monkeypatch, codex_stdout=stream)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"
    artifacts_dir = tmp_path / "codex"

    code = codex_review.main(
        _argv(pr_summary, findings_out, artifacts_dir=artifacts_dir)
    )
    assert code == 0

    raw = (artifacts_dir / "raw_stream.jsonl").read_text(encoding="utf-8")
    assert raw == stream
    msg = (artifacts_dir / "review_message.md").read_text(encoding="utf-8")
    # The extracted message is the agent_message item's `text` — must
    # contain the bullet codex emitted, not the surrounding JSONL.
    assert "[P1] t" in msg
    assert "thread.started" not in msg  # not the raw stream


def test_artifacts_dir_omitted_writes_no_files(monkeypatch, tmp_path):
    """The `--artifacts-dir` flag is opt-in. Without it, no diagnostic
    files appear — only the canonical findings-out artifact."""
    stream = _codex_stream(
        _finding_md(priority=1, title="t", file_path=str(tmp_path / "f.py"))
    )
    _install_shim(monkeypatch, codex_stdout=stream)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"

    code = codex_review.main(_argv(pr_summary, findings_out))
    assert code == 0

    # No spurious codex/ directory should have been created at the
    # default location.
    assert not (tmp_path / "codex").exists()


def test_artifacts_dir_persists_raw_stream_on_codex_failure(monkeypatch, tmp_path):
    """A non-zero codex exit must still drop raw_stream.jsonl so the
    operator can inspect what codex emitted before failing. No
    review_message.md is written — we never confirmed an agent_message
    event arrived."""
    _install_shim(
        monkeypatch,
        codex_stdout='{"type":"thread.started","thread_id":"abc"}\n',
        codex_exit=1,
    )
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"
    artifacts_dir = tmp_path / "codex"

    code = codex_review.main(
        _argv(pr_summary, findings_out, artifacts_dir=artifacts_dir)
    )
    assert code == 0

    raw = (artifacts_dir / "raw_stream.jsonl").read_text(encoding="utf-8")
    assert "thread.started" in raw
    assert not (artifacts_dir / "review_message.md").exists()


def test_artifacts_dir_skips_review_message_when_no_agent_message(
    monkeypatch, tmp_path
):
    """Codex returned 0 but never emitted an agent_message item.completed
    event. raw_stream.jsonl is still written (debugging gold for parser
    regressions), review_message.md is not."""
    stream = "\n".join(
        [
            '{"type":"thread.started","thread_id":"abc"}',
            '{"type":"turn.started"}',
            '{"type":"turn.completed","usage":{}}',
        ]
    )
    _install_shim(monkeypatch, codex_stdout=stream)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"
    artifacts_dir = tmp_path / "codex"

    code = codex_review.main(
        _argv(pr_summary, findings_out, artifacts_dir=artifacts_dir)
    )
    assert code == 0

    raw = (artifacts_dir / "raw_stream.jsonl").read_text(encoding="utf-8")
    assert raw == stream
    assert not (artifacts_dir / "review_message.md").exists()


def test_artifacts_dir_created_on_demand(monkeypatch, tmp_path):
    """The script must create the artifacts directory if it doesn't
    exist — `mkdir(parents=True, exist_ok=True)` — so the YAML can
    point at a fresh path per run without an explicit prep op."""
    stream = _codex_stream(
        _finding_md(priority=1, title="t", file_path=str(tmp_path / "f.py"))
    )
    _install_shim(monkeypatch, codex_stdout=stream)
    pr_summary = _write_pr_summary(tmp_path)
    findings_out = tmp_path / "findings" / "codex_review.json"
    artifacts_dir = tmp_path / "deeply" / "nested" / "codex"
    assert not artifacts_dir.exists()

    code = codex_review.main(
        _argv(pr_summary, findings_out, artifacts_dir=artifacts_dir)
    )
    assert code == 0
    assert (artifacts_dir / "raw_stream.jsonl").is_file()


# --- CLI surface -------------------------------------------------------------


def test_cli_requires_core_args() -> None:
    with pytest.raises(SystemExit) as exc:
        codex_review.main([])
    assert exc.value.code == 2
