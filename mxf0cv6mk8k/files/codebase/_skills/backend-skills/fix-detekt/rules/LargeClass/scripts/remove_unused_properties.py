#!/usr/bin/env python3
"""
Remove unused @Inject properties and private functions from Kotlin test files.

This script parses detekt output to identify unused properties and functions,
then removes them from the source files.

Usage:
    python3 remove_unused_properties.py <file1.kt> <file2.kt> ...

The script will:
1. Run detekt on the specified files to identify unused members
2. Parse the detekt output to find unused properties and functions
3. Remove the unused declarations from the files
4. Preserve all other content including imports, test methods, etc.
"""

import re
import subprocess  # nosec B404 - subprocess used for bazel commands
import sys
from pathlib import Path
from typing import Dict, List, Set


def _bazel_package_for(file_path: Path) -> str:
    current = file_path.resolve().parent
    cwd = Path.cwd().resolve()
    while current != current.parent:
        if (current / "BUILD.bazel").exists() or (current / "BUILD").exists():
            try:
                return current.relative_to(cwd).as_posix()
            except ValueError:
                return current.as_posix()
        current = current.parent
    return "."


def run_detekt_on_files(files: List[str]) -> str:
    """Run detekt and capture output showing unused members."""
    project_dir = Path.cwd()
    package = _bazel_package_for(Path(files[0]))
    label = f"//{package}/..."
    # trunk-ignore(bandit/B603,bandit/B607): bazel with controlled args from PATH
    query = subprocess.run(
        ["bazel", "query", f"kind(detekt, {label})"],
        capture_output=True,
        text=True,
        cwd=project_dir,
    )
    if query.returncode != 0:
        print(
            f"Error: bazel query failed for {label}:\n{query.stderr}",
            file=sys.stderr,
        )
        sys.exit(1)
    targets = [line.strip() for line in query.stdout.splitlines() if line.strip()]
    if not targets:
        print(
            f"Error: no Detekt targets found for {label}. "
            "Refusing to build the package wildcard; unused-member analysis would be skipped.",
            file=sys.stderr,
        )
        sys.exit(1)
    cmd = ["bazel", "build", *targets, "--config=remote_cache"]
    # trunk-ignore(bandit/B603): bazel with controlled args from PATH
    result = subprocess.run(cmd, capture_output=True, text=True, cwd=project_dir)
    return result.stdout + "\n" + result.stderr


def parse_detekt_unused(detekt_output: str, files: List[str]) -> Dict[str, Set[str]]:
    """
    Parse detekt output to find unused properties and functions per file.

    Returns a dict mapping filename -> set of unused member names.
    """
    unused_map: Dict[str, Set[str]] = {}

    # Pattern: /path/to/File.kt:123:45: Private property `propertyName` is unused.
    pattern = r"([^:]+):(\d+):(\d+): (?:Private property|Private function) `([^`]+)` is unused\."

    for line in detekt_output.split("\n"):
        match = re.search(pattern, line)
        if match:
            filepath, line_num, col, member_name = match.groups()
            filename = Path(filepath).name

            # Only track files we're processing
            if any(filename in f for f in files):
                if filename not in unused_map:
                    unused_map[filename] = set()
                unused_map[filename].add(member_name)

    return unused_map


def remove_unused_from_file(filepath: str, unused_members: Set[str]) -> bool:
    """
    Remove unused @Inject properties and private functions from a Kotlin file.

    Returns True if any changes were made.
    """
    with open(filepath, "r") as f:
        lines = f.readlines()

    new_lines = []
    skip_next = False
    property_buffer = []

    i = 0
    while i < len(lines):
        line = lines[i]

        # Check for @Inject annotation followed by property
        if "@Inject" in line and not skip_next:
            # Start buffering - property might be on next line
            property_buffer = [line]
            i += 1
            if i < len(lines):
                next_line = lines[i]
                property_buffer.append(next_line)

                # Check if the property is unused
                found_unused = False
                for member in unused_members:
                    if (
                        f"lateinit var {member}:" in next_line
                        or f"val {member}:" in next_line
                    ):
                        found_unused = True
                        break

                if found_unused:
                    # Skip both @Inject and property lines
                    property_buffer = []
                    i += 1
                    continue
                else:
                    # Keep both lines
                    new_lines.extend(property_buffer)
                    property_buffer = []
                    i += 1
                    continue

        # Check for file-level private function declarations
        # Pattern: private fun FunctionName(...) {
        func_match = re.match(r"private fun\s+(\w+)\s*\(", line)
        if func_match:
            func_name = func_match.group(1)
            if func_name in unused_members:
                # Skip this function - find its closing brace
                brace_count = line.count("{") - line.count("}")
                i += 1
                while i < len(lines) and brace_count > 0:
                    brace_count += lines[i].count("{") - lines[i].count("}")
                    i += 1
                continue

        # Keep this line
        new_lines.append(line)
        i += 1

    # Write back if changed
    if len(new_lines) != len(lines):
        with open(filepath, "w") as f:
            f.writelines(new_lines)
        return True

    return False


def main():
    if len(sys.argv) < 2:
        print("Usage: python3 remove_unused_properties.py <file1.kt> <file2.kt> ...")
        print(
            "\nRemoves unused @Inject properties and private functions from Kotlin test files."
        )
        print("Analyzes detekt output to identify which members are unused.")
        sys.exit(1)

    files = sys.argv[1:]

    # Validate files exist
    for filepath in files:
        if not Path(filepath).exists():
            print(f"Error: File not found: {filepath}")
            sys.exit(1)

    print("Running detekt to identify unused members...")
    detekt_output = run_detekt_on_files(files)

    print("\nParsing detekt output...")
    unused_map = parse_detekt_unused(detekt_output, files)

    if not unused_map:
        print("✓ No unused members found!")
        return

    print(f"\nFound unused members in {len(unused_map)} file(s)")
    for filename, members in unused_map.items():
        print(f"  {filename}: {len(members)} unused members")

    print("\nRemoving unused members...")
    changes_made = 0
    for filepath in files:
        filename = Path(filepath).name
        if filename in unused_map:
            if remove_unused_from_file(filepath, unused_map[filename]):
                changes_made += 1
                print(
                    f"  ✓ {filename}: Removed {len(unused_map[filename])} unused members"
                )
            else:
                print(f"  - {filename}: No changes needed")

    if changes_made > 0:
        print(f"\n✓ Updated {changes_made} file(s)")
        print("\nRun detekt again to verify all unused members are removed.")
    else:
        print("\n✓ All files are clean!")


if __name__ == "__main__":
    main()
