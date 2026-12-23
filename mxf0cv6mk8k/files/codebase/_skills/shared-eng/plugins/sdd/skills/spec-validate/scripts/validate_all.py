#!/usr/bin/env python3
"""
validate_all.py — Main validation orchestrator for SDD spec directories.

Usage:
    python3 validate_all.py <spec-directory> [options]

Arguments:
    spec-directory   Path to spec directory (.specs/YYYYMMDD-name)

Options:
    --quick          Summary only
    --json           JSON output
    --report         Save to validation-report.md

Exit codes:
    0 = No issues (or minor only)
    1 = Major issues found
    2 = Critical issues found
"""

import argparse
import json
import re
import sys
from dataclasses import dataclass
from pathlib import Path

from _spec_state_lib import (
    ArtifactState,
    SpecMetadataError,
    load_spec_metadata,
    validate_execution_engine,
)
from check_staleness import check_all as check_staleness_all
from validate_references import validate as validate_references

BLUE = "\033[0;34m"
GREEN = "\033[0;32m"
RED = "\033[0;31m"
YELLOW = "\033[1;33m"
NC = "\033[0m"
_STALE_COUNT_RE = re.compile(r"^Stale files:\s+(\d+)$")
_SEMANTIC_VALIDATION_NOTE = (
    "Note: Semantic validation (completeness, readiness, coherence) is "
    "performed by LLM-based validators."
)
_STRUCTURAL_CHECKS_NOTE = (
    "This script only runs fast structural checks. See SKILL.md for full validation."
)


def _colorize(text: str, color: str) -> str:
    """Wrap text in ANSI color codes."""
    return f"{color}{text}{NC}"


@dataclass(frozen=True)
class ValidationSummary:
    """Computed validation state shared across output modes."""

    spec_name: str
    critical_issues: list[str]
    major_issues: list[str]
    minor_issues: list[str]
    staleness_count: int
    missing_count: int
    blocking_issue: str
    status: str
    next_artifact: str
    staleness_status: str
    references_status: str

    @property
    def critical_count(self) -> int:
        """Return the number of critical issues."""
        return len(self.critical_issues)

    @property
    def major_count(self) -> int:
        """Return the number of major issues."""
        return len(self.major_issues)

    @property
    def minor_count(self) -> int:
        """Return the number of minor issues."""
        return len(self.minor_issues)

    @property
    def total_issues(self) -> int:
        """Return the total number of issues."""
        return self.critical_count + self.major_count + self.minor_count

    @property
    def overall_status(self) -> str:
        """Return the legacy bash-style human-readable status."""
        return _overall_status(
            self.critical_count,
            self.major_count,
            self.minor_count,
        )

    def json_output(self) -> dict[str, object]:
        """Return the JSON payload for --json mode."""
        return {
            "spec_name": self.spec_name,
            "overall_status": self.overall_status,
            "total_issues": self.total_issues,
            "critical_count": self.critical_count,
            "major_count": self.major_count,
            "minor_count": self.minor_count,
            "validations": {
                "staleness": self.staleness_status,
                "references": self.references_status,
            },
            "note": (
                "Semantic validation (completeness, readiness, coherence) "
                "performed by LLM-based validators"
            ),
        }


def _overall_status(critical_count: int, major_count: int, minor_count: int) -> str:
    """Match the legacy bash script's human-readable status label."""
    if critical_count > 0:
        return "🚨 Blocked"
    if major_count > 0 or minor_count > 0:
        return "⚠️ Issues Found"
    return "✅ Ready"


def _references_status(critical_count: int, major_count: int) -> str:
    """Match the legacy bash script's reference status symbol."""
    if critical_count > 0:
        return "🚨"
    if major_count > 0:
        return "⚠️"
    return "✅"


def _staleness_status(has_stale: bool) -> str:
    """Match the legacy bash script's staleness status symbol."""
    return "⚠️" if has_stale else "✅"


def _strip_issue_prefix(issue: str) -> str:
    """Strip severity prefixes to match the legacy displayed issue text."""
    for prefix in ("CRITICAL: ", "MAJOR: ", "MINOR: "):
        if issue.startswith(prefix):
            return issue[len(prefix) :]
    return issue


def _staleness_major_issues(stale_report: str) -> list[str]:
    """Expand the staleness report into one legacy issue entry per stale file."""
    stale_count = 0

    for line in stale_report.splitlines():
        match = _STALE_COUNT_RE.match(line.strip())
        if match:
            stale_count = int(match.group(1))
            break

    if stale_count == 0:
        stale_count = sum(
            1 for line in stale_report.splitlines() if line.startswith("  x ")
        )

    if stale_count == 0 and stale_report.strip():
        stale_count = 1

    return ["Stale artifact detected (see staleness report)"] * stale_count


def _blocking_issue(
    staleness_count: int, missing_count: int, critical_count: int
) -> str:
    """Return the highest-priority blocking issue."""
    if staleness_count > 0:
        return "STALENESS"
    if missing_count > 0:
        return "MISSING"
    if critical_count > 0:
        return "CRITICAL"
    return "NONE"


def _summary_status(blocking_issue: str, major_count: int, minor_count: int) -> str:
    """Return the machine-readable status used by spec-continue."""
    if blocking_issue != "NONE":
        return "BLOCKED"
    if major_count > 0 or minor_count > 0:
        return "WARN"
    return "READY"


def _build_validation_summary(
    spec_name: str,
    spec_type: str,
    artifact_state: ArtifactState,
    has_stale: bool,
    stale_report: str,
    ref_critical: list[str],
    ref_major: list[str],
    ref_minor: list[str],
    extra_minor: list[str] | None = None,
) -> ValidationSummary:
    """Build the validation summary shared across all output modes."""
    staleness_major_issues = _staleness_major_issues(stale_report) if has_stale else []
    critical_issues = [_strip_issue_prefix(issue) for issue in ref_critical]
    reference_major_issues = [_strip_issue_prefix(issue) for issue in ref_major]
    minor_issues = [_strip_issue_prefix(issue) for issue in ref_minor]
    if extra_minor:
        minor_issues = minor_issues + list(extra_minor)
    major_issues = staleness_major_issues + reference_major_issues

    staleness_count = len(staleness_major_issues)
    missing_count = artifact_state.missing_artifact_count(spec_type)
    blocking_issue = _blocking_issue(
        staleness_count,
        missing_count,
        len(critical_issues),
    )
    status = _summary_status(
        blocking_issue,
        len(major_issues),
        len(minor_issues),
    )
    next_artifact = (
        artifact_state.next_artifact(spec_type)
        if blocking_issue == "NONE"
        else "unknown"
    )

    return ValidationSummary(
        spec_name=spec_name,
        critical_issues=critical_issues,
        major_issues=major_issues,
        minor_issues=minor_issues,
        staleness_count=staleness_count,
        missing_count=missing_count,
        blocking_issue=blocking_issue,
        status=status,
        next_artifact=next_artifact,
        staleness_status=_staleness_status(has_stale),
        references_status=_references_status(len(ref_critical), len(ref_major)),
    )


def _print_notes() -> None:
    """Print the structural-validation note block."""
    print()
    print(_colorize(_SEMANTIC_VALIDATION_NOTE, YELLOW))
    print(_colorize(_STRUCTURAL_CHECKS_NOTE, YELLOW))
    print()


def _print_quick_report(summary: ValidationSummary) -> None:
    """Render the quick summary output."""
    print(f"{_colorize('🔍 Spec Validation: ', BLUE)}{summary.spec_name}")
    print()
    print(f"Status: {summary.overall_status}")
    print()
    print(f"Issues: {summary.total_issues} total")
    print(f"  Critical: {summary.critical_count}")
    print(f"  Major: {summary.major_count}")
    print(f"  Minor: {summary.minor_count}")


def _print_issue_section(
    label: str, color: str, icon: str, issues: list[str], start_idx: int
) -> None:
    """Render a numbered issue section when issues are present."""
    if not issues:
        return

    print(_colorize(f"{icon} {label} ({len(issues)}):", color))
    for idx, issue in enumerate(issues, start_idx):
        print(f"  {idx}. {issue}")
    print()


def _print_full_report(summary: ValidationSummary) -> None:
    """Render the full interactive report output."""
    print(f"{_colorize('🔍 Spec Validation: ', BLUE)}{summary.spec_name}")
    print()
    print(f"Status: {summary.overall_status}")
    print()
    print("┌─────────────────────────────────────────────┐")
    print("│ Structural Validation Categories            │")
    print("├─────────────────────────────────────────────┤")
    print(f"│ {summary.staleness_status} Staleness       No stale artifacts       │")
    print(f"│ {summary.references_status} References      All links valid          │")
    print("└─────────────────────────────────────────────┘")
    print()

    _print_issue_section("Critical Issues", RED, "🚨", summary.critical_issues, 1)
    _print_issue_section(
        "Major Issues",
        YELLOW,
        "⚠️",
        summary.major_issues,
        summary.critical_count + 1,
    )
    _print_issue_section(
        "Minor Issues",
        BLUE,
        "💡",
        summary.minor_issues,
        summary.critical_count + summary.major_count + 1,
    )

    print(_colorize("📊 Summary:", BLUE))
    print(f"  - Total issues: {summary.total_issues}")
    if summary.critical_count > 0:
        print(f"  - Critical: {summary.critical_count} (must fix)")
    if summary.major_count > 0:
        print(f"  - Major: {summary.major_count} (should fix)")
    if summary.minor_count > 0:
        print(f"  - Minor: {summary.minor_count} (nice to fix)")
    print()

    if summary.total_issues == 0:
        print(_colorize("✅ All validations passed!", GREEN))
        print()
        print("Next steps:")
        print("  - Advance to next phase: /spec-continue")
        print("  - Or improve quality: /spec-improve {artifact}")
        return

    print(_colorize("🎯 Recommended Next Steps:", BLUE))
    if summary.critical_count > 0:
        print("  1. Fix critical issues (blocking)")
        print("  2. Re-run /spec-validate to verify")
        print("  3. Then address major issues")
    elif summary.major_count > 0:
        print("  1. Address major issues")
        print("  2. Re-run /spec-validate")
        print("  3. Consider advancing with minor issues")
    else:
        print("  1. Fix minor issues if time permits")
        print("  2. Safe to advance to next phase")
    print()
    print("Commands to fix:")
    print("  /spec-improve {artifact}  - Fix quality issues")
    print("  /spec-draft {artifact}    - Regenerate artifact")


def _print_validation_summary(summary: ValidationSummary) -> None:
    """Render the machine-readable VALIDATION_SUMMARY block."""
    print()
    print("---")
    print("VALIDATION_SUMMARY")
    print(f"STATUS: {summary.status}")
    print(f"BLOCKING_ISSUE: {summary.blocking_issue}")
    print(f"STALENESS_COUNT: {summary.staleness_count}")
    print(f"MISSING_COUNT: {summary.missing_count}")
    print(f"CRITICAL_COUNT: {summary.critical_count}")
    print(f"MAJOR_COUNT: {summary.major_count}")
    print(f"MINOR_COUNT: {summary.minor_count}")
    print(f"NEXT_ARTIFACT: {summary.next_artifact}")
    print("---")


def _exit_code(summary: ValidationSummary) -> int:
    """Return the process exit code for the validation result."""
    if summary.critical_count > 0:
        return 2
    if summary.major_count > 0:
        return 1
    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Main validation orchestrator for SDD spec directories."
    )
    parser.add_argument(
        "spec_dir",
        help="Path to spec directory (.specs/YYYYMMDD-name)",
    )
    parser.add_argument("--quick", action="store_true", help="Summary only")
    parser.add_argument("--json", action="store_true", help="JSON output")
    parser.add_argument(
        "--report", action="store_true", help="Save to validation-report.md"
    )
    args = parser.parse_args()

    spec_dir = Path(args.spec_dir)

    if not spec_dir.is_dir():
        print(f"Error: Spec directory not found: {args.spec_dir}", file=sys.stderr)
        sys.exit(1)

    spec_dir_abs = spec_dir.resolve()
    spec_json_path = spec_dir_abs / "spec.json"

    if not spec_json_path.is_file():
        print(f"Error: spec.json not found in {args.spec_dir}", file=sys.stderr)
        print("This doesn't appear to be a valid spec directory.", file=sys.stderr)
        sys.exit(1)

    try:
        spec_metadata = load_spec_metadata(spec_json_path)
    except SpecMetadataError as exc:
        print(f"Error: Failed to read spec.json: {exc}", file=sys.stderr)
        sys.exit(1)

    spec_name = spec_metadata.name
    spec_type = spec_metadata.spec_type
    artifact_state = ArtifactState.from_spec_dir(spec_dir_abs)
    execution_engine_minor = validate_execution_engine(spec_metadata.execution_engine)

    # -------------------------------------------------------------------------
    # Run validations
    # -------------------------------------------------------------------------
    if not args.json:
        print(_colorize("🔍 Running structural validation...", BLUE))
        print()
        print(f"{_colorize('[1/2]', BLUE)} Checking for stale artifacts...")

    has_stale, stale_report = check_staleness_all(spec_dir_abs)

    if not args.json:
        print(f"{_colorize('[2/2]', BLUE)} Checking reference integrity...")

    ref_critical, ref_major, ref_minor = validate_references(spec_dir_abs)
    summary = _build_validation_summary(
        spec_name,
        spec_type,
        artifact_state,
        has_stale,
        stale_report,
        ref_critical,
        ref_major,
        ref_minor,
        extra_minor=execution_engine_minor,
    )

    # -------------------------------------------------------------------------
    # Output
    # -------------------------------------------------------------------------
    if not args.json:
        _print_notes()

    if args.json:
        print(json.dumps(summary.json_output(), indent=2))
    elif args.quick:
        _print_quick_report(summary)
    else:
        _print_full_report(summary)

    _print_validation_summary(summary)
    sys.exit(_exit_code(summary))


if __name__ == "__main__":
    main()
