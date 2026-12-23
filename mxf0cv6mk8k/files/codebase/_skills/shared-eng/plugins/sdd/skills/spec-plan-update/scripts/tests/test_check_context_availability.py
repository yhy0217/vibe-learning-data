"""Tests for check-context-availability.py (loaded via importlib)."""

from __future__ import annotations

import importlib.util
import json
import os
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest

_HERE = Path(__file__).resolve().parent
_SCRIPT = _HERE.parent / "check-context-availability.py"


def _load_module():
    spec = importlib.util.spec_from_file_location(
        "_check_context_availability", _SCRIPT
    )
    module = importlib.util.module_from_spec(spec)  # type: ignore[arg-type]
    spec.loader.exec_module(module)  # type: ignore[union-attr]
    return module


@pytest.fixture(scope="module")
def cca():
    return _load_module()


def _make_spec_dir(
    tmp_path: Path,
    *,
    slack_channel: str | None = None,
    execution_engine: str | None = None,
) -> Path:
    spec_dir = tmp_path / "20260415-false-oos-nudge"
    spec_dir.mkdir(parents=True)
    spec_payload: dict = {"spec": {"id": spec_dir.name, "version": "1.0.0"}}
    if slack_channel:
        spec_payload["spec"]["slack_channel"] = {"id": slack_channel, "name": "spec"}
    if execution_engine is not None:
        spec_payload["execution_engine"] = execution_engine
    (spec_dir / "spec.json").write_text(json.dumps(spec_payload))
    return spec_dir


def _write(path: Path, payload: object, *, age_days: int | None = None) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload))
    if age_days is not None:
        ts = time.time() - age_days * 86_400
        os.utime(path, (ts, ts))


def test_all_sources_missing(tmp_path: Path, cca) -> None:
    spec_dir = _make_spec_dir(tmp_path)
    report = cca.build_report(spec_dir)
    assert report["spec_id"] == spec_dir.name
    sources = report["sources"]
    assert sources["deviation_records"]["present"] is False
    assert sources["discover_candidates"]["present"] is False
    assert sources["slack_channel"]["configured"] is False


def test_fresh_deviations_and_candidates(tmp_path: Path, cca) -> None:
    spec_dir = _make_spec_dir(tmp_path, slack_channel="C0123ABCD")
    _write(
        spec_dir / ".local" / "spec-apply" / "deviation-records.json",
        {"records": [{"task_id": "P1.BE.1"}, {"task_id": "P1.BE.2"}]},
        age_days=1,
    )
    _write(
        spec_dir / ".local" / "spec-discover-work" / "candidates.json",
        {"candidates": [{"pr_url": "x"}, {"pr_url": "y"}, {"pr_url": "z"}]},
        age_days=0,
    )

    report = cca.build_report(spec_dir)
    sources = report["sources"]
    assert sources["deviation_records"]["present"] is True
    assert sources["deviation_records"]["record_count"] == 2
    assert sources["deviation_records"]["is_stale"] is False
    assert sources["discover_candidates"]["present"] is True
    assert sources["discover_candidates"]["candidate_count"] == 3
    assert sources["slack_channel"]["configured"] is True
    assert sources["slack_channel"]["channel_id"] == "C0123ABCD"


def test_stale_deviations_and_candidates(tmp_path: Path, cca) -> None:
    spec_dir = _make_spec_dir(tmp_path)
    _write(
        spec_dir / ".local" / "spec-apply" / "deviation-records.json",
        {"records": []},
        age_days=14,
    )
    _write(
        spec_dir / ".local" / "spec-discover-work" / "candidates.json",
        {"candidates": []},
        age_days=14,
    )

    report = cca.build_report(spec_dir)
    sources = report["sources"]
    assert sources["deviation_records"]["is_stale"] is True
    assert sources["discover_candidates"]["is_stale"] is True


def test_handles_corrupted_json(tmp_path: Path, cca) -> None:
    spec_dir = _make_spec_dir(tmp_path)
    bad_path = spec_dir / ".local" / "spec-apply" / "deviation-records.json"
    bad_path.parent.mkdir(parents=True)
    bad_path.write_text("{not json")
    report = cca.build_report(spec_dir)
    assert report["sources"]["deviation_records"]["present"] is False


def test_render_checklist_strings(tmp_path: Path, cca) -> None:
    spec_dir = _make_spec_dir(tmp_path, slack_channel="C9")
    _write(
        spec_dir / ".local" / "spec-apply" / "deviation-records.json",
        {"records": [{"task_id": "x"}]},
        age_days=2,
    )
    report = cca.build_report(spec_dir)
    text = cca.render_checklist(report)
    assert "Available context for" in text
    assert "[OK]" in text
    assert "[MISS]" in text  # candidates missing
    assert "Slack channel configured" in text


def test_now_argument_controls_age(tmp_path: Path, cca) -> None:
    spec_dir = _make_spec_dir(tmp_path)
    _write(
        spec_dir / ".local" / "spec-apply" / "deviation-records.json",
        {"records": [{"task_id": "x"}]},
        age_days=3,
    )
    fixed_now = datetime.now(tz=timezone.utc) + timedelta(days=10)
    report = cca.build_report(spec_dir, now=fixed_now)
    assert report["sources"]["deviation_records"]["stale_days"] >= 13
    assert report["sources"]["deviation_records"]["is_stale"] is True


def test_execution_engine_defaults_to_samurai_when_absent(tmp_path: Path, cca) -> None:
    spec_dir = _make_spec_dir(tmp_path)
    report = cca.build_report(spec_dir)
    assert report["execution_engine"] == "samurai"


def test_execution_engine_reads_orca_from_spec_json(tmp_path: Path, cca) -> None:
    spec_dir = _make_spec_dir(tmp_path, execution_engine="orca")
    report = cca.build_report(spec_dir)
    assert report["execution_engine"] == "orca"
