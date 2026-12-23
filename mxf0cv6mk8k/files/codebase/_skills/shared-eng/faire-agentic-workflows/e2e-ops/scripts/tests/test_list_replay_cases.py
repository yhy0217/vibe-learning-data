"""Unit tests for scripts/list_replay_cases.py."""

from __future__ import annotations

import datetime as dt
import importlib.util
import sys
from pathlib import Path

import pytest
import yaml

SCRIPT = Path(__file__).resolve().parents[1] / "list_replay_cases.py"
REAL_CASES = Path(__file__).resolve().parents[2] / "evals" / "replay-cases.yaml"


def _load_module():
    if str(SCRIPT.parent) not in sys.path:
        sys.path.insert(0, str(SCRIPT.parent))
    spec = importlib.util.spec_from_file_location("list_replay_cases", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


module = _load_module()

KEY = (
    "samurai-evals/e2e_failure_culprit_finder_v2/backend/"
    "2ebea71674bd6a4051f2517b6cd29d88737d07e6/retailer-e2e/production/"
    "2026-07-29T18-21-47/final-run-outcome.json"
)


def _case(**overrides) -> dict:
    case = {
        "key": KEY,
        "repo": "backend",
        "project": "retailer-e2e",
        "decision": "revert",
        "culprit": "bd830345 (#282051)",
        "corroboration": "revert #285053 merged and stuck",
        "expires": "2026-10-27",
    }
    case.update(overrides)
    return case


def _write(tmp_path: Path, cases) -> Path:
    path = tmp_path / "cases.yaml"
    path.write_text(yaml.safe_dump({"cases": cases}))
    return path


# ------------------------------------------------------- the committed file


def test_the_committed_file_is_valid_with_any_case_count() -> None:
    """Loads cleanly whether the corpus currently holds cases or none.

    Tolerating both states means this test doesn't need to flip the day the
    corpus goes to zero (every case's S3 baseline expired, CREL-491) or back
    (a case is re-curated); once cases exist, it still checks they parse and
    have distinct keys.
    """
    try:
        cases = module.load_cases(REAL_CASES)
    except ValueError as exc:
        assert "no cases" in str(exc)
        return
    assert len(cases) >= 1
    keys = [case["key"] for case in cases]
    assert len(keys) == len(set(keys))


KEY2 = KEY.replace(
    "2ebea71674bd6a4051f2517b6cd29d88737d07e6",
    "0000000000000000000000000000000000000000",
)


def test_main_emits_one_key_per_case(tmp_path, capsys) -> None:
    path = _write(tmp_path, [_case(), _case(key=KEY2)])
    assert module.main([str(path)]) == 0
    assert capsys.readouterr().out.splitlines() == [KEY, KEY2]


def test_duplicate_key_raises(tmp_path) -> None:
    with pytest.raises(ValueError, match="duplicate key"):
        module.load_cases(_write(tmp_path, [_case(), _case()]))


# --------------------------------------------------------------- validation


def test_missing_cases_list_raises(tmp_path) -> None:
    path = tmp_path / "c.yaml"
    path.write_text("not_cases: []\n")
    with pytest.raises(ValueError, match="cases"):
        module.load_cases(path)


def test_empty_cases_raises(tmp_path) -> None:
    with pytest.raises(ValueError, match="no cases"):
        module.load_cases(_write(tmp_path, []))


def test_missing_required_field_raises(tmp_path) -> None:
    case = _case()
    del case["corroboration"]
    with pytest.raises(ValueError, match="corroboration"):
        module.load_cases(_write(tmp_path, [case]))


def test_repo_must_match_the_key(tmp_path) -> None:
    with pytest.raises(ValueError, match="repo"):
        module.load_cases(_write(tmp_path, [_case(repo="frontend")]))


def test_project_must_match_the_key(tmp_path) -> None:
    with pytest.raises(ValueError, match="project"):
        module.load_cases(_write(tmp_path, [_case(project="signup-e2e")]))


def test_unknown_decision_raises(tmp_path) -> None:
    with pytest.raises(ValueError, match="decision"):
        module.load_cases(_write(tmp_path, [_case(decision="rejail")]))


def test_revert_without_culprit_raises(tmp_path) -> None:
    case = _case()
    del case["culprit"]
    with pytest.raises(ValueError, match="culprit"):
        module.load_cases(_write(tmp_path, [case]))


def test_no_action_without_reason_raises(tmp_path) -> None:
    case = _case(decision="no_action")
    del case["culprit"]
    with pytest.raises(ValueError, match="reason"):
        module.load_cases(_write(tmp_path, [case]))


def test_no_action_with_reason_is_valid(tmp_path) -> None:
    case = _case(decision="no_action", reason="followup_infra")
    del case["culprit"]
    assert len(module.load_cases(_write(tmp_path, [case]))) == 1


def test_malformed_key_raises(tmp_path) -> None:
    with pytest.raises(ValueError, match="malformed corpus key"):
        module.load_cases(_write(tmp_path, [_case(key="not/a/corpus/key")]))


def test_bad_expires_raises(tmp_path) -> None:
    with pytest.raises(ValueError, match="expires"):
        module.load_cases(_write(tmp_path, [_case(expires="soon")]))


def test_accepts_an_unquoted_date(tmp_path) -> None:
    # PyYAML parses an unquoted 2026-10-27 as a date; that is accepted.
    assert (
        len(module.load_cases(_write(tmp_path, [_case(expires=dt.date(2026, 10, 27))])))
        == 1
    )


# --------------------------------------------------------------------- main


def test_main_needs_exactly_one_argument() -> None:
    assert module.main([]) == 2


def test_main_reports_a_bad_file(tmp_path) -> None:
    assert module.main([str(tmp_path / "absent.yaml")]) == 1
