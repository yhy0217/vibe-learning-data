#!/usr/bin/env python3
"""
Common utilities for working with Kotlin test files.

This module provides shared utility functions for parsing Kotlin test files
and extracting structural elements like class declarations, imports, and test methods.

## Purpose and Design Philosophy

This module contains **general-purpose parsing utilities** that are reusable across
multiple scripts. Functions here should be:
- Generic enough to be useful in multiple contexts
- Well-tested and robust
- Free of script-specific business logic

## What Belongs Here vs. In Individual Scripts

**Belongs in kotlin_test_utils.py:**
- Finding class declarations and boundaries
- Extracting package statements and imports
- Extracting class-level annotations
- Generic test method extraction (TestMethodExtractor)
- Shared helper functions for brace counting and method extraction

**Belongs in individual scripts (e.g., extract_tests.py):**
- Script-specific extraction logic (e.g., extract_class_properties with @Inject handling)
- Business logic for combining extracted elements
- Script-specific command-line parsing and output formatting
- Specialized filters or transformations unique to that script

## Usage Across Scripts

- **analyze_test_groups.py**: Uses TestMethodExtractor to count and list tests
- **extract_tests.py**: Uses find_class_bounds, find_class_declaration,
  extract_package_and_imports, and extract_class_annotations for general parsing,
  plus its own specialized functions for property and setup method extraction
- **validate_test_split.py**: Uses TestMethodExtractor to compare test content
- **remove_unused_properties.py**: Uses general parsing utilities
"""


import re
from dataclasses import dataclass
from pathlib import Path
from typing import List, Optional, Tuple


@dataclass
class TestMethod:
    """Represents a single test method with its content."""

    name: str
    content: str
    file_path: str
    line_number: int  # Line where @Test annotation appears


class TestMethodExtractor:
    """
    Robust extractor for @Test methods from Kotlin test files.

    Handles:
    - Multiple annotations (@Test, @RunJobs, @Disabled, etc.)
    - Backtick-quoted test names
    - Complex nested braces
    - Full test content extraction
    """

    TEST_ANNOTATION_PATTERN = re.compile(r"^\s*@Test\b", re.MULTILINE)
    FUNCTION_NAME_PATTERN = re.compile(r"fun\s+`([^`]+)`|fun\s+([a-zA-Z0-9_]+)")

    def extract_tests(self, file_path: Path) -> List[TestMethod]:
        """Extract all @Test methods from a file, including all preceding annotations."""
        if not file_path.exists():
            raise FileNotFoundError(f"File not found: {file_path}")

        content = file_path.read_text()
        tests = []
        lines = content.split("\n")

        i = 0
        while i < len(lines):
            line = lines[i]

            # Look for @Test annotation
            if self.TEST_ANNOTATION_PATTERN.search(line):
                test_annotation_line = i + 1  # Store for 1-based line number

                # Backtrack to capture all preceding annotations
                # (e.g., @RunJobs, @Disabled, etc.)
                annotation_start = i
                j = i - 1

                # Go backwards to find all consecutive annotations
                while j >= 0:
                    prev_line = lines[j].strip()
                    # Check if previous line is an annotation
                    if prev_line.startswith("@") and not prev_line.startswith("//"):
                        annotation_start = j
                        j -= 1
                    # Skip blank lines and comments between annotations
                    elif prev_line == "" or prev_line.startswith("//"):
                        j -= 1
                    else:
                        # Not an annotation, stop backtracking
                        break

                # Start from first annotation
                test_content = []
                for k in range(annotation_start, i + 1):
                    test_content.append(lines[k])

                i += 1

                # Extract test method
                test_name = None
                brace_count = 0
                in_function = False

                while i < len(lines):
                    current_line = lines[i]
                    test_content.append(current_line)

                    # Extract test name from function declaration
                    if not test_name and not in_function:
                        match = self.FUNCTION_NAME_PATTERN.search(current_line)
                        if match:
                            # Handle backtick names or regular names
                            test_name = match.group(1) or match.group(2)
                            in_function = True

                    # Count braces to find end of method
                    if in_function:
                        brace_count += current_line.count("{") - current_line.count("}")

                        # When braces balance, we've reached the end
                        if brace_count == 0 and "{" in "".join(test_content):
                            break

                    i += 1

                if test_name:
                    test = TestMethod(
                        name=test_name,
                        content="\n".join(test_content),
                        file_path=str(file_path),
                        line_number=test_annotation_line,
                    )
                    tests.append(test)
            else:
                i += 1

        return tests


def extract_test_methods(file_path: Path) -> List[Tuple[int, str]]:
    """
    Extract all @Test methods from a Kotlin test file.

    Returns a list of tuples: (line_number, test_name)
    Handles tests with multiple annotations like @Test and @RunJobs.

    This is a lightweight wrapper around TestMethodExtractor for simple use cases.
    """
    extractor = TestMethodExtractor()
    tests = extractor.extract_tests(file_path)
    return [(test.line_number, test.name) for test in tests]


def find_class_declaration(lines: List[str]) -> Tuple[int, str]:
    """
    Find the class declaration line and extract the class name.

    Returns: (line_index, class_name)
    Raises ValueError if no class declaration is found.
    """
    for i, line in enumerate(lines):
        if re.search(r"\bclass\s+\w+", line):
            match = re.search(r"class\s+(\w+)", line)
            if match:
                return i, match.group(1)
    raise ValueError("Could not find class declaration")


def extract_package_and_imports(lines: List[str]) -> List[str]:
    """
    Extract package declaration and all imports from a Kotlin file.

    Returns a list of lines containing package and import statements.
    """
    result = []
    for line in lines:
        stripped = line.strip()
        if (
            stripped.startswith("package ")
            or stripped.startswith("import ")
            or stripped.startswith("@file:")
        ):
            result.append(line)
        elif (
            stripped and not stripped.startswith("//") and not stripped.startswith("/*")
        ):
            # Stop when we hit non-import code
            if (
                not stripped.startswith("package")
                and not stripped.startswith("import")
                and not stripped.startswith("@file:")
            ):
                break
    return result


def extract_class_annotations(lines: List[str], class_line_idx: int) -> List[str]:
    """
    Extract annotations that appear before the class declaration.

    For example: @TagProductArea, @MiskTest, etc.
    Returns a list of lines containing annotations.
    """
    annotations = []
    i = class_line_idx - 1
    while i >= 0:
        line = lines[i].strip()
        if line.startswith("@"):
            annotations.insert(0, lines[i])
            i -= 1
        elif not line or line.startswith("//") or line.startswith("/*"):
            i -= 1
        else:
            break
    return annotations


def find_class_bounds(lines: List[str], class_start_idx: int) -> int:
    """
    Find the closing brace of a class declaration.

    Args:
        lines: List of lines from the file
        class_start_idx: Index of the line containing 'class'

    Returns: Index of the line containing the closing brace
    """
    brace_count = 0
    started = False

    for i in range(class_start_idx, len(lines)):
        line = lines[i]

        # Count opening and closing braces
        for char in line:
            if char == "{":
                brace_count += 1
                started = True
            elif char == "}":
                brace_count -= 1
                if started and brace_count == 0:
                    return i

    raise ValueError("Could not find class closing brace")


def extract_function_signature(line: str) -> Optional[str]:
    """
    Extract the function name from a Kotlin function declaration.

    Handles both regular function names and backtick-quoted names.
    Returns None if no function declaration is found.
    """
    # Try backtick-quoted name first
    match = re.search(r"fun `([^`]+)`", line)
    if match:
        return match.group(1)

    # Try regular function name
    match = re.search(r"fun\s+([a-zA-Z0-9_]+)", line)
    if match:
        return match.group(1)

    return None


def count_test_annotations(file_path: Path) -> int:
    """
    Count the number of @Test annotations in a file.

    This includes all @Test annotations, even those with additional
    annotations like @RunJobs.
    """
    extractor = TestMethodExtractor()
    tests = extractor.extract_tests(file_path)
    return len(tests)


def extract_method_with_braces(
    lines: List[str], start_idx: int, class_end: int
) -> Tuple[int, int]:
    """
    Extract a complete method by counting braces from a starting point.

    This is a shared utility for finding method boundaries when the method
    starts with annotations or the function declaration line.

    Args:
        lines: List of lines from the file
        start_idx: Index where the method starts (e.g., first annotation line)
        class_end: Index of the class closing brace

    Returns:
        Tuple of (start_idx, end_idx) where end_idx points to the closing brace line

    Example:
        ```kotlin
        @Test  # <- start_idx points here
        @RunJobs
        fun testSomething() {
            // method body
        }  # <- end_idx points here
        ```
    """
    brace_count = 0
    started = False

    i = start_idx
    while i < class_end:
        line_content = lines[i]

        if "{" in line_content:
            brace_count += line_content.count("{")
            started = True
        if "}" in line_content:
            brace_count -= line_content.count("}")

        if started and brace_count == 0:
            return start_idx, i

        i += 1

    raise ValueError(f"Could not find method end starting from line {start_idx}")


def get_file_line_count(file_path: Path) -> int:
    """Count the total number of lines in a file."""
    with open(file_path, "r", encoding="utf-8") as f:
        return sum(1 for _ in f)
