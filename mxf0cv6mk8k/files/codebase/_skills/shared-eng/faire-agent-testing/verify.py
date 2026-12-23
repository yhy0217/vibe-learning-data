#!/usr/bin/env python3
"""
Agent Verification CLI

Runs a pipeline of verifiers against faire-agent YAML profiles.

Usage:
    python verify.py agent.yaml
    python verify.py .agent-profiles/agents/*.yaml
    python verify.py agent.yaml --verifiers schema,lint
    python verify.py agent.yaml --skip lint
    python verify.py agent.yaml --verbose
"""

import argparse
import sys
from pathlib import Path
from typing import List, Optional

from verifiers import lint, schema

VERIFIERS = {
    "schema": schema.verify,
    "lint": lint.verify,
}

DEFAULT_VERIFIERS = ["schema", "lint"]


class VerificationResult:
    def __init__(
        self, verifier: str, passed: bool, message: str, details: Optional[str] = None
    ):
        self.verifier = verifier
        self.passed = passed
        self.message = message
        self.details = details

    def __str__(self):
        status = "✅" if self.passed else "❌"
        result = f"{status} {self.verifier}: {self.message}"
        if self.details and not self.passed:
            result += f"\n   {self.details}"
        return result


def run_verifiers(
    agent_path: Path,
    verifiers: List[str],
    verbose: bool = False,
    fail_fast: bool = True,
) -> List[VerificationResult]:
    results = []

    for verifier_name in verifiers:
        if verifier_name not in VERIFIERS:
            results.append(
                VerificationResult(
                    verifier_name, False, f"Unknown verifier: {verifier_name}"
                )
            )
            continue

        verifier_fn = VERIFIERS[verifier_name]

        if verbose:
            print(f"Running {verifier_name} verifier on {agent_path}...")

        try:
            passed, message, details = verifier_fn(agent_path)
            result = VerificationResult(verifier_name, passed, message, details)
        except Exception as e:
            result = VerificationResult(
                verifier_name, False, "Verifier crashed", str(e)
            )

        results.append(result)

        if not result.passed and fail_fast:
            break

    return results


def verify_agent(
    agent_path: Path,
    verifiers: List[str],
    verbose: bool = False,
    fail_fast: bool = True,
) -> bool:
    print(f"\n{'='*60}")
    print(f"Verifying: {agent_path}")
    print(f"{'='*60}")

    results = run_verifiers(agent_path, verifiers, verbose, fail_fast)

    for result in results:
        print(result)

    all_passed = all(r.passed for r in results)

    if all_passed:
        print(f"\n✅ All verifiers passed for {agent_path}")
    else:
        print(f"\n❌ Verification failed for {agent_path}")

    return all_passed


def main():
    parser = argparse.ArgumentParser(
        description="Verify faire-agent profiles against quality standards",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=__doc__,
    )
    parser.add_argument(
        "paths",
        nargs="*",
        type=Path,
        help="Paths to agent YAML files to verify",
    )
    parser.add_argument(
        "--verifiers",
        type=str,
        default=",".join(DEFAULT_VERIFIERS),
        help=f"Comma-separated list of verifiers to run (default: {','.join(DEFAULT_VERIFIERS)})",
    )
    parser.add_argument(
        "--skip",
        type=str,
        default="",
        help="Comma-separated list of verifiers to skip",
    )
    parser.add_argument(
        "--verbose",
        "-v",
        action="store_true",
        help="Show verbose output",
    )
    parser.add_argument(
        "--no-fail-fast",
        action="store_true",
        help="Continue running verifiers even after failure",
    )
    parser.add_argument(
        "--list",
        action="store_true",
        help="List available verifiers and exit",
    )

    args = parser.parse_args()

    if args.list:
        print("Available verifiers:")
        for name in VERIFIERS:
            default = "(default)" if name in DEFAULT_VERIFIERS else ""
            print(f"  - {name} {default}")
        sys.exit(0)

    if not args.paths:
        print("Usage: python verify.py <agent.yaml> [agent2.yaml ...]", file=sys.stderr)
        sys.exit(1)

    verifiers = [v.strip() for v in args.verifiers.split(",") if v.strip()]
    skip = [v.strip() for v in args.skip.split(",") if v.strip()]
    verifiers = [v for v in verifiers if v not in skip]

    if not verifiers:
        print("Error: No verifiers to run")
        sys.exit(1)

    all_passed = True
    for path in args.paths:
        if not path.exists():
            print(f"⏭️  {path}: Skipped (file deleted)")
            continue

        if not path.is_file():
            print(f"⏭️  {path}: Skipped (not a file)")
            continue

        passed = verify_agent(
            path,
            verifiers,
            verbose=args.verbose,
            fail_fast=not args.no_fail_fast,
        )
        if not passed:
            all_passed = False

    print(f"\n{'='*60}")
    if all_passed:
        print("✅ All agents verified successfully")
        sys.exit(0)
    else:
        print("❌ Some agents failed verification")
        sys.exit(1)


if __name__ == "__main__":
    main()
