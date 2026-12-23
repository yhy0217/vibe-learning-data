"""
test_validate_all.py — pytest tests for validate_all.py orchestrator.

Tests cover:
- No issues → STATUS=READY, BLOCKING_ISSUE=NONE
- Stale artifacts → STATUS=BLOCKED, BLOCKING_ISSUE=STALENESS
- Missing artifacts (product_feature, no prd.md) → MISSING_COUNT=1
- Missing artifacts (technical_initiative, no frd.md) → MISSING_COUNT=1
- Critical refs issue → STATUS=BLOCKED, BLOCKING_ISSUE=CRITICAL
- Major issues only → STATUS=WARN
- --json output → valid JSON
- --quick output → summary lines only
- NEXT_ARTIFACT logic for each phase
- Missing spec.json → exits 1
- Type-aware artifact ordering (14 cases ported from bash test suite)
"""

import json
import re
import sys
from contextlib import ExitStack
from pathlib import Path
from unittest.mock import patch

# Ensure scripts directory is on path for direct imports
sys.path.insert(0, str(Path(__file__).parent.parent))

import validate_all

_ANSI_RE = re.compile(r"\x1b\[[0-9;]*m")

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def _make_spec_json(
    spec_dir: Path,
    spec_type: str = "product_feature",
    name: str = "test-spec",
    execution_engine: str | object | None = "__OMIT__",
) -> None:
    spec_dir.mkdir(parents=True, exist_ok=True)
    payload: dict[str, object] = {"spec": {"name": name}, "type": spec_type}
    if execution_engine != "__OMIT__":
        payload["execution_engine"] = execution_engine
    (spec_dir / "spec.json").write_text(json.dumps(payload), encoding="utf-8")


def _touch_artifact(spec_dir: Path, *names: str) -> None:
    for name in names:
        (spec_dir / f"{name}.md").write_text(f"# {name}\n", encoding="utf-8")


def _invoke_main(
    spec_dir: Path,
    *extra_args: str,
    staleness_result: tuple[bool, str] = (False, ""),
    reference_result: tuple[list[str], list[str], list[str]] | None = None,
    patch_validators: bool = True,
) -> tuple[str, int]:
    """
    Invoke validate_all.main() with mocked argv; capture stdout and exit code.
    Returns (stdout_text, exit_code).
    """
    if reference_result is None:
        reference_result = ([], [], [])

    argv = ["validate_all.py", str(spec_dir)] + list(extra_args)
    captured_lines: list[str] = []
    original_print = print

    def fake_print(*args, **kwargs) -> None:
        if kwargs.get("file") in (None, sys.stdout):
            captured_lines.append(" ".join(str(a) for a in args))
        else:
            original_print(*args, **kwargs)

    exit_code = 0
    with ExitStack() as stack:
        stack.enter_context(patch("sys.argv", argv))
        stack.enter_context(patch("builtins.print", side_effect=fake_print))

        if patch_validators:
            stack.enter_context(
                patch(
                    "validate_all.check_staleness_all",
                    return_value=staleness_result,
                )
            )
            stack.enter_context(
                patch(
                    "validate_all.validate_references",
                    return_value=reference_result,
                )
            )

        try:
            validate_all.main()
        except SystemExit as exc:
            exit_code = int(exc.code) if exc.code is not None else 0

    return "\n".join(captured_lines), exit_code


def _run_validate(spec_dir: Path, *extra_args: str) -> tuple[str, int]:
    """Run validate_all.main() with default clean validator results."""
    return _invoke_main(spec_dir, *extra_args)


def _summary_field(output: str, field: str) -> str:
    """Extract a single field value from the VALIDATION_SUMMARY block."""
    for line in output.splitlines():
        if line.startswith(f"{field}:"):
            parts = line.split(":", 1)
            return parts[1].strip() if len(parts) > 1 else ""
    return ""


def _strip_ansi(text: str) -> str:
    """Remove ANSI escape codes to simplify output assertions."""
    return _ANSI_RE.sub("", text)


# ---------------------------------------------------------------------------
# Basic pass / fail scenarios
# ---------------------------------------------------------------------------


def test_no_issues_ready(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _run_validate(tmp_path)

    assert _summary_field(output, "STATUS") == "READY"
    assert _summary_field(output, "BLOCKING_ISSUE") == "NONE"
    assert _summary_field(output, "MISSING_COUNT") == "0"
    assert _summary_field(output, "NEXT_ARTIFACT") == "none"
    assert exit_code == 0


def test_stale_artifacts_blocked(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _invoke_main(
        tmp_path,
        staleness_result=(True, "stale report"),
    )
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "BLOCKING_ISSUE") == "STALENESS"
    assert _summary_field(output, "STALENESS_COUNT") == "1"
    assert exit_code == 1  # stale → major issue


def test_stale_artifacts_count_each_stale_file(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _invoke_main(
        tmp_path,
        staleness_result=(
            True,
            "\n".join(
                [
                    "=== Summary ===",
                    "Total files checked: 4",
                    "Stale files: 2",
                    "",
                    "Stale files found:",
                    "  x prd.md",
                    "  x frd.md",
                ]
            ),
        ),
    )

    assert _summary_field(output, "STALENESS_COUNT") == "2"
    assert _summary_field(output, "MAJOR_COUNT") == "2"
    assert exit_code == 1


def test_missing_artifact_product_feature_no_prd(tmp_path: Path) -> None:
    """product_feature with no prd.md → MISSING_COUNT=1, BLOCKED."""
    _make_spec_json(tmp_path, spec_type="product_feature")

    output, exit_code = _run_validate(tmp_path)

    assert _summary_field(output, "MISSING_COUNT") == "1"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"
    assert _summary_field(output, "STATUS") == "BLOCKED"


def test_missing_artifact_technical_initiative_no_frd(tmp_path: Path) -> None:
    """technical_initiative with no frd.md (PRD optional) → MISSING_COUNT=1, BLOCKED."""
    _make_spec_json(tmp_path, spec_type="technical_initiative")

    output, exit_code = _run_validate(tmp_path)

    assert _summary_field(output, "MISSING_COUNT") == "1"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"
    assert _summary_field(output, "STATUS") == "BLOCKED"


def test_critical_refs_issue(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _invoke_main(
        tmp_path,
        reference_result=(["CRITICAL: prd.md references non-existent file"], [], []),
    )
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "BLOCKING_ISSUE") == "CRITICAL"
    assert _summary_field(output, "CRITICAL_COUNT") == "1"
    assert exit_code == 2


def test_major_issues_only_warn(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _invoke_main(
        tmp_path,
        reference_result=([], ["MAJOR: broken link"], []),
    )
    assert _summary_field(output, "STATUS") == "WARN"
    assert _summary_field(output, "BLOCKING_ISSUE") == "NONE"
    assert _summary_field(output, "MAJOR_COUNT") == "1"
    assert exit_code == 1


# ---------------------------------------------------------------------------
# Output mode tests
# ---------------------------------------------------------------------------


def test_json_output_valid(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    raw, _ = _invoke_main(tmp_path, "--json")
    # Strip VALIDATION_SUMMARY (not valid JSON) — it appears after the JSON block
    # Find the JSON object boundaries
    start = raw.index("{")
    # Find matching closing brace
    depth = 0
    end = start
    for i, ch in enumerate(raw[start:], start):
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                end = i
                break

    parsed = json.loads(raw[start : end + 1])
    assert "spec_name" in parsed
    assert "overall_status" in parsed
    assert "critical_count" in parsed
    assert parsed["critical_count"] == 0


def test_json_output_matches_legacy_status_labels(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)

    raw, _ = _invoke_main(tmp_path, "--json")
    start = raw.index("{")
    end = raw.index("\n---", start)
    parsed = json.loads(raw[start:end])

    assert parsed["overall_status"] == "✅ Ready"
    assert parsed["validations"]["staleness"] == "✅"
    assert parsed["validations"]["references"] == "✅"


def test_quick_output_summary_lines(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, _ = _run_validate(tmp_path, "--quick")

    assert "Issues:" in output
    assert "Critical:" in output
    assert "Major:" in output
    assert "Minor:" in output
    # Should not have the full table
    assert "Structural Validation" not in output


def test_quick_output_preserves_legacy_missing_status_label(tmp_path: Path) -> None:
    _make_spec_json(tmp_path, spec_type="product_feature")

    output, _ = _run_validate(tmp_path, "--quick")

    assert "Status: ✅ Ready" in _strip_ansi(output)
    assert _summary_field(output, "STATUS") == "BLOCKED"


def test_full_output_strips_issue_severity_prefixes(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, _ = _invoke_main(
        tmp_path,
        reference_result=(["CRITICAL: broken ref"], ["MAJOR: broken link"], []),
    )
    stripped_output = _strip_ansi(output)

    assert "1. broken ref" in stripped_output
    assert "2. broken link" in stripped_output
    assert "CRITICAL: broken ref" not in stripped_output
    assert "MAJOR: broken link" not in stripped_output


def test_references_status_does_not_inherit_staleness_warning(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, _ = _invoke_main(
        tmp_path,
        staleness_result=(
            True,
            "\n".join(
                [
                    "=== Summary ===",
                    "Total files checked: 4",
                    "Stale files: 1",
                    "",
                    "Stale files found:",
                    "  x prd.md",
                ]
            ),
        ),
    )

    assert "│ ✅ References      All links valid          │" in _strip_ansi(output)


# ---------------------------------------------------------------------------
# NEXT_ARTIFACT logic tests
# ---------------------------------------------------------------------------


def test_next_artifact_prd(tmp_path: Path) -> None:
    """product_feature with no artifacts → next is prd (but BLOCKED/MISSING so 'unknown')."""
    _make_spec_json(tmp_path, spec_type="product_feature")

    output, _ = _run_validate(tmp_path)

    assert _summary_field(output, "NEXT_ARTIFACT") == "unknown"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"


def test_next_artifact_frd_after_prd(tmp_path: Path) -> None:
    """product_feature with prd only → next is frd (BLOCKED/MISSING → 'unknown')."""
    _make_spec_json(tmp_path, spec_type="product_feature")
    _touch_artifact(tmp_path, "prd")

    output, _ = _run_validate(tmp_path)

    assert _summary_field(output, "NEXT_ARTIFACT") == "unknown"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"


def test_next_artifact_edd_after_frd(tmp_path: Path) -> None:
    """product_feature prd+frd → next is edd (BLOCKED/MISSING → 'unknown')."""
    _make_spec_json(tmp_path, spec_type="product_feature")
    _touch_artifact(tmp_path, "prd", "frd")

    output, _ = _run_validate(tmp_path)

    assert _summary_field(output, "NEXT_ARTIFACT") == "unknown"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"


def test_next_artifact_tasks_after_edd(tmp_path: Path) -> None:
    """product_feature prd+frd+edd → next is tasks (BLOCKED/MISSING → 'unknown')."""
    _make_spec_json(tmp_path, spec_type="product_feature")
    _touch_artifact(tmp_path, "prd", "frd", "edd")

    output, _ = _run_validate(tmp_path)

    assert _summary_field(output, "NEXT_ARTIFACT") == "unknown"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"


def test_next_artifact_none_when_complete(tmp_path: Path) -> None:
    """All artifacts present → NEXT_ARTIFACT=none."""
    _make_spec_json(tmp_path, spec_type="product_feature")
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, _ = _run_validate(tmp_path)

    assert _summary_field(output, "NEXT_ARTIFACT") == "none"
    assert _summary_field(output, "STATUS") == "READY"


# ---------------------------------------------------------------------------
# Error handling
# ---------------------------------------------------------------------------


def test_missing_spec_json_exits_1(tmp_path: Path) -> None:
    """Directory exists but no spec.json → exit 1."""
    _, exit_code = _invoke_main(tmp_path, patch_validators=False)

    assert exit_code == 1


# ---------------------------------------------------------------------------
# Type-aware artifact ordering (ported from bash test suite)
# ---------------------------------------------------------------------------


def _run_type_test(
    tmp_path: Path,
    spec_type: str,
    artifacts: list[str],
) -> str:
    _make_spec_json(tmp_path, spec_type=spec_type)
    if artifacts:
        _touch_artifact(tmp_path, *artifacts)
    output, _ = _run_validate(tmp_path, "--quick")
    return output


def test_pf1_empty_spec_blocked(tmp_path: Path) -> None:
    output = _run_type_test(tmp_path, "product_feature", [])
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"
    assert _summary_field(output, "MISSING_COUNT") == "1"


def test_pf2_prd_only(tmp_path: Path) -> None:
    output = _run_type_test(tmp_path, "product_feature", ["prd"])
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"
    assert _summary_field(output, "MISSING_COUNT") == "1"


def test_pf3_prd_frd(tmp_path: Path) -> None:
    output = _run_type_test(tmp_path, "product_feature", ["prd", "frd"])
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "MISSING_COUNT") == "1"


def test_pf4_prd_frd_edd(tmp_path: Path) -> None:
    output = _run_type_test(tmp_path, "product_feature", ["prd", "frd", "edd"])
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "MISSING_COUNT") == "1"


def test_pf5_all_complete(tmp_path: Path) -> None:
    output = _run_type_test(tmp_path, "product_feature", ["prd", "frd", "edd", "tasks"])
    assert _summary_field(output, "STATUS") == "READY"
    assert _summary_field(output, "BLOCKING_ISSUE") == "NONE"
    assert _summary_field(output, "MISSING_COUNT") == "0"
    assert _summary_field(output, "NEXT_ARTIFACT") == "none"


def test_ti1_empty_spec_frd_missing(tmp_path: Path) -> None:
    """technical_initiative empty spec → FRD is first missing required artifact."""
    output = _run_type_test(tmp_path, "technical_initiative", [])
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"
    assert _summary_field(output, "MISSING_COUNT") == "1"


def test_ti2_prd_only_still_blocked(tmp_path: Path) -> None:
    """technical_initiative PRD only → PRD is optional, FRD still required → BLOCKED."""
    output = _run_type_test(tmp_path, "technical_initiative", ["prd"])
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"
    assert _summary_field(output, "MISSING_COUNT") == "1"


def test_ti3_frd_only(tmp_path: Path) -> None:
    output = _run_type_test(tmp_path, "technical_initiative", ["frd"])
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "MISSING_COUNT") == "1"


def test_ti4_frd_edd(tmp_path: Path) -> None:
    output = _run_type_test(tmp_path, "technical_initiative", ["frd", "edd"])
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "MISSING_COUNT") == "1"


def test_ti5_minimum_complete(tmp_path: Path) -> None:
    """technical_initiative FRD+EDD+tasks (no PRD) → READY."""
    output = _run_type_test(tmp_path, "technical_initiative", ["frd", "edd", "tasks"])
    assert _summary_field(output, "STATUS") == "READY"
    assert _summary_field(output, "MISSING_COUNT") == "0"
    assert _summary_field(output, "NEXT_ARTIFACT") == "none"


def test_ti6_complete_with_optional_prd(tmp_path: Path) -> None:
    output = _run_type_test(
        tmp_path, "technical_initiative", ["prd", "frd", "edd", "tasks"]
    )
    assert _summary_field(output, "STATUS") == "READY"
    assert _summary_field(output, "MISSING_COUNT") == "0"
    assert _summary_field(output, "NEXT_ARTIFACT") == "none"


def test_diff1_frd_edd_tasks_blocked_for_product_feature(tmp_path: Path) -> None:
    """FRD+EDD+tasks is BLOCKED for product_feature (PRD required)."""
    output = _run_type_test(tmp_path, "product_feature", ["frd", "edd", "tasks"])
    assert _summary_field(output, "STATUS") == "BLOCKED"
    assert _summary_field(output, "BLOCKING_ISSUE") == "MISSING"
    assert _summary_field(output, "MISSING_COUNT") == "1"


def test_diff2_frd_edd_tasks_ready_for_technical_initiative(tmp_path: Path) -> None:
    """FRD+EDD+tasks is READY for technical_initiative (no PRD needed)."""
    output = _run_type_test(tmp_path, "technical_initiative", ["frd", "edd", "tasks"])
    assert _summary_field(output, "STATUS") == "READY"
    assert _summary_field(output, "BLOCKING_ISSUE") == "NONE"
    assert _summary_field(output, "MISSING_COUNT") == "0"


def test_compat_no_type_field_defaults_to_product_feature(tmp_path: Path) -> None:
    """spec.json without type field defaults to product_feature."""
    (tmp_path / "spec.json").write_text(
        json.dumps({"spec": {"name": "legacy-spec"}}), encoding="utf-8"
    )
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _run_validate(tmp_path)

    assert _summary_field(output, "STATUS") == "READY"
    assert _summary_field(output, "MISSING_COUNT") == "0"
    assert _summary_field(output, "NEXT_ARTIFACT") == "none"
    assert exit_code == 0


# ---------------------------------------------------------------------------
# execution_engine validation
# ---------------------------------------------------------------------------


def test_execution_engine_absent_does_not_add_minor_issue(tmp_path: Path) -> None:
    _make_spec_json(tmp_path)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _run_validate(tmp_path)

    assert _summary_field(output, "STATUS") == "READY"
    assert _summary_field(output, "MINOR_COUNT") == "0"
    assert exit_code == 0


def test_execution_engine_orca_does_not_add_minor_issue(tmp_path: Path) -> None:
    _make_spec_json(tmp_path, execution_engine="orca")
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _run_validate(tmp_path)

    assert _summary_field(output, "STATUS") == "READY"
    assert _summary_field(output, "MINOR_COUNT") == "0"
    assert exit_code == 0


def test_execution_engine_samurai_does_not_add_minor_issue(tmp_path: Path) -> None:
    _make_spec_json(tmp_path, execution_engine="samurai")
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _run_validate(tmp_path)

    assert _summary_field(output, "STATUS") == "READY"
    assert _summary_field(output, "MINOR_COUNT") == "0"
    assert exit_code == 0


def test_execution_engine_invalid_value_adds_minor_warn(tmp_path: Path) -> None:
    _make_spec_json(tmp_path, execution_engine="jenkins")
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _run_validate(tmp_path)

    assert _summary_field(output, "STATUS") == "WARN"
    assert _summary_field(output, "MINOR_COUNT") == "1"
    assert _summary_field(output, "BLOCKING_ISSUE") == "NONE"
    assert "execution_engine" in output
    assert "jenkins" in output
    assert exit_code == 0


def test_execution_engine_non_string_adds_minor_warn(tmp_path: Path) -> None:
    _make_spec_json(tmp_path, execution_engine=42)
    _touch_artifact(tmp_path, "prd", "frd", "edd", "tasks")

    output, exit_code = _run_validate(tmp_path)

    assert _summary_field(output, "STATUS") == "WARN"
    assert _summary_field(output, "MINOR_COUNT") == "1"
    assert "execution_engine" in output
