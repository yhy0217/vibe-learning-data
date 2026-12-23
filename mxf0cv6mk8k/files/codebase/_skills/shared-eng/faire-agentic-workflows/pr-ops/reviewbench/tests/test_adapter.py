"""Tests for the ReviewBench adapter (no model calls: faire-agent is a fake)."""

from __future__ import annotations

import json
import os
import subprocess
import sys
import textwrap
from pathlib import Path

import pytest

_REVIEWBENCH_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(_REVIEWBENCH_DIR))

import adapter  # noqa: E402

HEAD = "b" * 40
BASE = "a" * 40
PR = {"repo": "https://github.com/o/r", "pr_number": 7, "base": BASE, "head": HEAD}


def test_to_findings_maps_fields() -> None:
    surviving = [
        {
            "id": "1",
            "file_path": "./src/a.go",
            "line_range": [10, 12],
            "description": " Nil map write. ",
        }
    ]

    result = adapter.to_findings(surviving, PR, "faire-review")

    assert result == {
        "pr": PR,
        "agent": "faire-review",
        "findings": [
            {
                "file": "src/a.go",
                "start_line": 10,
                "end_line": 12,
                "message": "Nil map write.",
                "producer": "faire-review",
            }
        ],
    }


@pytest.mark.parametrize(
    ("line_range", "expected"),
    [
        ([5], (5, 5)),
        ([9, 3], (3, 9)),
        ([], None),
        ([0, 2], None),
        ([1, 2, 3], None),
        (["1"], None),
        ([True], None),
        (None, None),
    ],
)
def test_line_range(line_range: object, expected: tuple[int, int] | None) -> None:
    assert adapter._line_range(line_range) == expected


@pytest.mark.parametrize(
    "finding",
    [
        {"file_path": "", "line_range": [1, 1], "description": "x"},
        {"file_path": "./", "line_range": [1, 1], "description": "x"},
        {"file_path": "a.py", "line_range": [1, 1], "description": "  "},
        {"file_path": "a.py", "description": "x"},
    ],
)
def test_to_findings_skips_findings_the_judge_cannot_match(finding: dict) -> None:
    assert adapter.to_findings([finding], PR, "faire-review")["findings"] == []


def test_repo_name() -> None:
    assert adapter._repo_name("owner/my repo!") == "my_repo_"


def _fake_faire_agent(
    tmp_path: Path, surviving: dict | None, exit_code: int = 0
) -> Path:
    """A faire-agent that writes the orchestrator's local-mode artifacts.

    As faire-agent does, a failed run's `results` hold only the error, and its
    `operations` hold the operations that finished.
    """
    payload = json.dumps(surviving) if surviving is not None else ""
    results = (
        [{"total_cost_usd": 0.5}, {"total_cost_usd": 0.25}, {"skipped": True}]
        if exit_code == 0
        else [{"success": False, "error": "boom"}]
    )
    script = tmp_path / "faire-agent"
    script.write_text(
        textwrap.dedent(
            f"""\
            #!{sys.executable}
            import json, pathlib, sys
            args = sys.argv
            out = pathlib.Path(args[args.index("--output") + 1])
            out.write_text(json.dumps({{
                "results": {results!r},
                "operations": {{"loop": {{"total_cost_usd": 0.75, "iterations": [{{"total_cost_usd": 0.5}}]}}}},
            }}))
            payload = {payload!r}
            if payload:
                conflict = out.parent / "conflict"
                conflict.mkdir(parents=True, exist_ok=True)
                (conflict / "surviving_findings.json").write_text(payload)
            sys.exit({exit_code})
            """
        )
    )
    script.chmod(0o755)
    return script


def _run_adapter(
    tmp_path: Path,
    faire_agent: Path,
    pr_json: str | None = None,
    unset: tuple[str, ...] = (),
    pr_number: str = "7",
) -> tuple[int, Path]:
    repo = tmp_path / "repo"
    repo.mkdir()
    pr_dir = tmp_path / "pr"
    pr_dir.mkdir()
    (pr_dir / "pr.json").write_text(
        pr_json or json.dumps({**PR, "nwo": "o/r", "title": "t", "body": ""})
    )
    out = tmp_path / "out"
    out.mkdir()
    env = {
        **os.environ,
        "FAIRE_AGENT_BIN": str(faire_agent),
        "RB_REPO": str(repo),
        "RB_NWO": "o/r",
        "RB_PR_NUMBER": pr_number,
        "RB_BASE": BASE,
        "RB_HEAD": HEAD,
        "RB_AGENT": "faire-review",
        "RB_PR_JSON": str(pr_dir / "pr.json"),
        "RB_OUT": str(out / "findings.json"),
    }
    for name in unset:
        env.pop(name)
    proc = subprocess.run(
        [sys.executable, str(_REVIEWBENCH_DIR / "adapter.py")], env=env, check=False
    )
    return proc.returncode, out


def test_main_writes_findings_and_run_summary(tmp_path: Path) -> None:
    surviving = {
        "findings": [
            {"file_path": "x.py", "line_range": [3, 4], "description": "Off by one."}
        ]
    }

    code, out = _run_adapter(tmp_path, _fake_faire_agent(tmp_path, surviving))

    assert code == 0
    findings = json.loads((out / "findings.json").read_text())
    assert findings["pr"]["head"] == HEAD and findings["pr"]["pr_number"] == 7
    assert findings["findings"][0]["file"] == "x.py"
    summary = json.loads((out / "run.json").read_text())
    assert summary["status"] == "ok"
    assert summary["cost_usd"] == 0.75
    assert (tmp_path / "repo" / ".agents" / "skills").is_dir()


def test_main_fails_without_findings_file(tmp_path: Path) -> None:
    code, out = _run_adapter(tmp_path, _fake_faire_agent(tmp_path, None))

    assert code == 1
    assert not (out / "findings.json").exists()
    assert json.loads((out / "run.json").read_text())["status"] == "failed"


def test_main_fails_when_faire_agent_fails(tmp_path: Path) -> None:
    code, out = _run_adapter(
        tmp_path, _fake_faire_agent(tmp_path, {"findings": []}, exit_code=3)
    )

    assert code == 1
    summary = json.loads((out / "run.json").read_text())
    assert "exit 3" in summary["error"]
    assert summary["cost_usd"] == 0.75


def test_main_reports_a_missing_variable_in_run_summary(tmp_path: Path) -> None:
    code, out = _run_adapter(
        tmp_path, _fake_faire_agent(tmp_path, {"findings": []}), unset=("RB_BASE",)
    )

    assert code == 1
    summary = json.loads((out / "run.json").read_text())
    assert summary["status"] == "failed"
    assert summary["error"] == "RB_BASE is not set"


def test_main_reports_a_pr_json_that_is_not_an_object(tmp_path: Path) -> None:
    code, out = _run_adapter(
        tmp_path, _fake_faire_agent(tmp_path, {"findings": []}), pr_json="[]"
    )

    assert code == 1
    summary = json.loads((out / "run.json").read_text())
    assert summary["status"] == "failed"
    assert "is not a JSON object" in summary["error"]


def test_main_reports_a_faire_agent_that_cannot_run(tmp_path: Path) -> None:
    code, out = _run_adapter(tmp_path, tmp_path / "no-such-faire-agent")

    assert code == 1
    summary = json.loads((out / "run.json").read_text())
    assert summary["status"] == "failed"
    assert "cannot run" in summary["error"]


def test_main_reports_a_pr_number_that_is_not_an_integer(tmp_path: Path) -> None:
    code, out = _run_adapter(
        tmp_path, _fake_faire_agent(tmp_path, {"findings": []}), pr_number="seven"
    )

    assert code == 1
    summary = json.loads((out / "run.json").read_text())
    assert summary["status"] == "failed"
    assert summary["error"] == "RB_PR_NUMBER is not an integer: 'seven'"
