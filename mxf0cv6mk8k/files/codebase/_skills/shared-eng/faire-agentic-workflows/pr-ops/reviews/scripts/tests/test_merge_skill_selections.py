"""Tests for merge_skill_selections.py.

Covers the matrix the merge stage promises to handle: deterministic-only,
Dynamic-only, both empty, exact overlap (deterministic wins, Dynamic reason
appended), partial overlap, malformed JSON in either stream, missing
files, malformed individual entries, and `triggered_by` dedup within a
single entry. Stdout-and-file parity is asserted explicitly.
"""

from __future__ import annotations

import io
import json
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import merge_skill_selections


def _entry(
    skill_id: str,
    *,
    path: str | None = None,
    review_model: str | None = None,
    triggered_by: list[str] | None = None,
    extra: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Build a per-entry dict matching `discover_skills.selected_skills`."""
    out: dict[str, Any] = {
        "id": skill_id,
        "path": path if path is not None else f"/skills/{skill_id}/SKILL.md",
        "review_model": review_model,
        "triggered_by": list(triggered_by) if triggered_by is not None else [],
    }
    if extra:
        out.update(extra)
    return out


def _write_dynamic(path: Path, skills: list[dict[str, Any]]) -> Path:
    """Write the Dynamic-shaped JSON file at `path`."""
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"skills": skills}, indent=2), encoding="utf-8")
    return path


def _write_deterministic(path: Path, skills: list[dict[str, Any]]) -> Path:
    """Write the deterministic-shaped JSON file at `path`."""
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"selected_skills": skills}, indent=2), encoding="utf-8")
    return path


def _run(
    tmp_path: Path,
    *,
    deterministic_path: Path | None,
    dynamic_path: Path | None,
    out_name: str = "selected_skills_merged.json",
) -> tuple[int, dict[str, Any], Path]:
    """Invoke main() and return (exit_code, stdout_json, out_path)."""
    out_path = tmp_path / out_name
    det_arg = (
        deterministic_path
        if deterministic_path is not None
        else tmp_path / "missing_deterministic.json"
    )
    dynamic_arg = (
        dynamic_path if dynamic_path is not None else tmp_path / "missing.json"
    )
    argv = [
        "--deterministic-path",
        str(det_arg),
        "--dynamic-path",
        str(dynamic_arg),
        "--out-path",
        str(out_path),
    ]
    buf = io.StringIO()
    with redirect_stdout(buf):
        code = merge_skill_selections.main(argv)
    stdout = buf.getvalue().strip()
    summary = json.loads(stdout) if stdout else {}
    return code, summary, out_path


def test_deterministic_only(tmp_path: Path) -> None:
    """Deterministic entries pass through; Dynamic file empty."""
    dynamic_path = _write_dynamic(tmp_path / "dynamic.json", [])
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [
            _entry("review-logic", triggered_by=["always_review"]),
            _entry("py-style", triggered_by=["file:src/**/*.py"]),
        ],
    )
    code, summary, out_path = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["deterministic_count"] == 2
    assert summary["dynamic_count"] == 0
    assert summary["overlap_count"] == 0
    assert summary["merged_count"] == 2
    assert [s["id"] for s in summary["merged_skills"]] == ["review-logic", "py-style"]

    on_disk = json.loads(out_path.read_text(encoding="utf-8"))
    assert on_disk == summary


def test_dynamic_only(tmp_path: Path) -> None:
    """Dynamic entries pass through unchanged when deterministic is empty."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            _entry(
                "languages-python",
                triggered_by=["dynamic_selected: python conventions apply"],
            ),
        ],
    )
    deterministic_path = _write_deterministic(tmp_path / "deterministic.json", [])
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["deterministic_count"] == 0
    assert summary["dynamic_count"] == 1
    assert summary["overlap_count"] == 0
    assert summary["merged_count"] == 1
    entry = summary["merged_skills"][0]
    assert entry["id"] == "languages-python"
    assert entry["triggered_by"] == ["dynamic_selected: python conventions apply"]


def test_both_empty(tmp_path: Path) -> None:
    dynamic_path = _write_dynamic(tmp_path / "dynamic.json", [])
    deterministic_path = _write_deterministic(tmp_path / "deterministic.json", [])
    code, summary, out_path = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["merged_skills"] == []
    assert summary["deterministic_count"] == 0
    assert summary["dynamic_count"] == 0
    assert summary["overlap_count"] == 0
    assert summary["merged_count"] == 0
    assert out_path.exists()


def test_overlap_deterministic_wins_and_appends_dynamic_reason(tmp_path: Path) -> None:
    """Same id picked by both. Deterministic entry kept verbatim except for
    `triggered_by`, which absorbs Dynamic's reason."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            _entry(
                "review-logic",
                path="/dynamic/path/to/SKILL.md",
                review_model="opus",
                triggered_by=["dynamic_selected: relevant to all diffs"],
            ),
        ],
    )
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [
            _entry(
                "review-logic",
                path="/det/path/to/SKILL.md",
                review_model="sonnet",
                triggered_by=["always_review"],
            ),
        ],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["overlap_count"] == 1
    assert summary["merged_count"] == 1
    entry = summary["merged_skills"][0]
    assert entry["id"] == "review-logic"
    assert entry["path"] == "/det/path/to/SKILL.md"
    assert entry["review_model"] == "sonnet"
    assert entry["triggered_by"] == [
        "always_review",
        "dynamic_selected: relevant to all diffs",
    ]


def test_overlap_dedupes_repeated_dynamic_reason(tmp_path: Path) -> None:
    """If Dynamic's reason already exists on the deterministic entry, do not
    duplicate it on the merged entry."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            _entry(
                "shared-skill",
                triggered_by=["dynamic_selected: same reason"],
            ),
        ],
    )
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [
            _entry(
                "shared-skill",
                triggered_by=["always_review", "dynamic_selected: same reason"],
            ),
        ],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    entry = summary["merged_skills"][0]
    assert entry["triggered_by"] == ["always_review", "dynamic_selected: same reason"]


def test_partial_overlap_preserves_order(tmp_path: Path) -> None:
    """Deterministic entries first (in order), then dynamic-only entries
    appended (in order)."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            _entry("review-logic", triggered_by=["dynamic_selected: r1"]),
            _entry("languages-python", triggered_by=["dynamic_selected: r2"]),
            _entry("slate-record", triggered_by=["dynamic_selected: r3"]),
        ],
    )
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [
            _entry("review-logic", triggered_by=["always_review"]),
            _entry("review-skill-compliance", triggered_by=["always_review"]),
        ],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert [s["id"] for s in summary["merged_skills"]] == [
        "review-logic",
        "review-skill-compliance",
        "languages-python",
        "slate-record",
    ]
    assert summary["deterministic_count"] == 2
    assert summary["dynamic_count"] == 3
    assert summary["overlap_count"] == 1
    assert summary["merged_count"] == 4


def test_deterministic_file_accepts_bare_array_root(tmp_path: Path) -> None:
    """Forward compatibility: a bare JSON array as the root is also accepted
    on the deterministic side, mirroring the Dynamic loader."""
    dynamic_path = _write_dynamic(tmp_path / "dynamic.json", [])
    bare = tmp_path / "deterministic.json"
    bare.write_text(
        json.dumps([_entry("foo", triggered_by=["always_review"])]),
        encoding="utf-8",
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=bare, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["deterministic_count"] == 1
    assert summary["merged_skills"][0]["id"] == "foo"


def test_missing_deterministic_file_treated_as_empty(tmp_path: Path) -> None:
    """Fail-open: if `discover_skills` failed to write its file, merge still
    produces a merged manifest from the Dynamic stream."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [_entry("h", triggered_by=["dynamic_selected: ok"])],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=None, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["deterministic_count"] == 0
    assert summary["dynamic_count"] == 1
    assert summary["merged_skills"][0]["id"] == "h"


def test_malformed_deterministic_file_treated_as_empty(tmp_path: Path) -> None:
    bad = tmp_path / "deterministic.json"
    bad.write_text("{not valid json", encoding="utf-8")
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [_entry("h", triggered_by=["dynamic_selected: ok"])],
    )
    code, summary, _ = _run(tmp_path, deterministic_path=bad, dynamic_path=dynamic_path)

    assert code == 0
    assert summary["deterministic_count"] == 0
    assert summary["dynamic_count"] == 1


def test_missing_dynamic_file_treated_as_empty(tmp_path: Path) -> None:
    """Fail-open: if Dynamic failed to write its file, merge still produces
    a merged manifest from the deterministic stream."""
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [_entry("d", triggered_by=["always_review"])],
    )
    code, summary, out_path = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=None
    )

    assert code == 0
    assert summary["dynamic_count"] == 0
    assert summary["merged_count"] == 1
    assert out_path.exists()


def test_malformed_dynamic_file_treated_as_empty(tmp_path: Path) -> None:
    bad = tmp_path / "dynamic.json"
    bad.write_text("not valid json", encoding="utf-8")
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [_entry("d", triggered_by=["always_review"])],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=bad
    )

    assert code == 0
    assert summary["dynamic_count"] == 0
    assert summary["merged_count"] == 1


def test_dynamic_file_with_unexpected_root_treated_as_empty(tmp_path: Path) -> None:
    weird = tmp_path / "dynamic.json"
    weird.write_text(json.dumps({"unexpected": [{"id": "x"}]}), encoding="utf-8")
    deterministic_path = _write_deterministic(tmp_path / "deterministic.json", [])
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=weird
    )

    assert code == 0
    assert summary["dynamic_count"] == 0
    assert summary["merged_count"] == 0


def test_dynamic_file_accepts_bare_array_root(tmp_path: Path) -> None:
    """Forward compatibility: a bare JSON array as the root is also accepted."""
    bare = tmp_path / "dynamic.json"
    bare.write_text(
        json.dumps([_entry("h", triggered_by=["dynamic_selected: ok"])]),
        encoding="utf-8",
    )
    deterministic_path = _write_deterministic(tmp_path / "deterministic.json", [])
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=bare
    )

    assert code == 0
    assert summary["dynamic_count"] == 1
    assert summary["merged_skills"][0]["id"] == "h"


def test_entries_missing_id_or_path_are_skipped(tmp_path: Path) -> None:
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            {"path": "/no/id/SKILL.md", "triggered_by": []},
            {"id": "no-path", "triggered_by": []},
            _entry("good-dynamic", triggered_by=["dynamic_selected: ok"]),
        ],
    )
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [
            {"id": "", "path": "/blank/id/SKILL.md", "triggered_by": []},
            _entry("good-det", triggered_by=["always_review"]),
        ],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["deterministic_count"] == 1
    assert summary["dynamic_count"] == 1
    assert [s["id"] for s in summary["merged_skills"]] == [
        "good-det",
        "good-dynamic",
    ]


def test_non_dict_entries_are_skipped(tmp_path: Path) -> None:
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            "not-a-dict",  # type: ignore[list-item]
            _entry("good-dynamic", triggered_by=["dynamic_selected: ok"]),
        ],
    )
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [
            42,  # type: ignore[list-item]
            _entry("good-det", triggered_by=["always_review"]),
        ],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["deterministic_count"] == 1
    assert summary["dynamic_count"] == 1


def test_non_list_triggered_by_coerced_to_empty(tmp_path: Path) -> None:
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [{"id": "x", "path": "/x/SKILL.md", "triggered_by": "not-a-list"}],
    )
    deterministic_path = _write_deterministic(tmp_path / "deterministic.json", [])
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["merged_skills"][0]["triggered_by"] == []


def test_extra_fields_preserved(tmp_path: Path) -> None:
    """Per-entry fields beyond the documented four pass through verbatim
    (forward compatibility for future skill metadata)."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            _entry(
                "h",
                triggered_by=["dynamic_selected: ok"],
                extra={"future_field": {"nested": True}},
            )
        ],
    )
    deterministic_path = _write_deterministic(tmp_path / "deterministic.json", [])
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["merged_skills"][0]["future_field"] == {"nested": True}


def test_dynamic_review_model_always_forced_to_null(tmp_path: Path) -> None:
    """Defense against Dynamic violating its null `review_model` contract.
    Even a syntactically valid string (e.g. `"opus"`) must be dropped —
    `perform_reviews` would otherwise use the LLM-authored value as its
    model selector. Deterministic-sourced `review_model` (covered by a
    separate test) is preserved because it comes from author-controlled
    frontmatter."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            {
                "id": "string-violation",
                "path": "/string-violation/SKILL.md",
                "review_model": "opus",
                "triggered_by": ["dynamic_selected: ok"],
            },
            {
                "id": "type-violation",
                "path": "/type-violation/SKILL.md",
                "review_model": 42,
                "triggered_by": ["dynamic_selected: ok"],
            },
            {
                "id": "compliant",
                "path": "/compliant/SKILL.md",
                "review_model": None,
                "triggered_by": ["dynamic_selected: ok"],
            },
        ],
    )
    deterministic_path = _write_deterministic(tmp_path / "deterministic.json", [])
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    by_id = {s["id"]: s for s in summary["merged_skills"]}
    assert by_id["string-violation"]["review_model"] is None
    assert by_id["type-violation"]["review_model"] is None
    assert by_id["compliant"]["review_model"] is None


def test_deterministic_review_model_preserved_when_string_else_nulled(
    tmp_path: Path,
) -> None:
    """Author-controlled `review_model` from `discover_skills.py` (which
    reads SKILL.md frontmatter) is preserved when it's a valid string.
    Non-string values are coerced to null."""
    dynamic_path = _write_dynamic(tmp_path / "dynamic.json", [])
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [
            _entry("with-model", review_model="sonnet", triggered_by=["always_review"]),
            {
                "id": "bad-model",
                "path": "/bad-model/SKILL.md",
                "review_model": 42,
                "triggered_by": ["always_review"],
            },
        ],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    by_id = {s["id"]: s for s in summary["merged_skills"]}
    assert by_id["with-model"]["review_model"] == "sonnet"
    assert by_id["bad-model"]["review_model"] is None


def test_overlap_keeps_deterministic_review_model_not_dynamic(tmp_path: Path) -> None:
    """On id overlap, deterministic's `review_model` wins. Even if Dynamic
    somehow asserted a value (which the contract forbids and is forced to
    null upstream), the deterministic author intent must be preserved."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            {
                "id": "shared",
                "path": "/dynamic/shared/SKILL.md",
                "review_model": "opus",
                "triggered_by": ["dynamic_selected: ok"],
            }
        ],
    )
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [_entry("shared", review_model="sonnet", triggered_by=["always_review"])],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    assert summary["merged_skills"][0]["review_model"] == "sonnet"


def test_duplicate_deterministic_id_keeps_first(tmp_path: Path) -> None:
    """A deterministic stream should be id-unique; if not, keep the first
    occurrence so order is stable."""
    dynamic_path = _write_dynamic(tmp_path / "dynamic.json", [])
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [
            _entry("dup", path="/first.md", triggered_by=["t1"]),
            _entry("dup", path="/second.md", triggered_by=["t2"]),
        ],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    # Both inputs counted; only the first one made it into the merged list.
    assert summary["deterministic_count"] == 2
    assert summary["merged_count"] == 1
    assert summary["merged_skills"][0]["path"] == "/first.md"


def test_stdout_payload_matches_disk_artifact(tmp_path: Path) -> None:
    """The orchestrator consumes the array via `outputs:` (stdout JSON);
    the file is for debugging/observability. Both must match exactly."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [_entry("h", triggered_by=["dynamic_selected: ok"])],
    )
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [_entry("d", triggered_by=["always_review"])],
    )
    code, summary, out_path = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    on_disk = json.loads(out_path.read_text(encoding="utf-8"))
    assert on_disk == summary


def test_run_merge_pure_entry_point(tmp_path: Path) -> None:
    """`run_merge` is exposed as a non-CLI entry point for embedding."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [_entry("h", triggered_by=["dynamic_selected: ok"])],
    )
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [_entry("d", triggered_by=["always_review"])],
    )
    out_path = tmp_path / "merged.json"
    payload = merge_skill_selections.run_merge(
        deterministic_path=deterministic_path,
        dynamic_path=dynamic_path,
        out_path=out_path,
    )

    assert payload["merged_count"] == 2
    assert {s["id"] for s in payload["merged_skills"]} == {"d", "h"}
    assert out_path.exists()


def test_dynamic_review_model_params_always_forced_to_null(tmp_path: Path) -> None:
    """Same contract as `review_model`: model selection must not be
    LLM-authored, and that includes the parameters that ride with it."""
    dynamic_path = _write_dynamic(
        tmp_path / "dynamic.json",
        [
            {
                "id": "params-violation",
                "path": "/params-violation/SKILL.md",
                "review_model": None,
                "review_model_params": {"effort": "xhigh"},
                "triggered_by": ["dynamic_selected: ok"],
            },
        ],
    )
    deterministic_path = _write_deterministic(tmp_path / "deterministic.json", [])
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    by_id = {s["id"]: s for s in summary["merged_skills"]}
    assert by_id["params-violation"]["review_model_params"] is None


def test_deterministic_review_model_params_preserved_when_valid_else_nulled(
    tmp_path: Path,
) -> None:
    """Author-controlled `review_model_params` from SKILL.md frontmatter is
    preserved when it's a string-to-string mapping; anything else is
    coerced to null rather than reaching the sub-agent's model selector."""
    dynamic_path = _write_dynamic(tmp_path / "dynamic.json", [])
    deterministic_path = _write_deterministic(
        tmp_path / "deterministic.json",
        [
            {
                "id": "with-params",
                "path": "/with-params/SKILL.md",
                "review_model": "grok-4.6",
                "review_model_params": {"effort": "xhigh"},
                "triggered_by": ["always_review"],
            },
            {
                "id": "bad-params",
                "path": "/bad-params/SKILL.md",
                "review_model": "grok-4.6",
                "review_model_params": {"effort": 3},
                "triggered_by": ["always_review"],
            },
            {
                "id": "no-params",
                "path": "/no-params/SKILL.md",
                "review_model": None,
                "triggered_by": ["always_review"],
            },
        ],
    )
    code, summary, _ = _run(
        tmp_path, deterministic_path=deterministic_path, dynamic_path=dynamic_path
    )

    assert code == 0
    by_id = {s["id"]: s for s in summary["merged_skills"]}
    assert by_id["with-params"]["review_model_params"] == {"effort": "xhigh"}
    assert by_id["bad-params"]["review_model_params"] is None
    assert by_id["no-params"]["review_model_params"] is None
