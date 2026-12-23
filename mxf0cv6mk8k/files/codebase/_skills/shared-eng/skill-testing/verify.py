#!/usr/bin/env python3
"""
Skill Verification CLI

Runs a pipeline of verifiers against Agent Skills to ensure quality.
Inspired by Spotify's verification loop approach for background coding agents.

Usage:
    python verify.py skills/write-skill/
    python verify.py skills/write-skill/ --verifiers schema,lint
    python verify.py skills/write-skill/ --skip lint
    python verify.py skills/write-skill/ --verbose
"""

import argparse
import os
import sys
from pathlib import Path
from typing import List

from verifiers import lint, schema

# Available verifiers in execution order
VERIFIERS = {
    "schema": schema.verify,
    "lint": lint.verify,
}

DEFAULT_VERIFIERS = ["schema", "lint"]

IS_GITHUB_ACTIONS = os.environ.get("GITHUB_ACTIONS") == "true"

# Prefix lint.verify puts on each warning line of a result's details.
WARNING_PREFIX = "(warning) "


def _annotation_path(skill_path: Path | None) -> str:
    """SKILL.md path for an annotation, relative to the workspace when possible.

    CI passes absolute skill paths; GitHub only places annotations inline on
    the PR diff when the path is relative to the repository root.
    """
    if skill_path is None:
        return "SKILL.md"
    path = Path(skill_path) / "SKILL.md"
    workspace = os.environ.get("GITHUB_WORKSPACE")
    if workspace and path.is_absolute():
        try:
            return path.relative_to(Path(workspace)).as_posix()
        except ValueError:
            pass
    return path.as_posix()


class VerificationResult:
    def __init__(
        self,
        verifier: str,
        passed: bool,
        message: str,
        details: str | None = None,
        skill_path: Path | None = None,
    ):
        self.verifier = verifier
        self.passed = passed
        self.message = message
        self.details = details
        self.skill_path = skill_path

    def __str__(self):
        status = "✅" if self.passed else "❌"
        result = f"{status} {self.verifier}: {self.message}"
        # A passing result's details are its warnings; print them too so they
        # show up in the log.
        if self.details:
            for line in self.details.split("\n"):
                result += f"\n   {line}"
        return result

    def gh_annotation(self) -> str | None:
        """GitHub Actions annotation(s) for the PR file view.

        One annotation per line of `details`, because a workflow command ends
        at the first newline: `(warning)` lines become `::warning`, every
        other line of a failing result becomes `::error`. A passing result
        with warnings stays green but still shows them inline on the PR.
        """
        if not IS_GITHUB_ACTIONS:
            return None
        file_path = _annotation_path(self.skill_path)
        lines = [ln for ln in (self.details or "").split("\n") if ln.strip()]
        if not self.passed and not lines:
            lines = [self.message]
        out = []
        for line in lines:
            if line.startswith(WARNING_PREFIX):
                warning = line.removeprefix(WARNING_PREFIX)
                out.append(
                    f"::warning file={file_path},title={self.verifier} warning::{warning}"
                )
            elif not self.passed:
                out.append(
                    f"::error file={file_path},title={self.verifier} failed::{line}"
                )
        return "\n".join(out) or None


def run_verifiers(
    skill_path: Path,
    verifiers: List[str],
    verbose: bool = False,
) -> List[VerificationResult]:
    """Run specified verifiers against a skill directory."""
    results = []

    for verifier_name in verifiers:
        if verifier_name not in VERIFIERS:
            results.append(
                VerificationResult(
                    verifier_name,
                    False,
                    f"Unknown verifier: {verifier_name}",
                    skill_path=skill_path,
                )
            )
            continue

        verifier_fn = VERIFIERS[verifier_name]

        if verbose:
            print(f"Running {verifier_name} verifier on {skill_path}...")

        try:
            passed, message, details = verifier_fn(skill_path)
            result = VerificationResult(
                verifier_name, passed, message, details, skill_path=skill_path
            )
        except Exception as e:
            result = VerificationResult(
                verifier_name, False, "Verifier crashed", str(e), skill_path=skill_path
            )

        results.append(result)

    return results


def verify_skill(
    skill_path: Path,
    verifiers: List[str],
    verbose: bool = False,
) -> List[VerificationResult]:
    """Verify a single skill. Returns list of results."""
    print(f"\n{'='*60}")
    print(f"Verifying: {skill_path}")
    print(f"{'='*60}")

    results = run_verifiers(skill_path, verifiers, verbose)

    for result in results:
        print(result)
        annotation = result.gh_annotation()
        if annotation:
            print(annotation)

    all_passed = all(r.passed for r in results)

    if all_passed:
        print(f"\n✅ All verifiers passed for {skill_path}")
    else:
        print(f"\n❌ Verification failed for {skill_path}")

    return results


def main():
    parser = argparse.ArgumentParser(
        description="Verify Agent Skills against quality standards",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=__doc__,
    )
    parser.add_argument(
        "paths", nargs="+", type=Path, help="Paths to skill directories to verify"
    )
    parser.add_argument(
        "--verifiers",
        type=str,
        default=",".join(DEFAULT_VERIFIERS),
        help=f"Comma-separated list of verifiers to run (default: {','.join(DEFAULT_VERIFIERS)})",
    )
    parser.add_argument(
        "--skip", type=str, default="", help="Comma-separated list of verifiers to skip"
    )
    parser.add_argument(
        "--verbose", "-v", action="store_true", help="Show verbose output"
    )
    parser.add_argument(
        "--list", action="store_true", help="List available verifiers and exit"
    )

    args = parser.parse_args()

    if args.list:
        print("Available verifiers:")
        for name in VERIFIERS:
            default = "(default)" if name in DEFAULT_VERIFIERS else ""
            print(f"  - {name} {default}")
        sys.exit(0)

    # Parse verifiers
    verifiers = [v.strip() for v in args.verifiers.split(",") if v.strip()]
    skip = [v.strip() for v in args.skip.split(",") if v.strip()]
    verifiers = [v for v in verifiers if v not in skip]

    if not verifiers:
        print("Error: No verifiers to run")
        sys.exit(1)

    # Verify each skill, collecting all results
    all_results: List[VerificationResult] = []
    for path in args.paths:
        if not path.exists():
            print(f"Error: Path does not exist: {path}")
            all_results.append(
                VerificationResult("setup", False, f"Path does not exist: {path}")
            )
            continue

        skill_md = path / "SKILL.md"
        if not skill_md.exists():
            print(f"Error: Not a skill directory (no SKILL.md): {path}")
            all_results.append(
                VerificationResult(
                    "setup", False, f"Not a skill directory (no SKILL.md): {path}"
                )
            )
            continue

        results = verify_skill(path, verifiers, verbose=args.verbose)
        all_results.extend(results)

    # Summary
    failures = [r for r in all_results if not r.passed]
    print(f"\n{'='*60}")
    if not failures:
        print("✅ All skills verified successfully")
        sys.exit(0)

    print(f"❌ {len(failures)} error(s) found:\n")
    for i, failure in enumerate(failures, 1):
        skill = failure.skill_path or "unknown"
        print(f"  {i}. [{failure.verifier}] {skill}")
        print(f"     {failure.message}")
        if failure.details and failure.details != failure.message:
            for line in failure.details.split("\n"):
                print(f"     {line}")
    print()
    sys.exit(1)


if __name__ == "__main__":
    main()
