#!/usr/bin/env python3
"""
List agent YAML paths referenced by package manifest(s), one path per line.

Runs full manifest validation first (same as verify_package.py), then enumerates
paths using the same resolution rules as verify_package.iter_agent_paths_from_manifest_file.

Pass --allow-missing-external-paths for manifests that span sibling repositories, so
enumeration works on a single-repo checkout; it applies to both the validation and the
enumeration pass.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import List, Optional

from verify_package import (
    iter_unique_agent_paths_for_manifests,
    load_package_schema,
    resolve_manifest_path,
    validate_package_manifest,
)


def main(argv: Optional[List[str]] = None) -> None:
    parser = argparse.ArgumentParser(
        description="Print agent YAML paths referenced by package manifests (one per line)",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=__doc__,
    )
    parser.add_argument(
        "manifests",
        nargs="+",
        type=Path,
        help="Paths to package manifest files (*.pkg.yaml, etc.)",
    )
    parser.add_argument(
        "--working-dir",
        type=Path,
        default=Path.cwd(),
        help="Working directory for path resolution when resolve_paths_from is working-dir "
        "(default: current directory)",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="Print a JSON array of paths instead of one path per line",
    )
    parser.add_argument(
        "--skip-validate",
        action="store_true",
        help="Skip manifest schema validation (use only after verify_package.py succeeded)",
    )
    parser.add_argument(
        "--allow-missing-external-paths",
        action="store_true",
        help="Skip instead of failing when a package path resolves outside --working-dir "
        "and is absent. Use for manifests that span sibling repositories, which a "
        "single-repo checkout cannot see; a missing in-repo path still fails hard, as "
        "does an external path that exists but is not a directory. Mirrors the flag of "
        "the same name on verify_package.py.",
    )
    args = parser.parse_args(argv)

    wd = args.working_dir.resolve()
    manifests = [resolve_manifest_path(m, wd) for m in args.manifests]

    if not args.skip_validate:
        try:
            schema = load_package_schema()
        except (OSError, json.JSONDecodeError) as e:
            print(f"❌ Could not load package schema: {e}", file=sys.stderr)
            sys.exit(1)

        all_errors: List[str] = []
        for m in manifests:
            errs, warns = validate_package_manifest(
                m,
                wd,
                schema=schema,
                allow_missing_external_paths=args.allow_missing_external_paths,
            )
            for w in warns:
                print(f"⚠️  {m}: {w}", file=sys.stderr)
            for e in errs:
                all_errors.append(f"{m}: {e}")
                print(f"❌ {m}: {e}", file=sys.stderr)

        if all_errors:
            print(f"\n❌ {len(all_errors)} package manifest error(s)", file=sys.stderr)
            sys.exit(1)

    paths, enum_errors = iter_unique_agent_paths_for_manifests(
        manifests,
        wd,
        allow_missing_external_paths=args.allow_missing_external_paths,
    )
    if enum_errors:
        for e in enum_errors:
            print(f"❌ {e}", file=sys.stderr)
        sys.exit(1)

    if args.json:
        print(json.dumps([str(p) for p in paths]))
    else:
        for p in paths:
            print(p)
    sys.exit(0)


if __name__ == "__main__":
    main()
