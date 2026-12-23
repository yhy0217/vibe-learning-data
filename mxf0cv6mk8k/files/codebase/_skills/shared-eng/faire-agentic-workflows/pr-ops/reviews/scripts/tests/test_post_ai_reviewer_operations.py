"""Tests for post_ai_reviewer_operations.py."""

from __future__ import annotations

import base64
import hashlib
import io
import json
import math
import os
import urllib.error
import urllib.request
import zlib
from contextlib import redirect_stdout
from pathlib import Path
from typing import Any

import post_ai_reviewer_operations
import pytest


def _write_operations(path: Path, operations: dict[str, dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "execution_summary": {
            "total_operations": len(operations),
            "successful_operations": sum(
                1 for op in operations.values() if op.get("success")
            ),
        },
        "results": [],
        "operations": operations,
    }
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def _write_merged_skills(path: Path, skills: list[dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "merged_skills": skills,
        "deterministic_count": 0,
        "haiku_count": 0,
        "overlap_count": 0,
        "merged_count": len(skills),
    }
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def _op(
    *,
    success: bool = True,
    duration_ms: int = 100,
    total_cost_usd: float = 0.01,
    input_tokens: int = 50,
    output_tokens: int = 25,
    cached_input_tokens: int | None = None,
    iterations: list[dict[str, Any]] | None = None,
    iteration_count: int | None = None,
    successful: int | None = None,
    failed: int | None = None,
    extra: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Build a minimally-shaped OperationResult.to_dict() output."""
    out: dict[str, Any] = {
        "success": success,
        "duration_ms": duration_ms,
        "total_cost_usd": total_cost_usd,
        "input_tokens": input_tokens,
        "output_tokens": output_tokens,
        "skipped": False,
        "error": None,
    }
    if cached_input_tokens is not None:
        out["cached_input_tokens"] = cached_input_tokens
    if iterations is not None:
        out["iterations"] = iterations
        out["iteration_count"] = (
            iteration_count if iteration_count is not None else len(iterations)
        )
        resolved_successful = (
            successful
            if successful is not None
            else sum(1 for it in iterations if it.get("success"))
        )
        out["successful"] = resolved_successful
        out["failed"] = (
            failed if failed is not None else len(iterations) - resolved_successful
        )
    if extra:
        out.update(extra)
    return out


def _iter(
    *,
    success: bool = True,
    duration_ms: int = 50,
    total_cost_usd: float = 0.005,
    input_tokens: int = 25,
    output_tokens: int = 10,
    cached_input_tokens: int | None = None,
    extra: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """Build a minimally-shaped iteration dict (also from OperationResult.to_dict)."""
    out: dict[str, Any] = {
        "success": success,
        "duration_ms": duration_ms,
        "total_cost_usd": total_cost_usd,
        "input_tokens": input_tokens,
        "output_tokens": output_tokens,
        "skipped": False,
        "error": None,
    }
    if cached_input_tokens is not None:
        out["cached_input_tokens"] = cached_input_tokens
    if extra:
        out.update(extra)
    return out


def _skill(
    *,
    id: str,
    path: str | None = None,
    review_model: str | None = "haiku",
    triggered_by: list[str] | None = None,
) -> dict[str, Any]:
    return {
        "id": id,
        "path": path or f".agents/skills/{id}",
        "review_model": review_model,
        "triggered_by": triggered_by or [f"file:src/{id}.py"],
    }


def test_build_api_rows_emits_one_row_per_operation(tmp_path: Path) -> None:
    operations = {
        "resolve_target_id": _op(duration_ms=200, total_cost_usd=0.0),
        "fetch_pr_metadata": _op(duration_ms=300, total_cost_usd=0.001),
    }

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=[],
        repo="frontend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="shadow",
        created_at="2026-05-19T20:00:00Z",
    )

    assert len(rows) == 2
    op_ids = [r["operation_id"] for r in rows]
    assert op_ids == ["resolve_target_id", "fetch_pr_metadata"]
    for row in rows:
        assert row["row_type"] == "operation"
        assert "parent_operation_id" not in row
        assert "iteration_index" not in row
        # Plain operations leave fan-out counters NULL so the analyst
        # contract `WHERE row_type='iteration' OR iteration_count IS NULL`
        # excludes only the parent-of-fan-out cost double-count.
        assert "iteration_count" not in row
        assert row["success"] is True


def _build_single_op_rows(op_result: dict[str, Any]) -> list[dict[str, Any]]:
    return post_ai_reviewer_operations.build_api_rows(
        operations={"build_skill_catalog": op_result},
        merged_skills=[],
        repo="backend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="production",
        created_at="2026-12-03T20:00:00Z",
    )


def _data_size(data: dict[str, Any]) -> int:
    return len(json.dumps(data, separators=(",", ":")).encode("utf-8"))


def test_build_api_rows_compresses_oversized_data_value() -> None:
    """A skill catalog over PR Bot's cap is compressed, not a failed run."""
    catalog = "\n".join(
        json.dumps(
            {
                "name": f"skill-{i}",
                "description": "Reviews Kotlin endpoints for authz gaps.",
                "path": f"/workspace/repo/.agents/skills/skill-{i}/SKILL.md",
            }
        )
        for i in range(4000)
    )
    assert len(catalog) > post_ai_reviewer_operations.MAX_DATA_BYTES

    rows = _build_single_op_rows(
        _op(extra={"catalog": catalog, "skill_count": 4000, "skipped_count": 0})
    )

    data = rows[0]["data"]
    assert _data_size(data) <= post_ai_reviewer_operations.MAX_DATA_BYTES
    assert data["skill_count"] == 4000
    assert data["catalog"]["format"] == "text"
    assert data["catalog"]["bytes"] == len(catalog.encode("utf-8"))
    restored = zlib.decompress(base64.b64decode(data["catalog"]["zlib_base64"]))
    assert restored.decode("utf-8") == catalog


def test_build_api_rows_omits_value_that_compression_cannot_fit() -> None:
    noise = base64.b64encode(os.urandom(300 * 1024)).decode("ascii")

    rows = _build_single_op_rows(_op(extra={"blob": noise, "skill_count": 3}))

    data = rows[0]["data"]
    assert _data_size(data) <= post_ai_reviewer_operations.MAX_DATA_BYTES
    assert data["skill_count"] == 3
    assert data["blob"] == {
        "omitted": True,
        "bytes": len(noise),
        "sha256": hashlib.sha256(noise.encode("ascii")).hexdigest(),
    }


def test_build_api_rows_omits_largest_value_after_compression() -> None:
    """A value that compression already shrank is not the one omitted."""
    repetitive = "x" * (300 * 1024)
    noise = base64.b64encode(os.urandom(200 * 1024)).decode("ascii")

    rows = _build_single_op_rows(_op(extra={"catalog": repetitive, "blob": noise}))

    data = rows[0]["data"]
    assert _data_size(data) <= post_ai_reviewer_operations.MAX_DATA_BYTES
    assert data["blob"]["omitted"] is True
    restored = zlib.decompress(base64.b64decode(data["catalog"]["zlib_base64"]))
    assert restored.decode("utf-8") == repetitive


def test_build_api_rows_compresses_text_with_lone_surrogates() -> None:
    text = "\ud800" + "x" * (300 * 1024)

    rows = _build_single_op_rows(_op(extra={"catalog": text}))

    data = rows[0]["data"]
    assert _data_size(data) <= post_ai_reviewer_operations.MAX_DATA_BYTES
    assert data["catalog"]["format"] == "text"


def test_build_api_rows_operation_success_is_independent_of_iteration_counts() -> None:
    """`success` is on every op row; iteration aggregates are fan-out only."""
    operations = {
        "leaf_op": _op(success=False, extra={"error": "boom"}),
        "fan_out": _op(
            success=False,
            iterations=[
                _iter(success=True),
                _iter(success=False, extra={"error": "iter failed"}),
            ],
            successful=1,
            failed=1,
        ),
    }

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=[],
        repo="frontend",
        pr_number=1,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="shadow",
        created_at="2026-05-19T20:00:00Z",
    )

    leaf, parent, _iter_a, _iter_b = rows
    assert leaf["operation_id"] == "leaf_op"
    assert leaf["success"] is False
    assert leaf["error"] == "boom"
    assert "successful_iterations" not in leaf

    assert parent["operation_id"] == "fan_out"
    assert parent["success"] is False
    assert parent["successful_iterations"] == 1
    assert parent["failed_iterations"] == 1


def test_build_api_rows_emits_iteration_rows_for_fan_out_parents(
    tmp_path: Path,
) -> None:
    operations = {
        "perform_reviews": _op(
            duration_ms=12_000,
            total_cost_usd=0.30,
            iterations=[
                _iter(duration_ms=4_000, total_cost_usd=0.10),
                _iter(duration_ms=8_000, total_cost_usd=0.20),
            ],
        ),
    }
    skills = [
        _skill(id="python-nullability"),
        _skill(id="test-stability", review_model="sonnet"),
    ]

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=skills,
        repo="frontend",
        pr_number=123,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="production",
        created_at="2026-05-19T20:00:00Z",
    )

    parent, iter_a, iter_b = rows

    # Parent: fan-out counters populated; total_cost_usd faithful-forward.
    assert parent["row_type"] == "operation"
    assert parent["operation_id"] == "perform_reviews"
    assert parent["iteration_count"] == 2
    assert parent["successful_iterations"] == 2
    assert parent["failed_iterations"] == 0
    assert parent["total_cost_usd"] == pytest.approx(0.30)

    # Iteration A: index 0, skill index 0.
    assert iter_a["row_type"] == "iteration"
    assert iter_a["parent_operation_id"] == "perform_reviews"
    assert iter_a["iteration_index"] == 0
    assert iter_a["operation_id"] == "perform_reviews[0]"
    assert iter_a["duration_ms"] == 4_000
    assert iter_a["total_cost_usd"] == pytest.approx(0.10)
    assert iter_a["skill_id"] == "python-nullability"
    assert iter_a["skill_path"] == ".agents/skills/python-nullability"
    assert iter_a["skill_review_model"] == "haiku"
    assert iter_a["skill_triggered_by"] == '["file:src/python-nullability.py"]'

    # Iteration B: index 1, skill index 1.
    assert iter_b["iteration_index"] == 1
    assert iter_b["skill_id"] == "test-stability"
    assert iter_b["skill_review_model"] == "sonnet"


def test_build_api_rows_omits_skill_metadata_for_non_perform_reviews_fan_out(
    tmp_path: Path,
) -> None:
    """Iteration rows for `grade_finding` etc. don't carry skill_*."""
    operations = {
        "grade_finding": _op(
            iterations=[_iter(), _iter()],
        ),
    }

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=[_skill(id="should_not_be_used_here")],
        repo="frontend",
        pr_number=1,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="shadow",
        created_at="2026-05-19T20:00:00Z",
    )

    # parent + 2 iterations
    assert len(rows) == 3
    iter_rows = [r for r in rows if r["row_type"] == "iteration"]
    assert len(iter_rows) == 2
    for row in iter_rows:
        assert "skill_id" not in row
        assert "skill_path" not in row
        assert "skill_review_model" not in row
        assert "skill_triggered_by" not in row


def test_build_api_rows_raises_on_skill_iteration_length_mismatch(
    tmp_path: Path,
) -> None:
    """Mismatched iterations vs skills means we'd mis-attribute cost — fail loud."""
    operations = {
        "perform_reviews": _op(
            iterations=[_iter(), _iter(), _iter()],
        ),
    }

    with pytest.raises(ValueError, match="merged_skills"):
        post_ai_reviewer_operations.build_api_rows(
            operations=operations,
            merged_skills=[_skill(id="only_one")],
            repo="frontend",
            pr_number=1,
            sha="abcdef1234567890",
            run_id="build-1",
            run_mode="shadow",
            created_at="2026-05-19T20:00:00Z",
        )


def test_build_api_rows_propagates_partial_iteration_failures(
    tmp_path: Path,
) -> None:
    """Failed iterations carry through `success=False` and `error`."""
    operations = {
        "perform_reviews": _op(
            iterations=[
                _iter(success=True),
                _iter(success=False, extra={"error": "skill timed out"}),
            ],
        ),
    }
    skills = [
        _skill(id="alpha"),
        _skill(id="beta"),
    ]

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=skills,
        repo="frontend",
        pr_number=1,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="shadow",
        created_at="2026-05-19T20:00:00Z",
    )

    parent = rows[0]
    assert parent["successful_iterations"] == 1
    assert parent["failed_iterations"] == 1

    failed_iter = rows[2]
    assert failed_iter["success"] is False
    assert failed_iter["error"] == "skill timed out"
    assert failed_iter["data"]["error"] == "skill timed out"
    assert failed_iter["skill_id"] == "beta"


def test_build_api_rows_preserves_extracted_fields_under_data(
    tmp_path: Path,
) -> None:
    """Non-reserved op_result keys (extracted outputs, future fields) ride in `data`."""
    operations = {
        "merge_skill_selections": _op(
            extra={
                "merged_count": 7,
                "deterministic_count": 5,
                "haiku_count": 3,
                "overlap_count": 1,
            },
        ),
    }

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=[],
        repo="frontend",
        pr_number=1,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="shadow",
        created_at="2026-05-19T20:00:00Z",
    )

    assert rows[0]["data"] == {
        "merged_count": 7,
        "deterministic_count": 5,
        "haiku_count": 3,
        "overlap_count": 1,
    }


def test_build_api_rows_places_cached_input_tokens_in_first_class_column() -> None:
    """cached_input_tokens is first-class and not duplicated in `data`."""
    operations = {
        "select_context_skills": _op(
            input_tokens=1000,
            output_tokens=50,
            cached_input_tokens=800,
        ),
        "perform_reviews": _op(
            total_cost_usd=0.20,
            input_tokens=2000,
            output_tokens=100,
            cached_input_tokens=1500,
            iterations=[
                _iter(
                    input_tokens=900,
                    output_tokens=40,
                    cached_input_tokens=700,
                ),
                _iter(
                    input_tokens=1100,
                    output_tokens=60,
                    cached_input_tokens=800,
                ),
            ],
        ),
    }

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=[
            _skill(id="python-nullability"),
            _skill(id="test-stability"),
        ],
        repo="frontend",
        pr_number=1,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="shadow",
        created_at="2026-05-19T20:00:00Z",
    )

    leaf, parent, iter_a, iter_b = rows
    assert "cached_input_tokens" not in leaf.get("data", {})
    assert leaf["cached_input_tokens"] == 800
    assert "cached_input_tokens" not in parent.get("data", {})
    assert parent["cached_input_tokens"] == 1500
    assert "cached_input_tokens" not in iter_a.get("data", {})
    assert iter_a["cached_input_tokens"] == 700
    assert "cached_input_tokens" not in iter_b.get("data", {})
    assert iter_b["cached_input_tokens"] == 800


def test_build_api_rows_handles_skipped_operations(tmp_path: Path) -> None:
    """A skipped op (e.g. `when:` evaluated false) still produces a row."""
    operations = {
        "fetch_sha_metadata": _op(
            extra={
                "skipped": True,
                "skip_reason": "condition_false",
            },
        ),
    }

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=[],
        repo="frontend",
        pr_number=1,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="shadow",
        created_at="2026-05-19T20:00:00Z",
    )

    assert rows[0]["skipped"] is True
    assert rows[0]["skip_reason"] == "condition_false"


def test_build_api_rows_truncates_long_error_strings(tmp_path: Path) -> None:
    long_error = "boom " * 2000  # >> 4096 chars
    operations = {
        "failed_op": _op(
            success=False,
            extra={"error": long_error},
        ),
    }

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=[],
        repo="frontend",
        pr_number=1,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="shadow",
        created_at="2026-05-19T20:00:00Z",
    )

    assert len(rows[0]["error"]) <= 4096
    assert rows[0]["error"].endswith("…")
    assert rows[0]["data"]["error"] == long_error


def test_build_api_rows_preserves_full_iteration_error_in_data() -> None:
    long_error = "timeout " * 2000
    operations = {
        "perform_reviews": _op(
            iterations=[
                _iter(success=False, extra={"error": long_error}),
            ],
        ),
    }

    rows = post_ai_reviewer_operations.build_api_rows(
        operations=operations,
        merged_skills=[_skill(id="alpha")],
        repo="frontend",
        pr_number=1,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="shadow",
        created_at="2026-05-19T20:00:00Z",
    )

    iteration_row = rows[1]
    assert len(iteration_row["error"]) <= 4096
    assert iteration_row["error"].endswith("…")
    assert iteration_row["data"]["error"] == long_error


@pytest.mark.parametrize("bad_cost", [math.nan, math.inf, -math.inf])
def test_build_api_rows_rejects_non_finite_total_cost_usd(bad_cost: float) -> None:
    base_kwargs: dict[str, Any] = {
        "merged_skills": [],
        "repo": "frontend",
        "pr_number": 1,
        "sha": "abcdef1234567890",
        "run_id": "build-1",
        "run_mode": "shadow",
        "created_at": "2026-05-19T20:00:00Z",
    }

    with pytest.raises(ValueError, match="finite"):
        post_ai_reviewer_operations.build_api_rows(
            operations={"bad_op": _op(extra={"total_cost_usd": bad_cost})},
            **base_kwargs,
        )

    with pytest.raises(ValueError, match="finite"):
        post_ai_reviewer_operations.build_api_rows(
            operations={
                "fan_out": _op(
                    iterations=[_iter(extra={"total_cost_usd": bad_cost})],
                )
            },
            **base_kwargs,
        )


def test_build_api_rows_rejects_non_finite_numeric_in_data_blob() -> None:
    with pytest.raises(ValueError, match="non-finite"):
        post_ai_reviewer_operations.build_api_rows(
            operations={
                "merge_skill_selections": _op(extra={"overlap_ratio": math.nan}),
            },
            merged_skills=[],
            repo="frontend",
            pr_number=1,
            sha="abcdef1234567890",
            run_id="build-1",
            run_mode="shadow",
            created_at="2026-05-19T20:00:00Z",
        )


def test_build_api_rows_validates_inputs(tmp_path: Path) -> None:
    base_kwargs: dict[str, Any] = {
        "operations": {"op_a": _op()},
        "merged_skills": [],
        "repo": "frontend",
        "pr_number": 1,
        "sha": "abcdef1234567890",
        "run_id": "build-1",
        "run_mode": "shadow",
        "created_at": "2026-05-19T20:00:00Z",
    }

    with pytest.raises(ValueError, match="repo"):
        post_ai_reviewer_operations.build_api_rows(**{**base_kwargs, "repo": ""})
    with pytest.raises(ValueError, match="pr_number"):
        post_ai_reviewer_operations.build_api_rows(**{**base_kwargs, "pr_number": 0})
    with pytest.raises(ValueError, match="sha"):
        post_ai_reviewer_operations.build_api_rows(**{**base_kwargs, "sha": "abc"})
    with pytest.raises(ValueError, match="run_id"):
        post_ai_reviewer_operations.build_api_rows(**{**base_kwargs, "run_id": ""})
    with pytest.raises(ValueError, match="run_mode"):
        post_ai_reviewer_operations.build_api_rows(
            **{**base_kwargs, "run_mode": "staging"}  # type: ignore[arg-type]
        )


def test_build_api_rows_accepts_swarm_run_mode() -> None:
    rows = post_ai_reviewer_operations.build_api_rows(
        operations={"op_a": _op()},
        merged_skills=[],
        repo="frontend",
        pr_number=1,
        sha="abcdef1234567890",
        run_id="build-1",
        run_mode="swarm",
        created_at="2026-05-19T20:00:00Z",
    )
    assert rows[0]["run_mode"] == "swarm"


def test_main_happy_path_posts_rows_and_prints_summary(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    operations_path = tmp_path / "operations.json"
    skills_path = tmp_path / "selected_skills_merged.json"
    _write_operations(
        operations_path,
        {
            "perform_reviews": _op(
                iterations=[_iter()],
            ),
        },
    )
    _write_merged_skills(skills_path, [_skill(id="alpha")])

    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    captured: dict[str, Any] = {}

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps({"received": 2, "emitted": 2, "dropped": 0}).encode(
                "utf-8"
            )

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        captured["url"] = request.full_url
        captured["body"] = json.loads(request.data.decode("utf-8"))  # type: ignore[union-attr]
        captured["headers"] = dict(request.headers)
        return FakeResponse()

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_ai_reviewer_operations.main(
            [
                "--operations",
                str(operations_path),
                "--skills-merged",
                str(skills_path),
                "--repo",
                "frontend",
                "--pr-number",
                "123",
                "--sha",
                "1234567890abcdef",
                "--run-mode",
                "shadow",
                "--run-id",
                "explicit-run",
            ]
        )

    assert code == 0
    assert captured["url"] == "https://pr-bot.example/external/ai-reviewer/operations"
    assert captured["headers"]["Authorization"] == "Bearer secret-token"
    assert "X-pr-bot-auth-token" not in captured["headers"]
    # Wire format: `{ rows: [...] }`. 1 parent + 1 iteration = 2 rows.
    assert len(captured["body"]["rows"]) == 2
    summary = json.loads(stdout.getvalue())
    assert summary["sent"] == 2
    assert summary["batches"] == 1
    assert summary["received"] == 2
    assert summary["emitted"] == 2
    assert summary["dropped"] == 0
    assert summary["run_id"] == "explicit-run"
    assert summary["run_mode"] == "shadow"


def test_main_batches_at_500_rows(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    """501 rows split into two batches (500 + 1)."""
    # Build 250 fan-out parents, each with one iteration, → 500 rows. Add
    # one more bare op to trigger the second batch.
    operations: dict[str, dict[str, Any]] = {
        "extra_op": _op(),
    }
    skills: list[dict[str, Any]] = []
    for i in range(250):
        op_id = f"perform_reviews_{i}"
        operations[op_id] = _op(iterations=[_iter()])
        skills.append(_skill(id=f"skill_{i}"))
    # `_build_api_rows` only treats the literal "perform_reviews" id as
    # the skill-aligned fan-out, so the synthetic ops above won't try to
    # consume `skills`. Drop the unused list to keep the test pure.

    operations_path = tmp_path / "operations.json"
    _write_operations(operations_path, operations)

    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    batch_sizes: list[int] = []

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps({"received": 0, "emitted": 0, "dropped": 0}).encode(
                "utf-8"
            )

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        body = json.loads(request.data.decode("utf-8"))  # type: ignore[union-attr]
        batch_sizes.append(len(body["rows"]))
        return FakeResponse()

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    code = post_ai_reviewer_operations.main(
        [
            "--operations",
            str(operations_path),
            "--repo",
            "frontend",
            "--pr-number",
            "1",
            "--sha",
            "abcdef1234567890",
            "--run-mode",
            "shadow",
            "--run-id",
            "r",
        ]
    )

    # 1 extra_op + 250 * (parent + iteration) = 501 rows
    assert code == 0
    assert batch_sizes == [500, 1]


def test_main_uses_buildkite_run_id_when_unset(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    operations_path = tmp_path / "operations.json"
    _write_operations(operations_path, {"op_a": _op()})

    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")
    monkeypatch.setenv("BUILDKITE_BUILD_ID", "bk-build-789")

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps({"received": 1, "emitted": 1, "dropped": 0}).encode(
                "utf-8"
            )

    monkeypatch.setattr(
        urllib.request,
        "urlopen",
        lambda _request, timeout: FakeResponse(),
    )

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_ai_reviewer_operations.main(
            [
                "--operations",
                str(operations_path),
                "--repo",
                "frontend",
                "--pr-number",
                "1",
                "--sha",
                "abcdef1234567890",
                "--run-mode",
                "shadow",
            ]
        )

    assert code == 0
    assert json.loads(stdout.getvalue())["run_id"] == "bk-build-789"


def test_main_falls_back_to_uuid_run_id(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    operations_path = tmp_path / "operations.json"
    _write_operations(operations_path, {"op_a": _op()})

    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")
    monkeypatch.delenv("BUILDKITE_BUILD_ID", raising=False)
    monkeypatch.setattr(
        post_ai_reviewer_operations.uuid,
        "uuid4",
        lambda: "uuid-run-id",
    )

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps({"received": 1, "emitted": 1, "dropped": 0}).encode(
                "utf-8"
            )

    monkeypatch.setattr(
        urllib.request,
        "urlopen",
        lambda _request, timeout: FakeResponse(),
    )

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_ai_reviewer_operations.main(
            [
                "--operations",
                str(operations_path),
                "--repo",
                "frontend",
                "--pr-number",
                "1",
                "--sha",
                "abcdef1234567890",
                "--run-mode",
                "shadow",
            ]
        )

    assert code == 0
    assert json.loads(stdout.getvalue())["run_id"] == "uuid-run-id"


def test_main_resolves_sha_from_pr_summary(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    operations_path = tmp_path / "operations.json"
    summary_path = tmp_path / "pr_summary.json"
    _write_operations(operations_path, {"op_a": _op()})
    summary_path.write_text(
        json.dumps({"head_sha": "deadbeefdeadbeef"}) + "\n",
        encoding="utf-8",
    )

    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    captured_sha: list[str] = []

    class FakeResponse:
        status = 200
        headers = {"Content-Type": "application/json"}

        def __enter__(self) -> "FakeResponse":
            return self

        def __exit__(self, *_args: object) -> None:
            return None

        def read(self) -> bytes:
            return json.dumps({"received": 1, "emitted": 1, "dropped": 0}).encode(
                "utf-8"
            )

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> FakeResponse:
        body = json.loads(request.data.decode("utf-8"))  # type: ignore[union-attr]
        captured_sha.append(body["rows"][0]["sha"])
        return FakeResponse()

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    code = post_ai_reviewer_operations.main(
        [
            "--operations",
            str(operations_path),
            "--pr-summary",
            str(summary_path),
            "--repo",
            "frontend",
            "--pr-number",
            "1",
            "--run-mode",
            "shadow",
        ]
    )

    assert code == 0
    assert captured_sha == ["deadbeefdeadbeef"]


def test_main_returns_1_on_missing_api_url(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    operations_path = tmp_path / "operations.json"
    _write_operations(operations_path, {"op_a": _op()})

    monkeypatch.delenv("PR_BOT_API_BASE_URL", raising=False)
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    code = post_ai_reviewer_operations.main(
        [
            "--operations",
            str(operations_path),
            "--repo",
            "frontend",
            "--pr-number",
            "1",
            "--sha",
            "abcdef1234567890",
            "--run-mode",
            "shadow",
        ]
    )
    assert code == 1


def test_main_returns_1_on_missing_api_key(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    operations_path = tmp_path / "operations.json"
    _write_operations(operations_path, {"op_a": _op()})

    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.delenv("PR_BOT_API_KEY", raising=False)

    code = post_ai_reviewer_operations.main(
        [
            "--operations",
            str(operations_path),
            "--repo",
            "frontend",
            "--pr-number",
            "1",
            "--sha",
            "abcdef1234567890",
            "--run-mode",
            "shadow",
        ]
    )
    assert code == 1


def test_main_returns_1_on_api_failure(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    operations_path = tmp_path / "operations.json"
    _write_operations(operations_path, {"op_a": _op()})

    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> object:
        raise urllib.error.URLError("connection refused")

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    code = post_ai_reviewer_operations.main(
        [
            "--operations",
            str(operations_path),
            "--repo",
            "frontend",
            "--pr-number",
            "1",
            "--sha",
            "abcdef1234567890",
            "--run-mode",
            "shadow",
        ]
    )
    assert code == 1


def test_main_returns_1_on_http_error(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    operations_path = tmp_path / "operations.json"
    _write_operations(operations_path, {"op_a": _op()})

    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    def fake_urlopen(request: urllib.request.Request, timeout: int) -> object:
        raise urllib.error.HTTPError(
            request.full_url,
            401,
            "Unauthorized",
            hdrs=None,
            fp=None,
        )

    monkeypatch.setattr(urllib.request, "urlopen", fake_urlopen)

    code = post_ai_reviewer_operations.main(
        [
            "--operations",
            str(operations_path),
            "--repo",
            "frontend",
            "--pr-number",
            "1",
            "--sha",
            "abcdef1234567890",
            "--run-mode",
            "shadow",
        ]
    )
    assert code == 1


def test_main_handles_empty_operations_dict_gracefully(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    """Empty `operations` (e.g. hard pre-DAG failure) emits 0 rows, exit 0."""
    operations_path = tmp_path / "operations.json"
    _write_operations(operations_path, {})

    monkeypatch.setenv("PR_BOT_API_BASE_URL", "https://pr-bot.example")
    monkeypatch.setenv("PR_BOT_API_KEY", "secret-token")

    urlopen_calls: list[Any] = []
    monkeypatch.setattr(
        urllib.request,
        "urlopen",
        lambda _r, timeout: urlopen_calls.append(_r),  # noqa: ARG005
    )

    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = post_ai_reviewer_operations.main(
            [
                "--operations",
                str(operations_path),
                "--repo",
                "frontend",
                "--pr-number",
                "1",
                "--sha",
                "abcdef1234567890",
                "--run-mode",
                "shadow",
            ]
        )

    assert code == 0
    # No HTTP call when there are no rows to send.
    assert urlopen_calls == []
    summary = json.loads(stdout.getvalue())
    assert summary["sent"] == 0
    assert summary["batches"] == 0


def test_read_operations_handles_legacy_dump_without_operations_key(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    """Older ai-executor builds wrote `--output` without `operations` — be graceful."""
    operations_path = tmp_path / "operations.json"
    operations_path.write_text(
        json.dumps(
            {
                "execution_summary": {
                    "total_operations": 0,
                    "successful_operations": 0,
                },
                "results": [],
            }
        ),
        encoding="utf-8",
    )

    operations = post_ai_reviewer_operations._read_operations(operations_path)
    assert operations == {}
