#!/usr/bin/env python3
"""
Extract specific tests from a Kotlin test file into a new test file.

Usage:
    ./extract_tests.py OriginalTest.kt NewTestFile.kt test_name1 test_name2 ...

This script:
1. Copies the package declaration and imports
2. Copies all @Inject properties and class-level fields
3. Copies all @Before/@BeforeEach/@BeforeAll setup methods
4. Copies the specified test methods with their annotations
5. Copies helper methods (private/internal methods used by tests) AFTER test methods
6. Creates a properly formatted test class

Example:
    ./extract_tests.py BrandDashboardApiTest.kt BrandDashboardSalesTest.kt "total sales" "average order value"
"""

import re
import sys
from pathlib import Path
from typing import List, Set, Tuple

# Import shared utilities
from kotlin_test_utils import (
    extract_class_annotations,
    extract_method_with_braces,
    extract_package_and_imports,
    find_class_bounds,
    find_class_declaration,
)


def extract_class_properties(
    lines: List[str], class_start: int, class_end: int
) -> List[str]:
    """Extract ALL class-level properties including @get:Rule, @Inject, and lateinit properties."""
    properties = []
    i = class_start + 1
    in_property_block = False
    current_property = []

    while i < class_end:
        line = lines[i]
        stripped = line.strip()

        # Check if this is an annotation that starts a property block
        if (
            "@Inject" in stripped
            or "@field:Inject" in stripped
            or "@get:Rule" in stripped
            or "@Rule" in stripped
        ):
            in_property_block = True
            current_property = [line]
        elif in_property_block:
            current_property.append(line)
            # Property ends when we hit the declaration line
            if "lateinit var" in stripped or "val " in stripped or "var " in stripped:
                properties.extend(current_property)
                properties.append("\n")
                current_property = []
                in_property_block = False
            # Handle multi-line builder patterns like FaireBackendTestRule.Builder()
            elif stripped.endswith(")") and not stripped.endswith("()"):
                # Continue collecting lines for builder pattern
                pass
        elif stripped.startswith("lateinit var") or (
            stripped.startswith("private ")
            and ("val " in stripped or "var " in stripped)
        ):
            # Non-annotated property
            properties.append(line)
            properties.append("\n")
        elif stripped.startswith("val ") and "=" in stripped:
            # Class-level val property (like val rule = ...)
            # Need to extract the entire property including builder chains
            current_property = [line]
            i += 1
            # Continue until we find the end of the builder chain
            paren_count = line.count("(") - line.count(")")
            while i < class_end and paren_count > 0:
                current_property.append(lines[i])
                paren_count += lines[i].count("(") - lines[i].count(")")
                i += 1
            properties.extend(current_property)
            properties.append("\n")
            continue
        elif (
            stripped.startswith("@Test")
            or stripped.startswith("@Before")
            or stripped.startswith("fun ")
            and not stripped.startswith("private fun")
        ):
            # Stop when we hit test methods or setup methods
            break

        i += 1

    return properties


def extract_setup_methods(
    lines: List[str], class_start: int, class_end: int
) -> List[str]:
    """Extract @Before/@BeforeEach/@BeforeAll setup methods."""
    setup_methods = []
    i = class_start + 1

    while i < class_end:
        line = lines[i]
        stripped = line.strip()

        # Check for setup annotations
        if (
            "@Before" in stripped
            or "@BeforeEach" in stripped
            or "@BeforeAll" in stripped
            or "@AfterEach" in stripped
            or "@After" in stripped
        ):
            # Extract the entire method using shared utility
            try:
                start_idx, end_idx = extract_method_with_braces(lines, i, class_end)
                setup_methods.extend(lines[start_idx : end_idx + 1])
                setup_methods.append("\n")
                i = end_idx + 1
                continue
            except ValueError:
                # If extraction fails, skip this line
                pass

        i += 1

    return setup_methods


def find_test_method(
    lines: List[str], test_name: str, class_start: int, class_end: int
) -> Tuple[int, int]:
    """Find the start and end indices of a test method by name."""
    # Clean up test name (remove backticks if present)
    clean_name = test_name.strip("`")

    i = class_start + 1
    while i < class_end:
        line = lines[i]

        # Look for function declaration with the test name
        if f"fun `{clean_name}`" in line or f"fun {clean_name}(" in line:
            # Found the test, now find its start (including annotations)
            start_idx = i
            # Go back to find annotations
            j = i - 1
            while j >= class_start:
                prev_line = lines[j].strip()
                if (
                    prev_line.startswith("@")
                    or not prev_line
                    or prev_line.startswith("//")
                ):
                    start_idx = j
                    j -= 1
                else:
                    break

            # Find the end of the method using shared utility
            _, end_idx = extract_method_with_braces(lines, i, class_end)
            return start_idx, end_idx

        i += 1

    raise ValueError(f"Could not find test method: {test_name}")


def extract_test_method(
    lines: List[str], test_name: str, class_start: int, class_end: int
) -> List[str]:
    """Extract a complete test method including its annotations."""
    start_idx, end_idx = find_test_method(lines, test_name, class_start, class_end)
    return lines[start_idx : end_idx + 1]


def find_helper_methods_used(
    test_lines: List[str],
    lines: List[str],
    class_start: int,
    class_end: int,
    transitive: bool = True,
    visited: Set[str] = None,
) -> Set[str]:
    """Find helper method names used in the test code.

    Args:
        test_lines: Lines of code to scan for method calls
        lines: Full file lines
        class_start: Start of class definition
        class_end: End of class definition
        transitive: If True, recursively find helpers used by other helpers
        visited: Set of already visited method names to avoid infinite recursion
    """
    if visited is None:
        visited = set()

    helper_names = set()
    test_code = "".join(test_lines)

    # Find all private/internal function calls in the test code
    # Look for method calls like: methodName(...) or this.methodName(...)
    function_calls = re.findall(r"\b(\w+)\s*\(", test_code)

    # Now check if these are helper methods defined in the class
    for i in range(class_start + 1, class_end):
        line = lines[i].strip()
        if line.startswith("private fun ") or line.startswith("internal fun "):
            match = re.search(r"fun\s+[\w\.]*?(\w+)\s*\(", line)
            if match:
                method_name = match.group(1)
                if method_name in function_calls and method_name not in visited:
                    helper_names.add(method_name)
                    visited.add(method_name)

                    # Recursively find helpers used by this helper
                    if transitive:
                        helper_code = extract_helper_method(
                            lines, method_name, class_start, class_end
                        )
                        if helper_code:
                            transitive_helpers = find_helper_methods_used(
                                helper_code,
                                lines,
                                class_start,
                                class_end,
                                transitive=True,
                                visited=visited,
                            )
                            helper_names.update(transitive_helpers)

    return helper_names


def extract_helper_method(
    lines: List[str], method_name: str, class_start: int, class_end: int
) -> List[str]:
    """Extract a complete helper method."""
    i = class_start + 1
    while i < class_end:
        line = lines[i]
        if f"fun {method_name}(" in line:
            # Found the method, extract it
            method_lines = [line]
            i += 1
            brace_count = 0
            started = False

            if "{" in line:
                brace_count += line.count("{")
                started = True

            while i < class_end:
                method_lines.append(lines[i])
                line_content = lines[i]

                if "{" in line_content:
                    brace_count += line_content.count("{")
                    started = True
                if "}" in line_content:
                    brace_count -= line_content.count("}")

                if started and brace_count == 0:
                    return method_lines
                i += 1

        i += 1

    return []


def extract_file_level_helpers(lines: List[str], class_end: int) -> List[str]:
    """Extract ONLY private file-level extension functions and helper classes.

    Internal items are already shared across the package and should remain
    in the original file.
    """
    file_level_helpers = []

    # Start after the closing brace of the main class
    i = class_end + 1

    while i < len(lines):
        line = lines[i]
        stripped = line.strip()

        # Only extract PRIVATE file-level functions or classes
        # Internal items can stay in the original file
        if (
            stripped.startswith("private fun ")
            or stripped.startswith("private class ")
            or stripped.startswith("private data class ")
        ):

            # Extract the entire function/class
            helper_lines = [line]
            i += 1
            brace_count = 0
            started = False

            if "{" in line:
                brace_count += line.count("{")
                started = True

            while i < len(lines):
                helper_lines.append(lines[i])
                line_content = lines[i]

                if "{" in line_content:
                    brace_count += line_content.count("{")
                    started = True
                if "}" in line_content:
                    brace_count -= line_content.count("}")

                if started and brace_count == 0:
                    file_level_helpers.extend(helper_lines)
                    file_level_helpers.append("\n")
                    break
                i += 1

        i += 1

    return file_level_helpers


def create_new_test_file(
    original_file: Path, new_file: Path, test_names: List[str]
) -> None:
    """Create a new test file with extracted tests."""

    # Read the original file
    with open(original_file, "r") as f:
        lines = f.readlines()

    # Find the class declaration
    class_line_idx, original_class_name = find_class_declaration(lines)

    # Find the class boundaries
    class_start = class_line_idx
    class_end = find_class_bounds(lines, class_start)

    # Extract components
    package_and_imports = extract_package_and_imports(lines)
    class_annotations = extract_class_annotations(lines, class_line_idx)
    class_properties = extract_class_properties(lines, class_start, class_end)
    setup_methods = extract_setup_methods(lines, class_start, class_end)
    file_level_helpers = extract_file_level_helpers(lines, class_end)

    # Extract test methods
    test_methods = []
    all_helper_names = set()

    # First, find helpers used by setup methods
    helpers_in_setup = find_helper_methods_used(
        setup_methods, lines, class_start, class_end
    )
    all_helper_names.update(helpers_in_setup)

    for test_name in test_names:
        try:
            test_code = extract_test_method(lines, test_name, class_start, class_end)
            test_methods.append(test_code)
            # Find helper methods used by this test
            helpers = find_helper_methods_used(test_code, lines, class_start, class_end)
            all_helper_names.update(helpers)
        except ValueError as e:
            print(f"Warning: {e}", file=sys.stderr)

    # Extract helper methods
    helper_methods = []
    for helper_name in sorted(all_helper_names):
        helper_code = extract_helper_method(lines, helper_name, class_start, class_end)
        if helper_code:
            helper_methods.append(helper_code)
            helper_methods.append(["\n"])

    # Generate new class name from file name
    new_class_name = new_file.stem

    # Write the new file
    with open(new_file, "w") as f:
        # Package and imports
        for line in package_and_imports:
            f.write(line)

        f.write("\n")

        # Class annotations
        for line in class_annotations:
            f.write(line)

        # Class declaration
        f.write(f"internal class {new_class_name} {{\n")
        f.write("\n")

        # Class properties (includes @get:Rule, @Inject, lateinit var, etc.)
        for line in class_properties:
            f.write(line)

        # Setup methods
        for line in setup_methods:
            f.write(line)

        # Test methods
        for i, test_lines in enumerate(test_methods):
            if i > 0:
                f.write("\n")
            for line in test_lines:
                f.write(line)
            f.write("\n")

        # Helper methods (placed after test methods per Faire's code organization standards)
        for helper_lines in helper_methods:
            for line in helper_lines:
                f.write(line)

        # Close class
        f.write("}\n")

        # File-level helpers (extension functions, helper classes)
        # Convert private to internal so they can be shared across test files
        if file_level_helpers:
            f.write("\n")
            for line in file_level_helpers:
                # Replace 'private fun' with 'internal fun'
                # Replace 'private class' with 'internal class'
                # Replace 'private data class' with 'internal data class'
                modified_line = line.replace("private fun ", "internal fun ")
                modified_line = modified_line.replace(
                    "private data class ", "internal data class "
                )
                modified_line = modified_line.replace(
                    "private class ", "internal class "
                )
                f.write(modified_line)

    print(f"✓ Created {new_file} with {len(test_methods)} tests")
    if all_helper_names:
        print(
            f"  Copied {len(all_helper_names)} helper methods: {', '.join(sorted(all_helper_names))}"
        )


def main():
    if len(sys.argv) < 4:
        print(
            "Usage: ./extract_tests.py OriginalTest.kt NewTestFile.kt test_name1 test_name2 ...",
            file=sys.stderr,
        )
        sys.exit(1)

    original_file = Path(sys.argv[1])
    new_file = Path(sys.argv[2])
    test_names = sys.argv[3:]

    if not original_file.exists():
        print(f"Error: {original_file} does not exist", file=sys.stderr)
        sys.exit(1)

    if new_file.exists():
        print(f"Error: {new_file} already exists", file=sys.stderr)
        sys.exit(1)

    create_new_test_file(original_file, new_file, test_names)


if __name__ == "__main__":
    main()
