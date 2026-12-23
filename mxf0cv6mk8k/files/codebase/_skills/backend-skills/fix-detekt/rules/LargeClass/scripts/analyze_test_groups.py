#!/usr/bin/env python3
"""
Analyze test method groupings in a Kotlin test file

Usage: analyze_test_groups.py <test-file-path>

This script extracts all @Test methods from a Kotlin test file and displays:
- Total lines and test count
- Test names sorted alphabetically with line numbers

Useful for analyzing large test files before splitting them.
"""

import sys
from pathlib import Path

# Import shared utilities
from kotlin_test_utils import (
    count_test_annotations,
    extract_test_methods,
    get_file_line_count,
)


def main():
    if len(sys.argv) != 2:
        print("Error: No file path provided", file=sys.stderr)
        print(f"Usage: {sys.argv[0]} <test-file-path>", file=sys.stderr)
        sys.exit(1)

    file_path = Path(sys.argv[1])

    if not file_path.exists():
        print(f"Error: File not found: {file_path}", file=sys.stderr)
        sys.exit(1)

    # Extract test methods using shared utility
    test_methods = extract_test_methods(file_path)

    # Get file stats using shared utilities
    total_lines = get_file_line_count(file_path)
    total_tests = count_test_annotations(file_path)

    # Display results
    print("=== Test Method Analysis ===")
    print(f"File: {file_path}")
    print(f"Total lines: {total_lines}")
    print(f"Total test methods: {total_tests}")
    print()
    print("=== Test Names by Theme ===")
    print()

    # Sort by test name (alphabetically)
    sorted_tests = sorted(test_methods, key=lambda x: x[1].lower())

    for line_num, test_name in sorted_tests:
        print(f"{line_num}: {test_name}")


if __name__ == "__main__":
    main()
