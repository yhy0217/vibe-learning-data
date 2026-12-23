# Test migration patterns

When migrating a list of test classes to install a project-specific test
module via `.addOverrideModules(...)`, hand-editing each file is tedious
and error-prone. This script handles the five rule shapes you'll see in
practice. Drop the list of file paths in `FILES`, set `MODULE_NAME` and
`MODULE_IMPORT`, and run.

## The five rule shapes

1. **No existing `.addOverrideModules()`**. Insert one before `.build()`
   in the `FaireBackendTestRule.Builder()` chain.
2. **`.addOverrideModules(Foo)`** on a single line. Append:
   `(Foo, TestX)`.
3. **`.addOverrideModules(Foo, Bar)`** on a single line. Append:
   `(Foo, Bar, TestX)`.
4. **`.addOverrideModules(\n    Foo,\n    Bar,\n)`** with each arg on its
   own line. Insert `TestX,` before the closing paren, matching the
   existing indent.
5. **`FaireBackendTestRule()`** (no Builder). Rewrite to a Builder chain:
   `FaireBackendTestRule.Builder().addOverrideModules(TestX).build()`.

## Script

```python
#!/usr/bin/env python3
"""Bulk-add .addOverrideModules(MODULE_NAME) to test rules + the matching
import. Works on Faire-style integration test files that use
FaireBackendTestRule (Builder or bare). Skips files already covered."""
import re
from pathlib import Path

MODULE_NAME = "TestIdvModule"
MODULE_IMPORT = "import com.faire.idv.TestIdvModule"
MODULE_PACKAGE = "com.faire.idv"  # files already in this package skip the import

FILES = [
    # paste the list of test .kt files here, one per line
]


def parse_args(text, open_idx):
    """Walk from '(' at open_idx to its matching ')'. Returns the close idx."""
    depth = 0
    i = open_idx
    while i < len(text):
        if text[i] == '(': depth += 1
        elif text[i] == ')':
            depth -= 1
            if depth == 0:
                return i
        i += 1
    raise ValueError("unbalanced parens")


def find_addOverrideModules(text):
    m = re.search(r"\.addOverrideModules\(", text)
    if not m:
        return None
    return m.start(), parse_args(text, m.end() - 1)


def insert(text):
    call = find_addOverrideModules(text)
    if call is None:
        start = text.find("FaireBackendTestRule.Builder()")
        if start == -1:
            # Case 5: bare FaireBackendTestRule() — convert to Builder.
            bare = re.search(r"FaireBackendTestRule\(\)(?!\s*\.)", text)
            if bare is None:
                return text, "ERROR:no-builder"
            return (
                text[:bare.start()]
                + "FaireBackendTestRule.Builder()\n"
                + f"        .addOverrideModules({MODULE_NAME})\n"
                + "        .build()"
                + text[bare.end():],
                "case5:bare-rule",
            )
        # Case 1: no existing .addOverrideModules — insert before .build()
        i = start + len("FaireBackendTestRule.Builder()")
        depth = 0
        while i < len(text):
            c = text[i]
            if c == '(': depth += 1
            elif c == ')': depth -= 1
            if depth == 0 and text[i:i + len(".build()")] == ".build()":
                line_start = text.rfind("\n", 0, i) + 1
                # Two sub-shapes:
                #  (a) .build() at column 0 of its own line → previous chain
                #      spans multiple lines. Insert `.addOverrideModules(...)`
                #      with a newline + indent so the chain stays multi-line.
                #  (b) .build() on the same line as .Builder() → keep it
                #      inline; just splice the call before `.build()`.
                if text[line_start:i].strip() == "":
                    indent = text[line_start:i]  # leading whitespace
                    insertion = f".addOverrideModules({MODULE_NAME})\n{indent}"
                else:
                    insertion = f".addOverrideModules({MODULE_NAME})"
                return (
                    text[:i] + insertion + text[i:],
                    "case1:no-existing",
                )
            i += 1
        return text, "ERROR:no-build"

    start, close = call
    body = text[start:close + 1]
    args = body[len(".addOverrideModules("):-1]
    if MODULE_NAME in args:
        return text, "noop:already-has"

    if "\n" not in args:
        stripped = args.strip()
        if not stripped:
            new = f".addOverrideModules({MODULE_NAME})"
        else:
            # Case 2 + 3: append.
            new = f".addOverrideModules({stripped}, {MODULE_NAME})"
        return text[:start] + new + text[close + 1:], "case2/3:single-line"

    # Case 4: multi-line — insert before the closing paren, matching indent.
    closing_line_start = text.rfind("\n", 0, close) + 1
    closing_indent = text[closing_line_start:close]
    first_arg_line_start = text.find("\n", start) + 1
    m = re.match(r"[ \t]*", text[first_arg_line_start:])
    arg_indent = m.group(0) if m else "        "
    insertion = f"{arg_indent}{MODULE_NAME},\n{closing_indent}"
    return text[:closing_line_start] + insertion + text[closing_line_start:], "case4:multi-line"


def add_import(text, package):
    if package == MODULE_PACKAGE or MODULE_IMPORT in text:
        return text
    lines = text.splitlines(keepends=True)
    last_import = max(
        (i for i, l in enumerate(lines) if l.startswith("import ")),
        default=-1,
    )
    if last_import < 0:
        return text
    lines.insert(last_import + 1, MODULE_IMPORT + "\n")
    return "".join(lines)


for path in FILES:
    p = Path(path)
    text = p.read_text()
    pkg = re.search(r"^package (\S+)", text, re.MULTILINE).group(1)
    new_text, tag = insert(text)
    if tag.startswith("ERROR") or tag.startswith("noop"):
        print(f"{tag:25}  {path}")
        continue
    new_text = add_import(new_text, pkg)
    p.write_text(new_text)
    print(f"{tag:25}  {path}")
```

## What the script can't handle

- **Tests that inherit the rule from a base class.** Look for
  `: Some...TestBase()` after the class declaration and migrate the
  base class instead. The script will skip subclasses with no rule of
  their own.
- **`MiskTest` framework.** Different test-rule mechanism — these tests
  don't go through `FaireBackendTestRule` at all and don't need this
  migration.
- **`FaireTestRule.Builder()`** (without the `Backend` prefix). Lighter
  test rule, doesn't install the monolith service module; skip.
- **`@Disabled`** test classes. Don't bother.

## After running

1. `git add -A && ./tools/hooks/pre-commit-or-push-hook.sh commit` —
   detekt's `SortDependencies` will reorder any new build-file deps; the
   formatter will normalize whitespace inside the rule.
2. `bazel build //backend/...` — see `run-bazel`. Confirms every test compiles. Catches missing
   `testFixtures(...)` deps in consumer projects (`Unresolved reference 'TestFeatureNameModule'`).
3. Push and let CI run.
