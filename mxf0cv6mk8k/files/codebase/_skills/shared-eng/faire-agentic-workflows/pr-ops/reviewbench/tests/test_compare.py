import json
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import compare  # noqa: E402


def _write_run(root: Path, recall: float, cost: float, statuses: list[str]) -> Path:
    metrics = {
        "grounded_precision": 0.5,
        "grounded_recall": recall,
        "augmented_precision": 0.6,
        "augmented_recall": None,
    }
    scoring = root / "scoring"
    scoring.mkdir(parents=True)
    (scoring / "results.json").write_text(
        json.dumps(
            {
                "pr_count": 2,
                "macro": {"overall": metrics},
                "micro": {"overall": metrics},
            }
        )
    )
    (scoring / "results.details.json").write_text(
        json.dumps([{"candidate_findings": [{"status": s} for s in statuses]}])
    )
    out = root / "work" / "0" / "out" / "pr"
    out.mkdir(parents=True)
    (out / "run.json").write_text(json.dumps({"cost_usd": cost, "duration_s": 120}))
    failed = root / "work" / "0" / "failed-1" / "pr"
    failed.mkdir(parents=True)
    (failed / "run.json").write_text(json.dumps({"cost_usd": 0.25}))
    return root


def test_report_without_baseline_has_no_change_column(tmp_path: Path) -> None:
    run = _write_run(tmp_path / "a", 0.4, 1.5, ["matched_tp", "novel_fp"])
    report = compare.render(compare.load_run(run), None, "T")
    assert "Change" not in report
    assert "No baseline run to compare with." in report
    assert "| Grounded recall (macro) | 40.0% |" in report
    assert "$1.50" in report
    assert "1 failed attempt(s) costing at least $0.25 more" in report
    assert (
        "- **novel_fp**: Matches no expert finding; the judge says it is not." in report
    )


def test_report_with_baseline_shows_delta_and_missing_values(tmp_path: Path) -> None:
    new = _write_run(tmp_path / "new", 0.5, 2.0, ["matched_tp"])
    old = _write_run(tmp_path / "old", 0.4, 1.0, ["matched_fp", "matched_fp"])
    report = compare.render(compare.load_run(new), compare.load_run(old), "T")
    assert "| Grounded recall (macro) | 50.0% | 40.0% | +10.0 pts |" in report
    assert "| Augmented recall (macro) | — | — | — |" in report
    assert "| matched_fp | 0 | 2 |" in report


def test_missing_baseline_scores_are_reported_not_fatal(
    tmp_path: Path, capsys: pytest.CaptureFixture[str]
) -> None:
    run = _write_run(tmp_path / "a", 0.4, 1.0, [])
    assert compare.main([str(run), "--baseline", str(tmp_path / "none")]) == 0
    captured = capsys.readouterr()
    assert "no baseline" in captured.err
    assert "Change" not in captured.out


@pytest.mark.parametrize(
    "content",
    [
        "{trunc",
        '{"pr_count": 1}',
        '{"macro": {"overall": {}}, "micro": {"overall": {}}}',
    ],
)
def test_unreadable_baseline_is_reported_not_fatal(
    tmp_path: Path, capsys: pytest.CaptureFixture[str], content: str
) -> None:
    run = _write_run(tmp_path / "a", 0.4, 1.0, [])
    bad = tmp_path / "bad" / "scoring"
    bad.mkdir(parents=True)
    (bad / "results.json").write_text(content)
    assert compare.main([str(run), "--baseline", str(tmp_path / "bad")]) == 0
    assert "no baseline" in capsys.readouterr().err
