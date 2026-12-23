"""Tests for fetch_local_findings.py and the local-findings path (CREV-540).

The GET responses below follow the shapes of Faire/frontend#93048
(`localFindings/GET.ts`: `ILocalRun`, `ILocalFinding`,
`IGetLocalFindingsResponse`), plus the `author_github_login` echo that the
PR Bot author filter adds.
"""

from __future__ import annotations

import http.client
import io
import json
import urllib.error
import urllib.parse
from pathlib import Path
from typing import Any

import assemble_acceptance_verdicts
import fetch_local_findings as mod
import post_acceptance_verdicts
import prepare_concern_representatives
import pytest
import stage_pr_comments
import yaml
from jinja2 import Environment

HEAD_SHA = "9f1c2e7a4b5d6c8e0f1a2b3c4d5e6f708192a3b4"
FIRST_SHA = "1a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d"
SNAPSHOT_SHA = "c0ffee0000000000000000000000000000000001"
OTHER_SHA = "dead000000000000000000000000000000000002"
PR_AUTHOR = "aodanxin"


def _finding(
    finding_id: str,
    *,
    posted: bool = True,
    comment: str = "`buildLocalFindingsQuery` binds the SHA list twice.",
    path: str | None = "packages/autobots/src/GET.ts",
    start_line: int | None = 120,
    end_line: int | None = 124,
) -> dict[str, Any]:
    return {
        "finding_id": finding_id,
        "posted": posted,
        "post_decision_reason": "posted" if posted else "filtered_grader",
        "path": path,
        "start_line": start_line,
        "end_line": end_line,
        "source_skill": "review-logic-correctness",
        "comment": comment,
        "confidence": 0.82,
        "severity": 0.6,
    }


def _run(
    run_id: str,
    *,
    created_at: str,
    head_sha: str = HEAD_SHA,
    findings: list[dict[str, Any]] | None = None,
) -> dict[str, Any]:
    return {
        "run_id": run_id,
        "user": "aodan.xin",
        "branch": "aodanxin/crev-538-local-findings",
        "head_sha": head_sha,
        "base_sha": "0000000000000000000000000000000000000abc",
        "commit_sha": SNAPSHOT_SHA,
        "shared_eng_sha": "5e5e5e5e5e5e5e5e5e5e5e5e5e5e5e5e5e5e5e5e",
        "created_at": created_at,
        "findings": findings if findings is not None else [_finding("f-1")],
    }


def _response(runs: list[dict[str, Any]], **extra: Any) -> dict[str, Any]:
    return {
        "runs": runs,
        "truncated": False,
        "author_github_login": PR_AUTHOR,
        **extra,
    }


def _summary(**overrides: Any) -> dict[str, Any]:
    return {
        "author": PR_AUTHOR,
        "head_ref": "aodanxin/crev-538-local-findings",
        "head_sha": HEAD_SHA,
        "commit_shas": [FIRST_SHA, HEAD_SHA],
        **overrides,
    }


# --- fetch_local_findings ---------------------------------------------------


def test_lookup_shas_adds_head_and_dedupes() -> None:
    assert mod.lookup_shas(_summary()) == [FIRST_SHA, HEAD_SHA]
    assert mod.lookup_shas(_summary(commit_shas=[HEAD_SHA])) == [HEAD_SHA]


def test_fetch_sends_only_newest_shas_but_tags_with_all(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    many = [f"{i:040x}" for i in range(250)]
    oldest = many[0]
    seen: dict[str, str] = {}

    def fake_get(url: str, token: str) -> Any:
        seen["url"] = url
        return _response(
            [_run("run-oldest", created_at="2026-10-01T09:00:00Z", head_sha=oldest)]
        )

    monkeypatch.setattr(mod, "_get_json", fake_get)
    result = mod.fetch_local_findings(
        repo="frontend",
        summary=_summary(commit_shas=many, head_sha=many[-1]),
        api_base_url="https://pr-bot.faire.team",
        token="t",
    )
    sent = urllib.parse.parse_qs(urllib.parse.urlparse(seen["url"]).query)["shas"]
    assert sent[0].split(",") == many[-mod.MAX_URL_SHAS :]
    assert len(seen["url"]) < 8000
    # A run on a commit too old for the URL (found by branch) is still `sha`.
    assert [r["match"] for r in result["runs"]] == ["sha"]


def test_build_url_sends_repo_branch_shas_and_author() -> None:
    url = mod.build_url(
        api_base_url="https://pr-bot.faire.team/",
        repo="frontend",
        branch="aodanxin/feature",
        shas=[FIRST_SHA, HEAD_SHA],
        author_github_login=PR_AUTHOR,
    )
    parsed = urllib.parse.urlparse(url)
    assert parsed.path == "/external/faire-review/local-findings"
    assert urllib.parse.parse_qs(parsed.query) == {
        "repo": ["frontend"],
        "branch": ["aodanxin/feature"],
        "shas": [f"{FIRST_SHA},{HEAD_SHA}"],
        "author_github_login": [PR_AUTHOR],
    }


def test_select_runs_keeps_every_run_and_tags_how_it_matched() -> None:
    response = _response(
        [
            _run("run-old", created_at="2026-10-01T09:00:00Z", head_sha=OTHER_SHA),
            _run("run-new", created_at="2026-10-02T09:00:00Z"),
        ]
    )
    status, reason, runs, truncated = mod.select_runs(
        response, pr_shas=[FIRST_SHA, HEAD_SHA], author_github_login=PR_AUTHOR
    )
    assert (status, reason, truncated) == ("ok", "", False)
    assert [(r["run_id"], r["match"]) for r in runs] == [
        ("run-old", "branch"),
        ("run-new", "sha"),
    ]


def test_select_runs_keeps_no_runs_without_the_author_filter_echo() -> None:
    """A PR Bot without the author filter returns everyone's runs."""
    response = _response([_run("run-1", created_at="2026-10-01T09:00:00Z")])
    del response["author_github_login"]
    status, _, runs, _ = mod.select_runs(
        response, pr_shas=[HEAD_SHA], author_github_login=PR_AUTHOR
    )
    assert status == "no_author_filter"
    assert runs == []


def test_fetch_skips_without_token(monkeypatch: pytest.MonkeyPatch) -> None:
    def _no_call(*_: Any) -> Any:
        raise AssertionError("must not call PR Bot")

    monkeypatch.setattr(mod, "_get_json", _no_call)
    result = mod.fetch_local_findings(
        repo="frontend", summary=_summary(), api_base_url="https://x", token=None
    )
    assert result["status"] == "skipped"
    assert result["runs"] == []


def test_fetch_fails_open_on_http_error(monkeypatch: pytest.MonkeyPatch) -> None:
    def _not_found(url: str, token: str) -> Any:
        raise urllib.error.HTTPError(url, 404, "Not Found", {}, io.BytesIO(b""))  # type: ignore[arg-type]

    monkeypatch.setattr(mod, "_get_json", _not_found)
    result = mod.fetch_local_findings(
        repo="frontend", summary=_summary(), api_base_url="https://x", token="t"
    )
    assert result["status"] == "error"
    assert "404" in result["reason"]
    assert result["runs"] == []


def _flaky_get(failures: list[Exception], response: Any) -> tuple[list[str], Any]:
    """A `_get_json` stand-in that raises each failure in turn, then answers."""
    calls: list[str] = []

    def _get(url: str, token: str) -> Any:
        calls.append(url)
        if failures:
            raise failures.pop(0)
        return response

    return calls, _get


def _http_error(code: int) -> urllib.error.HTTPError:
    return urllib.error.HTTPError("u", code, "err", {}, io.BytesIO(b""))  # type: ignore[arg-type]


def test_fetch_retries_503_then_succeeds(monkeypatch: pytest.MonkeyPatch) -> None:
    sleeps: list[float] = []
    monkeypatch.setattr(mod.time, "sleep", sleeps.append)
    calls, get = _flaky_get(
        [_http_error(503), urllib.error.URLError("reset")],
        {"runs": [], "truncated": False, "author_github_login": PR_AUTHOR},
    )
    monkeypatch.setattr(mod, "_get_json", get)
    result = mod.fetch_local_findings(
        repo="frontend", summary=_summary(), api_base_url="https://x", token="t"
    )
    assert result["status"] == "ok"
    assert len(calls) == 3
    assert sleeps == list(mod.RETRY_DELAYS_SECONDS)


def test_fetch_gives_up_after_retries(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(mod.time, "sleep", lambda _: None)
    calls, get = _flaky_get([_http_error(503) for _ in range(5)], None)
    monkeypatch.setattr(mod, "_get_json", get)
    result = mod.fetch_local_findings(
        repo="frontend", summary=_summary(), api_base_url="https://x", token="t"
    )
    assert result["status"] == "error"
    assert "503" in result["reason"]
    assert result["runs"] == []
    assert len(calls) == len(mod.RETRY_DELAYS_SECONDS) + 1


def test_fetch_does_not_retry_client_errors(monkeypatch: pytest.MonkeyPatch) -> None:
    def _no_sleep(_: float) -> None:
        raise AssertionError("must not retry a 400")

    monkeypatch.setattr(mod.time, "sleep", _no_sleep)
    calls, get = _flaky_get([_http_error(400)], None)
    monkeypatch.setattr(mod, "_get_json", get)
    result = mod.fetch_local_findings(
        repo="frontend", summary=_summary(), api_base_url="https://x", token="t"
    )
    assert result["status"] == "error"
    assert len(calls) == 1


def test_fetch_fails_open_on_incomplete_read(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(mod.time, "sleep", lambda _: None)
    calls, get = _flaky_get([http.client.IncompleteRead(b"") for _ in range(5)], None)
    monkeypatch.setattr(mod, "_get_json", get)
    result = mod.fetch_local_findings(
        repo="frontend", summary=_summary(), api_base_url="https://x", token="t"
    )
    assert result["status"] == "error"
    assert result["runs"] == []
    assert len(calls) == len(mod.RETRY_DELAYS_SECONDS) + 1


def test_select_runs_ignores_non_list_findings() -> None:
    response = {
        "author_github_login": PR_AUTHOR,
        "runs": [{"run_id": "r1", "branch": "b", "findings": 7}],
    }
    status, _, runs, _ = mod.select_runs(
        response, pr_shas=[HEAD_SHA], author_github_login=PR_AUTHOR
    )
    assert status == "ok"
    assert runs[0]["findings"] == []


def test_main_writes_file_and_always_exits_zero(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, capsys: Any
) -> None:
    summary_path = tmp_path / "pr_summary.json"
    summary_path.write_text(json.dumps(_summary()), encoding="utf-8")
    out = tmp_path / "local_findings.json"
    calls: list[tuple[str, str]] = []

    def _fake_get(url: str, token: str) -> Any:
        calls.append((url, token))
        return _response(
            [
                _run(
                    "run-1",
                    created_at="2026-10-01T09:00:00Z",
                    findings=[_finding("f-1"), _finding("f-2", posted=False)],
                )
            ]
        )

    monkeypatch.setattr(mod, "_get_json", _fake_get)
    monkeypatch.setenv("PR_BOT_AUTH_TOKEN", "secret")
    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")

    code = mod.main(
        ["--repo", "frontend", "--pr-summary", str(summary_path), "--out", str(out)]
    )

    assert code == 0
    assert calls[0][0].startswith(
        "https://pr-bot.example/external/faire-review/local-findings?"
    )
    assert calls[0][1] == "secret"
    written = json.loads(out.read_text(encoding="utf-8"))
    assert written["status"] == "ok"
    assert [r["run_id"] for r in written["runs"]] == ["run-1"]
    assert json.loads(capsys.readouterr().out) == {
        "status": "ok",
        "run_count": 1,
        "finding_count": 2,
    }


def test_main_with_missing_summary_still_exits_zero(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setenv("PR_BOT_AUTH_TOKEN", "secret")
    out = tmp_path / "local_findings.json"
    code = mod.main(
        [
            "--repo",
            "frontend",
            "--pr-summary",
            str(tmp_path / "missing.json"),
            "--out",
            str(out),
        ]
    )
    assert code == 0
    assert json.loads(out.read_text(encoding="utf-8"))["runs"] == []


# --- staging ------------------------------------------------------------------


def _local_payload() -> dict[str, Any]:
    status, _, runs, _ = mod.select_runs(
        _response(
            [
                _run(
                    "run-old",
                    created_at="2026-10-01T09:00:00Z",
                    findings=[
                        _finding("f-old", start_line=118, end_line=122),
                        _finding("f-hidden", posted=False),
                    ],
                ),
                _run(
                    "run-new",
                    created_at="2026-10-02T09:00:00Z",
                    findings=[_finding("f-new")],
                ),
            ]
        ),
        pr_shas=[HEAD_SHA],
        author_github_login=PR_AUTHOR,
    )
    assert status == "ok"
    return {"status": status, "runs": runs}


def test_stage_local_findings_keeps_only_posted_findings() -> None:
    staged = stage_pr_comments.stage_local_findings(
        _local_payload(), pr_author=PR_AUTHOR
    )
    assert [s["finding_id"] for s in staged] == ["f-old", "f-new"]
    first = staged[0]
    assert first["tool"] == first["author"] == first["source"] == "faire-review-local"
    assert first["id"] is None
    assert first["is_pr_author"] is False
    assert first["pr_author"] == PR_AUTHOR
    assert first["path"] == "packages/autobots/src/GET.ts"
    assert (first["line"], first["start_line"], first["end_line"]) == (118, 118, 122)
    assert first["outdated"] is False
    assert first["local_run_created_at"] == "2026-10-01T09:00:00Z"
    assert first["local_match"] == "sha"


def test_stage_main_appends_local_findings_after_comments(
    tmp_path: Path, capsys: Any
) -> None:
    comments = tmp_path / "pr_comments.json"
    comments.write_text(
        json.dumps(
            {
                "review_comments": [
                    {
                        "id": 7,
                        "path": "a.ts",
                        "line": 3,
                        "body": "Guard against null.",
                        "author": "faire-review[bot]",
                        "subject_type": "line",
                    }
                ],
                "issue_comments": [],
            }
        ),
        encoding="utf-8",
    )
    local = tmp_path / "local_findings.json"
    local.write_text(json.dumps(_local_payload()), encoding="utf-8")
    out = tmp_path / "staged.json"

    code = stage_pr_comments.main(
        [
            "--comments-in",
            str(comments),
            "--comments-out",
            str(out),
            "--local-findings",
            str(local),
        ]
    )

    assert code == 0
    staged = json.loads(out.read_text(encoding="utf-8"))["comments"]
    assert [s["tool"] for s in staged] == [
        "faire-review",
        "faire-review-local",
        "faire-review-local",
    ]
    assert json.loads(capsys.readouterr().out)["by_tool"] == {
        "faire-review": 1,
        "faire-review-local": 2,
    }


def test_stage_main_without_local_findings_file_is_unchanged(tmp_path: Path) -> None:
    comments = tmp_path / "pr_comments.json"
    comments.write_text(
        json.dumps({"review_comments": [], "issue_comments": []}), encoding="utf-8"
    )
    out = tmp_path / "staged.json"
    code = stage_pr_comments.main(
        [
            "--comments-in",
            str(comments),
            "--comments-out",
            str(out),
            "--local-findings",
            str(tmp_path / "absent.json"),
        ]
    )
    assert code == 0
    assert json.loads(out.read_text(encoding="utf-8")) == {"comments": []}


# --- one judgment per concern, newest finding ---------------------------------


def test_local_concern_uses_the_newest_runs_finding_as_representative() -> None:
    staged = stage_pr_comments.stage_local_findings(_local_payload())
    comments = [{**c, "idx": i} for i, c in enumerate(staged)]
    # The LLM asks for the older finding; the newest run must win.
    clusters = [{"member_idxs": [0, 1], "representative_idx": 0}]
    [concern] = prepare_concern_representatives.build_concerns(comments, clusters)
    assert concern["member_idxs"] == [0, 1]
    assert concern["representative"]["finding_id"] == "f-new"


def test_local_and_ci_faire_review_never_share_a_concern() -> None:
    staged = stage_pr_comments.stage_local_findings(_local_payload())
    ci = {
        "id": 9,
        "tool": "faire-review",
        "author": "faire-review[bot]",
        "source": "faire-review[bot]",
        "body": "same concern",
    }
    comments = [{**c, "idx": i} for i, c in enumerate([ci, *staged])]
    concerns = prepare_concern_representatives.build_concerns(
        comments, [{"member_idxs": [0, 1, 2], "representative_idx": 0}]
    )
    assert sorted(c["tool"] for c in concerns) == ["faire-review", "faire-review-local"]


# --- assemble and post --------------------------------------------------------


def _assemble_local(tmp_path: Path) -> list[dict[str, Any]]:
    staged = stage_pr_comments.stage_local_findings(_local_payload())
    comments = [{**c, "idx": i} for i, c in enumerate(staged)]
    concerns = prepare_concern_representatives.build_concerns(comments, [])
    concern_map = tmp_path / "concern_map.json"
    concern_map.write_text(json.dumps({"concerns": concerns}), encoding="utf-8")
    primary = tmp_path / "acceptance"
    primary.mkdir()
    for concern in concerns:
        idx = concern["representative_idx"]
        (primary / f"{idx}.json").write_text(
            json.dumps(
                {
                    "idx": idx,
                    "actionable": True,
                    "addressed_level": "full",
                    "confidence": 0.9,
                    "reasoning": "The merged GET binds each SHA list once.",
                }
            ),
            encoding="utf-8",
        )
    return assemble_acceptance_verdicts.assemble(
        concern_map_path=concern_map,
        primary_dir=primary,
        regraded_dir=tmp_path / "acceptance_regraded",
    )["verdicts"]


def test_assemble_carries_finding_id_and_poster_sends_it_without_comment_url(
    tmp_path: Path,
) -> None:
    verdicts = _assemble_local(tmp_path)
    assert [v["finding_id"] for v in verdicts] == ["f-old", "f-new"]
    verdicts_path = tmp_path / "verdicts.json"
    verdicts_path.write_text(json.dumps({"verdicts": verdicts}), encoding="utf-8")

    rows = post_acceptance_verdicts.build_verdict_rows(
        verdicts_path=verdicts_path,
        repo="frontend",
        pr_number=93048,
        merge_sha=HEAD_SHA,
        created_at="2026-11-06T00:00:00Z",
    )

    assert [r["finding_id"] for r in rows] == ["f-old", "f-new"]
    assert all("comment_url" not in r for r in rows)
    assert {r["source"] for r in rows} == {"faire-review-local"}
    assert rows[0]["path"] == "packages/autobots/src/GET.ts"


@pytest.mark.parametrize(
    "error",
    [
        urllib.error.HTTPError("u", 400, "Bad Request", {}, io.BytesIO(b"")),  # type: ignore[arg-type]
        TimeoutError("read timed out"),
        ConnectionResetError("reset"),
        http.client.IncompleteRead(b""),
    ],
)
def test_local_batch_failure_keeps_comment_verdicts(
    monkeypatch: pytest.MonkeyPatch, error: Exception
) -> None:
    comment_row = {"source": "faire-review[bot]", "comment_url": "https://x/1"}
    local_row = {"source": "faire-review-local", "finding_id": "f-new"}
    posted: list[list[dict[str, Any]]] = []

    def _fake_post(batch: list[dict[str, Any]], **kwargs: Any) -> None:
        if any("finding_id" in row for row in batch):
            raise error
        posted.append(batch)
        kwargs["summary"]["received"] += len(batch)
        kwargs["summary"]["emitted"] += len(batch)

    monkeypatch.setattr(post_acceptance_verdicts, "_post_batch", _fake_post)
    summary = post_acceptance_verdicts.post_verdicts(
        rows=[local_row, comment_row],
        api_base_url="https://x",
        token="t",
        run_id="r",
        run_mode="production",
    )
    assert posted == [[comment_row]]
    assert summary["batches"] == 2
    assert summary["emitted"] == 1
    assert summary["local_failed"] == 1


# --- profile wiring -------------------------------------------------------------

_PROFILE = Path(__file__).parents[3] / "evaluate-comment-acceptance.yaml"


def _ops() -> dict[str, Any]:
    return yaml.safe_load(_PROFILE.read_text())["operations"]


def test_fetch_local_findings_runs_after_pr_metadata_in_pr_mode_only() -> None:
    op = _ops()["fetch_local_findings"]
    assert op["depends_on"] == ["fetch_pr_metadata"]
    assert op["when"] == "{{ pr_number is not none }}"
    assert op["script"] == "reviews/scripts/fetch_local_findings.py"
    assert op["args"]["out"].endswith("/local_findings.json")
    assert _ops()["stage_pr_comments"]["args"]["local-findings"].endswith(
        "/local_findings.json"
    )


def _render(op: str, tool: str) -> str:
    comment = {
        "tool": tool,
        "author": tool,
        "idx": 0,
        "body": "b",
        "is_bot": True,
        "is_pr_author": False,
        "outdated": False,
    }
    return (
        Environment()
        .from_string(_ops()[op]["prompt"])
        .render(
            repo="frontend", resolve_target_id={"target_id": "pr_1"}, comment=comment
        )
    )


@pytest.mark.parametrize(
    "op", ["classify_actionability", "evaluate_acceptance", "grade_low_confidence"]
)
def test_judge_prompts_explain_local_snapshot_only_for_local_findings(op: str) -> None:
    local = _render(op, "faire-review-local")
    ci = _render(op, "faire-review")
    assert "earlier local snapshot" in local.lower()
    assert "earlier local snapshot" not in ci.lower()


def test_post_verdicts_declares_local_failed_output() -> None:
    outputs = _ops()["post_acceptance_verdicts"]["outputs"]
    assert outputs["local_failed"]["type"] == "number"
