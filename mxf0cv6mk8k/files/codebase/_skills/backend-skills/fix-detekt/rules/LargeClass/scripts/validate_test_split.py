#!/usr/bin/env python3
"""
Validate that a large test class was correctly split into smaller test classes.
Ensures all @Test methods from original are present in new classes with identical content.
"""

import argparse
import sys
from pathlib import Path
from typing import Dict, List

# Import shared utilities
from kotlin_test_utils import TestMethod, TestMethodExtractor


# ANSI color codes
class Colors:
    RED = "\033[0;31m"
    GREEN = "\033[0;32m"
    YELLOW = "\033[1;33m"
    NC = "\033[0m"  # No Color


class ContentNormalizer:
    """Normalizes test content for comparison."""

    @staticmethod
    def normalize(content: str) -> str:
        """
        Normalize whitespace while preserving structure.
        Makes whitespace differences insignificant for comparison.
        """
        lines = content.split("\n")
        normalized = []

        for line in lines:
            # Remove leading/trailing whitespace
            trimmed = line.strip()
            # Normalize internal whitespace
            normalized_line = " ".join(trimmed.split())
            if normalized_line:  # Skip empty lines
                normalized.append(normalized_line)

        return "\n".join(normalized)


class TestSplitValidator:
    """Validates that test split was done correctly."""

    def __init__(self, original_file: Path, new_files: List[Path]):
        self.original_file = original_file
        self.new_files = new_files
        self.extractor = TestMethodExtractor()  # Use shared extractor
        self.normalizer = ContentNormalizer()

    def validate(self) -> bool:
        """
        Validate that all tests from original are present in new files.

        Returns: True if validation passes, False otherwise
        """
        print("Analyzing test methods...")
        print()

        # Extract tests from original file
        print(f"Extracting tests from original file: {self.original_file.name}")
        original_tests = self._extract_and_index(self.original_file)
        print(f"Found {len(original_tests)} test methods in original file")
        print()

        # Extract tests from new files
        print("Extracting tests from new files:")
        new_tests: Dict[str, TestMethod] = {}
        for new_file in self.new_files:
            print(f"  - {new_file.name}")
            file_tests = self._extract_and_index(new_file)
            new_tests.update(file_tests)
        print(f"Found {len(new_tests)} test methods in new files")
        print()

        # Check counts match
        if len(original_tests) != len(new_tests):
            print(
                f"{Colors.RED}✗ Test count mismatch{Colors.NC}: "
                f"Original has {len(original_tests)}, new files have {len(new_tests)}"
            )
            print()

        print("Test counts match! Comparing test content...")
        print()

        # Compare content
        results = self._compare_tests(original_tests, new_tests)

        # Print results
        self._print_results(results, original_tests, new_tests)

        return results["success"]

    def _extract_and_index(self, file_path: Path) -> Dict[str, TestMethod]:
        """Extract tests and index them by name."""
        tests = self.extractor.extract_tests(file_path)
        return {test.name: test for test in tests}

    def _compare_tests(
        self, original: Dict[str, TestMethod], new: Dict[str, TestMethod]
    ) -> Dict:
        """
        Compare original and new test collections.

        Returns a dict with comparison results.
        """
        matched = []
        modified = []
        missing = []

        for test_name, original_test in original.items():
            if test_name not in new:
                missing.append(test_name)
                continue

            new_test = new[test_name]

            # Normalize content for comparison
            orig_normalized = self.normalizer.normalize(original_test.content)
            new_normalized = self.normalizer.normalize(new_test.content)

            if orig_normalized == new_normalized:
                matched.append(test_name)
            else:
                modified.append((test_name, original_test, new_test))

        # Check for tests that exist in new but not in original
        extra = [name for name in new.keys() if name not in original]

        success = len(missing) == 0 and len(modified) == 0 and len(extra) == 0

        return {
            "success": success,
            "matched": matched,
            "modified": modified,
            "missing": missing,
            "extra": extra,
        }

    def _print_results(
        self,
        results: Dict,
        original: Dict[str, TestMethod],
        new: Dict[str, TestMethod],
    ):
        """Print validation results."""
        print("=" * 48)
        print("VALIDATION RESULTS")
        print("=" * 48)
        print()

        # Print matched tests
        if results["matched"]:
            print(
                f"{Colors.GREEN}✓ Successfully matched: {len(results['matched'])} tests{Colors.NC}"
            )
            print()

        # Print missing tests
        if results["missing"]:
            print(f"{Colors.RED}✗ Missing tests: {len(results['missing'])}{Colors.NC}")
            for test_name in results["missing"]:
                print(f"  - {test_name}")
            print()

        # Print extra tests
        if results["extra"]:
            print(
                f"{Colors.YELLOW}⚠ Extra tests (not in original): {len(results['extra'])}{Colors.NC}"
            )
            for test_name in results["extra"]:
                print(f"  - {test_name}")
            print()

        # Print modified tests
        if results["modified"]:
            print(
                f"{Colors.YELLOW}⚠ Modified tests: {len(results['modified'])}{Colors.NC}"
            )
            for test_name, orig_test, new_test in results["modified"]:
                print(f"  - {test_name}")
                print(f"    Original: {orig_test.file_path}")
                print(f"    New:      {new_test.file_path}")
            print()

        # Final verdict
        print("=" * 48)
        if results["success"]:
            print(f"{Colors.GREEN}✓ VALIDATION PASSED{Colors.NC}")
            print()
            print("All test methods from the original file are present")
            print("in the new files with identical content.")
        else:
            print(f"{Colors.RED}✗ VALIDATION FAILED{Colors.NC}")
            print()
            if results["missing"]:
                print("Action required:")
                print("1. Find the missing tests in the original backup file")
                print("2. Copy them to the appropriate new test file")
                print("3. Re-run validation")
                print()
            if results["modified"]:
                print("Action required:")
                print("1. Compare the modified tests to ensure changes are intentional")
                print("2. If unintentional, restore the original content")
                print("3. Re-run validation")
                print()
            if results["extra"]:
                print("Warning:")
                print("Extra tests found that weren't in the original.")
                print("Verify these are intentional additions.")

        print("=" * 48)


def main():
    parser = argparse.ArgumentParser(
        description="Validate that a test class was correctly split into multiple files"
    )
    parser.add_argument(
        "original_file", type=Path, help="Original test file (usually .backup)"
    )
    parser.add_argument(
        "new_files",
        type=Path,
        nargs="+",
        help="New test files created from the split",
    )

    args = parser.parse_args()

    # Validate files exist
    if not args.original_file.exists():
        print(f"Error: Original file not found: {args.original_file}", file=sys.stderr)
        sys.exit(1)

    for new_file in args.new_files:
        if not new_file.exists():
            print(f"Error: New file not found: {new_file}", file=sys.stderr)
            sys.exit(1)

    # Run validation
    validator = TestSplitValidator(args.original_file, args.new_files)
    success = validator.validate()

    sys.exit(0 if success else 1)


if __name__ == "__main__":
    main()
