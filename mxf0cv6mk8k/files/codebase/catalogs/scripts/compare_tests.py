#!/usr/bin/python3
import argparse
import re
import typing
from pathlib import Path

KOTLIN_FUN_PATTERN = re.compile(r"\w*fun \`(.+)\`")


class Test:
    def __init__(
        self,
        original_file: Path,
        name: str,
        existing_file: typing.Optional[Path] = None,
    ):
        self.original_file = original_file
        self.name = name
        self.existing_file = existing_file

    def headers() -> list[str]:
        return ["File Name", "Test", "Existing File Name", "Path", "Existing Path"]

    def as_row(self) -> list[str]:
        return [
            self.original_file.name,
            self.name,
            str(self.original_file),
            self.existing_file.name if self.existing_file is not None else "",
            str(self.existing_file) if self.existing_file is not None else "",
        ]

    def __str__(self) -> str:
        return f"Test({self.original_file} -> `{self.name}`)"

    def __repr__(self) -> str:
        return f"Test({self.original_file.name}@`{self.name}`)"

    def __hash__(self) -> int:
        return hash((self.original_file, self.name))

    def __eq__(self, __o: object) -> bool:
        return self.original_file == __o.original_file and self.name == __o.name

    def __lt__(self, __o: object) -> int:
        return (self.original_file.name, self.name) < (__o.original_file.name, __o.name)


def run_compare(
    output_file: __file__, expected: list[str], actual: list[str], prefixes: list[str]
):

    # print(f'output={output_file}, expected={expected}, actual={actual}, prefix={prefixes}')

    all_expected_files = list(
        {
            kotlin_file
            for path in [Path(p) for p in expected]
            for kotlin_file in path.glob("src/test/kotlin/**/*.kt")
        }
    )

    # print(f'{all_expected_files}')
    all_actual_files = {
        kotlin_file
        for path in [Path(p) for p in actual]
        for kotlin_file in path.glob("src/test/kotlin/**/*.kt")
    }
    # print(f'{[f.name.lower() for f in all_actual_files]}')

    all_missing_tests = set[Test]()

    for expected_file in all_expected_files:
        valid_names = {(p + expected_file.name).lower() for p in prefixes}
        valid_names.add(expected_file.name.lower())

        for test in find_missing_tests(all_actual_files, expected_file, valid_names):
            all_missing_tests.add(test)

    write_csv(output_file, all_missing_tests)


def find_missing_tests(
    search_paths: set[Path], expected_file: Path, valid_names: set[str]
) -> set[Path]:
    # print(f'valid={valid_names}')
    test_files = {f for f in search_paths if (f.name.lower() in valid_names)}
    # print(f'test_files={test_files}')

    expected_package_path = get_package_path(expected_file)
    # print(f'expected_package_path={expected_package_path}')
    test_files = {p for p in test_files if get_package_path(p) == expected_package_path}
    # print(f'found {test_files}')

    expected_tests = get_tests(expected_file)

    if len(test_files) == 0:
        return expected_tests

    # print(f'expected_tests={expected_tests}')

    missing_tests: list[Test] = expected_tests

    for test_file in test_files:
        actual_tests = get_tests(test_file)
        # print(f'actual_tests={actual_tests}')
        actual_test_names = set(map(lambda t: t.name, actual_tests))

        missing_tests = [e for e in missing_tests if (e.name not in actual_test_names)]

    # print(f'missing_tests={missing_tests}')

    actual_file = actual_tests.pop() if len(actual_tests) == 1 else None

    for test in missing_tests:
        test.existing_file = actual_file

    return missing_tests


def write_csv(output_file: __file__, missing_tests: set[Test]):
    def row(elements: list[str]) -> str:
        return ",".join([f'"{e}"' for e in elements])

    # print to output file
    output_file.write(row(Test.headers()) + "\n")

    for test in sorted(missing_tests):
        output_file.write(row(test.as_row()) + "\n")


def get_package_path(path: Path):
    kotlin_index = path.parts.index("kotlin") + 1
    result = Path("/".join(path.parts[kotlin_index:-1]))
    # print(f'path={path}, result={result}')
    return result


def get_tests(path: Path) -> set[Test]:
    tests = set[Test]()
    with path.open(encoding="UTF-8") as file:
        for line in file:
            m = KOTLIN_FUN_PATTERN.search(line.rstrip())
            if m is not None:
                tests.add(Test(path, m.group(1)))

    return tests


def main():
    parser = argparse.ArgumentParser(
        prog="compare_tests",
        description="Compare the tests in one project to another",
    )
    parser.add_argument(
        "output_file",
        type=argparse.FileType("w"),
        action="store",
        help="Output CSV location",
    )
    parser.add_argument(
        "-e",
        "--expected",
        nargs="+",
        action="store",
        type=str,
        required=True,
        help="Directories to use as base for comparison",
    )
    parser.add_argument(
        "-a",
        "--actual",
        nargs="+",
        type=str,
        action="store",
        required=True,
        help="Directories to scan for actual tests",
    )
    parser.add_argument(
        "--prefix",
        nargs="*",
        action="store",
        type=str,
        required=False,
        help="Prefixes to allow when looking for tests, (e.g. search, catalogs)",
    )
    args = parser.parse_args()

    with args.output_file as output_file:
        expected = args.expected
        actual = args.actual
        prefixes = args.prefix

        run_compare(output_file, expected, actual, prefixes)


main()
