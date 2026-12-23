import json
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import record_mq_culprit_results as record  # noqa: E402

UPLOAD = record.UPLOAD_SCRIPT


def verdict(pr_number: int, is_culprit: bool = False, confidence: str = "high") -> dict:
    return {
        "pr": f"https://github.com/Faire/backend/pull/{pr_number}",
        "pr_number": pr_number,
        "is_culprit": is_culprit,
        "confidence": confidence,
        "justification": f"evidence for {pr_number}",
    }


@pytest.fixture
def backend_dir(tmp_path: Path) -> Path:
    script = tmp_path / UPLOAD
    script.parent.mkdir(parents=True)
    script.write_text(
        '#!/usr/bin/env bash\necho "UPLOADED $1 $2"\nexit "${UPLOAD_EXIT:-0}"\n'
    )
    script.chmod(0o755)
    return tmp_path


def run(
    backend_dir: Path, capsys, first, escalation=(), attempted=False
) -> tuple[int, dict]:
    code = record.main(
        [
            "--backend-dir",
            str(backend_dir),
            "--test-run-id",
            "run-1",
            "--pr-numbers",
            "1, 2",
            "--first-verdicts",
            json.dumps(first),
            "--escalation-verdicts",
            json.dumps(list(escalation)),
            "--escalation-attempted",
            "true" if attempted else "false",
        ]
    )
    out = capsys.readouterr().out
    return code, json.loads(out) if out else {}


def test_uses_escalation_when_it_covers_every_pr(backend_dir, capsys):
    first = [verdict(1, True, "medium"), verdict(2)]
    escalation = [verdict(2), verdict(1, True, "high")]
    code, result = run(backend_dir, capsys, first, escalation, attempted=True)

    assert code == 0
    assert result["decision_source"] == "agent_escalation"
    assert result["escalation"] == "yes"
    assert result["culprits"] == [{"pr_number": 1, "confidence": "high"}]
    written = json.loads(
        (backend_dir / ".tmp/mq_failure_analysis/run-1/1.json").read_text()
    )
    assert written["decision_source"] == "agent_escalation"
    assert result["upload"] == {"exit_code": 0, "output": "UPLOADED run-1 2"}


@pytest.mark.parametrize(
    "escalation",
    [[verdict(1), verdict(1)], [verdict(1)], []],
    ids=["duplicate", "missing", "empty"],
)
def test_keeps_first_analysis_when_escalation_does_not_cover_batch(
    backend_dir, capsys, escalation
):
    first = [verdict(1, True, "low"), verdict(2)]
    code, result = run(backend_dir, capsys, first, escalation, attempted=True)

    assert code == 0
    assert result["decision_source"] == "agent"
    assert result["escalation"] == "failed"
    assert result["culprits"] == [{"pr_number": 1, "confidence": "low"}]


def test_reports_no_escalation_when_not_needed(backend_dir, capsys):
    code, result = run(backend_dir, capsys, [verdict(1), verdict(2)])

    assert code == 0
    assert result["escalation"] == "no"
    assert result["culprits"] == []


def test_reports_upload_failure_without_failing(backend_dir, capsys, monkeypatch):
    monkeypatch.setenv("UPLOAD_EXIT", "1")
    code, result = run(backend_dir, capsys, [verdict(1), verdict(2)])

    assert code == 0
    assert result["upload"]["exit_code"] == 1


def test_fails_when_first_analysis_misses_a_pr(backend_dir, capsys):
    code, result = run(backend_dir, capsys, [verdict(1)])

    assert code == 1
    assert result == {}
    assert not (backend_dir / ".tmp").exists()


def test_reports_failed_when_attempted_escalation_returned_nothing(backend_dir, capsys):
    code, result = run(backend_dir, capsys, [verdict(1), verdict(2)], attempted=True)

    assert code == 0
    assert result["escalation"] == "failed"
    assert result["decision_source"] == "agent"


@pytest.mark.parametrize(
    "escalation",
    [
        [verdict(1), {"is_culprit": True}],
        [verdict(1), {**verdict(2), "pr_number": "2"}],
        [verdict(1), verdict(2), {"is_culprit": True}],
        [verdict(1), verdict(2), {**verdict(3), "pr_number": [3]}],
        [verdict(1), verdict(2), "not a verdict"],
    ],
    ids=[
        "missing-pr-number",
        "string-pr-number",
        "extra-without-pr-number",
        "extra-list-pr-number",
        "extra-non-dict",
    ],
)
def test_keeps_first_analysis_when_escalation_is_malformed(
    backend_dir, capsys, escalation
):
    code, result = run(
        backend_dir, capsys, [verdict(1), verdict(2)], escalation, attempted=True
    )

    assert code == 0
    assert result["decision_source"] == "agent"
    assert result["escalation"] == "failed"


def test_reports_verdicts_when_upload_script_cannot_run(backend_dir, capsys):
    (backend_dir / UPLOAD).unlink()
    code, result = run(backend_dir, capsys, [verdict(1, True), verdict(2)])

    assert code == 0
    assert result["upload"]["exit_code"] == -1
    assert result["culprits"] == [{"pr_number": 1, "confidence": "high"}]


def test_ignores_verdicts_for_prs_outside_the_batch(backend_dir, capsys):
    first = [verdict(1, True), verdict(2), verdict(3, True)]
    escalation = [verdict(1), verdict(2, True, "medium"), verdict(4)]
    code, result = run(backend_dir, capsys, first, escalation, attempted=True)

    assert code == 0
    assert result["decision_source"] == "agent_escalation"
    assert [v["pr_number"] for v in result["verdicts"]] == [1, 2]
    assert result["upload"] == {"exit_code": 0, "output": "UPLOADED run-1 2"}
    assert not (backend_dir / ".tmp/mq_failure_analysis/run-1/4.json").exists()
