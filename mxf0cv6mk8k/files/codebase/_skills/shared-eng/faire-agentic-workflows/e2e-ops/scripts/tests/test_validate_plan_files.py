"""Unit tests for scripts/validate_plan_files.py."""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / "validate_plan_files.py"


def _load_module():
    if str(SCRIPT.parent) not in sys.path:
        sys.path.insert(0, str(SCRIPT.parent))
    spec = importlib.util.spec_from_file_location("validate_plan_files", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _valid_deduped() -> dict:
    return {
        "revert_commits": [],
        "re_jail_tests": [],
        "followups": [],
        "result_count": 0,
        "invalid_result_count": 0,
    }


def _valid_plan() -> dict:
    return {
        "mode": "production",
        "repo": "backend",
        "repo_to_bisect_path": "/backend",
        "trigger_from": None,
        "trigger_commit": "abc123",
        "e2e_project": "admin-e2e",
        "e2e_report_url": None,
        "investigation_missing": False,
        "revert_count": 1,
        "re_jail_count": 0,
        "revert_entries": [
            {
                "commit_sha": "abc123",
                "status": "planned",
                "revertPr": None,
            }
        ],
        "re_jail_entries": [],
        "skipped_reverts": [],
    }


def _write(tmp: Path, deduped: object | None, plan: object | None) -> Path:
    if deduped is not None:
        (tmp / "deduped-results.json").write_text(json.dumps(deduped))
    if plan is not None:
        (tmp / "revert-dispatch-plan.json").write_text(json.dumps(plan))
    return tmp


def test_valid_plan_files_pass(tmp_path: Path) -> None:
    module = _load_module()
    artifacts = _write(tmp_path, _valid_deduped(), _valid_plan())
    assert module.validate_plan_files(artifacts) == []
    assert module.main(["--artifacts-path", str(artifacts)]) == 0


def test_revert_entry_may_carry_open_fix_prs(tmp_path: Path) -> None:
    module = _load_module()
    plan = _valid_plan()
    plan["revert_entries"][0]["open_fix_prs"] = [
        {
            "number": 96220,
            "url": "https://github.com/Faire/frontend/pull/96220",
            "title": "[LQ-1940] Fix FRA brand onboarding E2E for optional SIREN",
        },
        {"number": 96288, "url": "https://github.com/Faire/frontend/pull/96288"},
    ]
    _write(tmp_path, _valid_deduped(), plan)
    assert module.validate_plan_files(tmp_path) == []


def test_malformed_open_fix_prs_fail(tmp_path: Path) -> None:
    module = _load_module()
    plan = _valid_plan()
    plan["revert_entries"][0]["open_fix_prs"] = [{"number": 96220}]
    _write(tmp_path, _valid_deduped(), plan)
    errors = module.validate_plan_files(tmp_path)
    assert any(
        "open_fix_prs[0] missing required fields: url" in error for error in errors
    )


def test_missing_files_fail(tmp_path: Path) -> None:
    module = _load_module()
    errors = module.validate_plan_files(tmp_path)
    assert any(error.startswith("deduped-results.json:") for error in errors)
    assert any(error.startswith("revert-dispatch-plan.json:") for error in errors)
    assert module.main(["--artifacts-path", str(tmp_path)]) == 1


def test_malformed_json_fails(tmp_path: Path) -> None:
    module = _load_module()
    (tmp_path / "deduped-results.json").write_text("{")
    (tmp_path / "revert-dispatch-plan.json").write_text(json.dumps(_valid_plan()))
    errors = module.validate_plan_files(tmp_path)
    assert any("malformed JSON" in error for error in errors)


def test_wrong_shape_fails(tmp_path: Path) -> None:
    module = _load_module()
    _write(tmp_path, {"revert_commits": []}, {"revert_entries": []})
    errors = module.validate_plan_files(tmp_path)
    assert any(
        "deduped-results.json missing required fields" in error for error in errors
    )
    assert any(
        "revert-dispatch-plan.json missing required fields" in error for error in errors
    )


def test_missing_revert_entry_fields_fail(tmp_path: Path) -> None:
    module = _load_module()
    plan = _valid_plan()
    plan["revert_entries"] = [{"commit_sha": "abc"}]
    _write(tmp_path, _valid_deduped(), plan)
    errors = module.validate_plan_files(tmp_path)
    assert any("missing required fields" in error for error in errors)
