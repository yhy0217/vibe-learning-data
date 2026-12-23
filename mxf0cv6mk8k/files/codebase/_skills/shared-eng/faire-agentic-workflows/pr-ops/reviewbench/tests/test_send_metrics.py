import sys
import urllib.error
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import send_metrics  # noqa: E402

_RUN = {
    "pr_count": 25,
    "macro": {"grounded_recall": 0.2, "augmented_recall": None},
    "micro": {"grounded_recall": 0.25, "augmented_recall": 0.3},
    "statuses": {"matched_tp": 7, "novel_fp": 1},
    "cost_usd": 24.35,
    "duration_s": 600,
    "failed_attempts": 0,
    "failed_cost_usd": 0.0,
}


def _by_key(series: list[dict]) -> dict[tuple[str, tuple[str, ...]], float]:
    return {(s["metric"], tuple(s["tags"])): s["points"][0][1] for s in series}


def test_series_has_one_gauge_per_number_and_skips_missing_values() -> None:
    series = send_metrics.build_series(_RUN, ["repo:shared-eng"], 100)
    values = _by_key(series)
    prefix = "faire_review.reviewbench"
    assert (
        values[(f"{prefix}.grounded_recall", ("repo:shared-eng", "average:macro"))]
        == 0.2
    )
    assert values[(f"{prefix}.findings", ("repo:shared-eng", "outcome:novel_fp"))] == 1
    assert values[(f"{prefix}.review_minutes", ("repo:shared-eng",))] == 10
    assert (
        f"{prefix}.augmented_recall",
        ("repo:shared-eng", "average:macro"),
    ) not in values
    assert all(s["type"] == "gauge" and s["points"][0][0] == 100 for s in series)


def test_missing_key_fails(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv("DD_API_KEY", raising=False)
    with pytest.raises(SystemExit, match="DD_API_KEY is not set"):
        send_metrics.main([str(tmp_path)])


def test_unreadable_run_fails(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("DD_API_KEY", "k")
    with pytest.raises(FileNotFoundError):
        send_metrics.main([str(tmp_path)])


def test_refused_request_fails(monkeypatch: pytest.MonkeyPatch) -> None:
    def refuse(request, timeout):
        raise urllib.error.HTTPError(request.full_url, 403, "Forbidden", None, None)

    monkeypatch.setattr(send_metrics.urllib.request, "urlopen", refuse)
    with pytest.raises(urllib.error.HTTPError):
        send_metrics.send([], "bad-key", "datadoghq.com")
