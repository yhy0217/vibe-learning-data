"""Tests for prepare_regrade_inputs.py."""

from __future__ import annotations

import io
import json
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import prepare_regrade_inputs
import pytest


def _concern(
    idx: int,
    *,
    tool: str = "faire-review",
    concern_id: str | None = None,
    member_count: int = 1,
    body: str = "some concern",
) -> dict[str, Any]:
    concern_id = concern_id if concern_id is not None else f"concern-{idx}"
    return {
        "concern_id": concern_id,
        "tool": tool,
        "representative_idx": idx,
        "member_idxs": [idx],
        "member_comment_ids": [f"c{idx}"],
        "member_count": member_count,
        "representative": {
            "idx": idx,
            "tool": tool,
            "body": body,
        },
    }


def _write_concern_map(path: Path, concerns: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps({"concerns": concerns}, indent=2) + "\n", encoding="utf-8"
    )


def _write_verdict(
    acceptance_dir: Path, idx: int, verdict: dict[str, Any] | None = None
) -> None:
    acceptance_dir.mkdir(parents=True, exist_ok=True)
    payload = (
        verdict
        if verdict is not None
        else {"idx": idx, "actionable": True, "confidence": 0.5}
    )
    (acceptance_dir / f"{idx}.json").write_text(json.dumps(payload), encoding="utf-8")


def _run(concern_map_path: Path, acceptance_dir: Path) -> tuple[int, dict[str, Any]]:
    argv = [
        "--concern-map",
        str(concern_map_path),
        "--acceptance-dir",
        str(acceptance_dir),
    ]
    buf = io.StringIO()
    with redirect_stdout(buf):
        code = prepare_regrade_inputs.main(argv)
    stdout = buf.getvalue().strip()
    parsed = json.loads(stdout) if stdout else {}
    return code, parsed


def test_includes_concern_when_primary_verdict_exists(tmp_path: Path) -> None:
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    _write_concern_map(concern_map_path, [_concern(0)])
    _write_verdict(acceptance_dir, 0)

    code, summary = _run(concern_map_path, acceptance_dir)

    assert code == 0
    assert [e["idx"] for e in summary["regrade_inputs"]] == [0]
    assert summary["skipped_missing_verdict"] == 0


def test_excludes_concern_when_primary_verdict_missing(tmp_path: Path) -> None:
    """The whole point: a concern whose evaluate_acceptance iteration failed
    (on_error: continue) must never reach the regrade fan-out."""
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    _write_concern_map(concern_map_path, [_concern(0), _concern(1)])
    _write_verdict(acceptance_dir, 0)
    # idx 1 has no verdict file at all.

    code, summary = _run(concern_map_path, acceptance_dir)

    assert code == 0
    assert [e["idx"] for e in summary["regrade_inputs"]] == [0]
    assert summary["skipped_missing_verdict"] == 1


def test_excludes_concern_when_primary_verdict_is_unreadable_json(
    tmp_path: Path,
) -> None:
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    _write_concern_map(concern_map_path, [_concern(0)])
    acceptance_dir.mkdir(parents=True, exist_ok=True)
    (acceptance_dir / "0.json").write_text("not json at all", encoding="utf-8")

    code, summary = _run(concern_map_path, acceptance_dir)

    assert code == 0
    assert summary["regrade_inputs"] == []
    assert summary["skipped_missing_verdict"] == 1


def test_entry_carries_concern_id_and_member_count(tmp_path: Path) -> None:
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    _write_concern_map(
        concern_map_path,
        [_concern(0, concern_id="concern-0", member_count=3)],
    )
    _write_verdict(acceptance_dir, 0)

    code, summary = _run(concern_map_path, acceptance_dir)

    assert code == 0
    entry = summary["regrade_inputs"][0]
    assert entry["concern_id"] == "concern-0"
    assert entry["member_count"] == 3
    assert entry["tool"] == "faire-review"
    assert entry["body"] == "some concern"


def test_preserves_order_and_skips_missing_in_the_middle(tmp_path: Path) -> None:
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    _write_concern_map(concern_map_path, [_concern(0), _concern(1), _concern(2)])
    _write_verdict(acceptance_dir, 0)
    _write_verdict(acceptance_dir, 2)
    # idx 1 missing.

    code, summary = _run(concern_map_path, acceptance_dir)

    assert code == 0
    assert [e["idx"] for e in summary["regrade_inputs"]] == [0, 2]
    assert summary["skipped_missing_verdict"] == 1


def test_missing_concern_map_returns_empty_array(tmp_path: Path) -> None:
    """Fail-open: no concern_map.json means nothing to regrade."""
    concern_map_path = tmp_path / "missing.json"
    acceptance_dir = tmp_path / "acceptance"

    code, summary = _run(concern_map_path, acceptance_dir)

    assert code == 0
    assert summary == {"regrade_inputs": [], "skipped_missing_verdict": 0}


def test_empty_concerns_array(tmp_path: Path) -> None:
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    _write_concern_map(concern_map_path, [])

    code, summary = _run(concern_map_path, acceptance_dir)

    assert code == 0
    assert summary == {"regrade_inputs": [], "skipped_missing_verdict": 0}


def test_concern_map_with_no_concerns_key(tmp_path: Path) -> None:
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    concern_map_path.parent.mkdir(parents=True, exist_ok=True)
    concern_map_path.write_text(json.dumps({"other": "thing"}), encoding="utf-8")

    code, summary = _run(concern_map_path, acceptance_dir)

    assert code == 0
    assert summary == {"regrade_inputs": [], "skipped_missing_verdict": 0}


def test_invalid_json_root_returns_error(tmp_path: Path) -> None:
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    concern_map_path.parent.mkdir(parents=True, exist_ok=True)
    concern_map_path.write_text("not json at all", encoding="utf-8")

    code, _ = _run(concern_map_path, acceptance_dir)
    assert code == 1


def test_non_object_root_returns_error(tmp_path: Path) -> None:
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    concern_map_path.parent.mkdir(parents=True, exist_ok=True)
    concern_map_path.write_text(json.dumps([1, 2, 3]), encoding="utf-8")

    code, _ = _run(concern_map_path, acceptance_dir)
    assert code == 1


def test_concern_missing_representative_is_skipped(tmp_path: Path) -> None:
    concern_map_path = tmp_path / "concern_map.json"
    acceptance_dir = tmp_path / "acceptance"
    good = _concern(0)
    bad = _concern(1)
    del bad["representative"]
    _write_concern_map(concern_map_path, [good, bad])
    _write_verdict(acceptance_dir, 0)
    _write_verdict(acceptance_dir, 1)

    code, summary = _run(concern_map_path, acceptance_dir)

    assert code == 0
    assert [e["idx"] for e in summary["regrade_inputs"]] == [0]
    assert summary["skipped_missing_verdict"] == 1


def test_cli_requires_both_args() -> None:
    with pytest.raises(SystemExit) as exc:
        prepare_regrade_inputs.main([])
    assert exc.value.code == 2
