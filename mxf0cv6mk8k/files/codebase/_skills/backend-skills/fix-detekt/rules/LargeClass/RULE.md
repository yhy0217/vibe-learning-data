# LargeClass Violation Fix Guide

## Rule Definition

**Rule:** `complexity.LargeClass`
**Configuration:** `detekt.yaml`

## Why This Matters

Large classes often indicate:

- Multiple responsibilities (SRP violation)
- High coupling and low cohesion
- Difficulty in testing and maintaining
- Poor encapsulation

## Quick Navigation

**Is this a test class?** (file name ends with `Test.kt`)

- ✅ **YES** → Use [Tests.md](Tests.md) for complete test class guidance
- ❌ **NO** → Use [Production.md](Production.md) for production class guidance

---

## Overview

### Test Classes (Most Common)

Test classes are the **most common** source of LargeClass violations. The typical approach is to:

1. Create a backup of the test file
2. Group tests by functionality (feature, user type, or API endpoint)
3. Split into multiple focused test files
4. **Validate the split** using the validation script (MANDATORY)
5. Run all tests to verify
6. Delete the original file

**See [Tests.md](Tests.md) for the complete 10-step workflow.**

### Production Classes

For services, APIs, repositories, and other non-test classes:

1. Analyze the class to identify responsibilities
2. Choose a split strategy (extract collaborators, helpers, state machines, etc.)
3. Create new class files with extracted logic
4. Update the original class to delegate
5. Update tests as needed
6. Verify with detekt and tests

**See [Production.md](Production.md) for the complete systematic approach.**

## Quick Reference

### For Test Classes

**Key commands:**

```bash
# 1. Create backup
cp path/to/TestClass.kt path/to/TestClass.kt.backup

# 2. After splitting, validate (MANDATORY)
python3 .claude/skills/fix-detekt/rules/LargeClass/scripts/validate_test_split.py \
    path/to/TestClass.kt.backup \
    path/to/NewTest1.kt \
    path/to/NewTest2.kt

# 3. Run tests
bazel test //project:test_target --test_filter='NewTest1|NewTest2'   # find the exact target via `bazel query //project/...`

# 4. Delete original (after tests pass)
git rm path/to/TestClass.kt
```

**Remember:** The validation script is MANDATORY for test splits to ensure no tests are lost.

### For Production Classes

**Key commands:**

```bash
# 1. Create new class file
touch path/to/ExtractedService.kt

# 2. Move logic and update original class to delegate

# 3. Run detekt to verify
bazel build //project/...   # builds everything under the tree, including Detekt lint targets (there is no separate ":detekt" target)

# 4. Run tests
bazel test //project:test_target --test_filter='AffectedTest'   # find the exact target via `bazel query //project/...`
```

## When to Use Baseline Instead

Sometimes splitting a class is not feasible in current scope:

**Valid reasons to baseline:**

- Splitting requires architectural changes beyond current effort
- Requestor decides to use dedicated refactoring ticket

**How to baseline:**

```bash
# Regenerate the LargeClass entries, check `git diff` adds only the intended one,
# then confirm Detekt is clean:
scripts/detekt/regenerate_baselines.py --scope //project/... --rule LargeClass --bazel-arg=--config=remote_cache
git diff project/src/main/kotlin/detekt-baseline.xml
bazel build //project/... --config=remote_cache

# Create a follow-up ticket; the justification goes there (baseline entries can't hold one)
# Document: FD-XXXXX - Refactor LargeClass: ClassName
```

**Invalid reasons:**

- "Too hard"
- "Don't have time"
- "Not my problem"

## Remember

- **For test classes:** Always use the validation script - it's mandatory
- **For production classes:** Focus on single responsibility principle
- Use `/kotlin-review` skill to review changes
- Keep classes under 1000 lines
- Small, focused classes are easier to understand and maintain
