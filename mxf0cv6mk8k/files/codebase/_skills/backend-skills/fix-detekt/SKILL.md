---
name: fix-detekt
description: Fix Detekt violations and clean up baseline files - use when detekt tasks fail or when removing detekt baselines
paths:
  - "**"
metadata:
  id: 2426f15b-07fa-47c3-908f-1a6727fbb82a
  version: 10
  product_area: CI_CD
---

# Fix Detekt Skill

## When This Skill Activates

Use this skill when:

1. Detekt Bazel targets fail during build or PR checks
2. User explicitly asks to fix detekt violations
3. User asks to clean up or remove detekt baseline files
4. Working on code quality improvements

**Note:** If there are no changes (staged or unstaged), the user likely wants you to fix detekt baseline issues.

## Understanding Detekt at Faire

### Detekt Configuration Files

Faire uses three detekt configuration files:

1. **`detekt.yaml`** - Official detekt rules from the detekt project AND Faire
   public detekt rules

   - Location: `detekt.yaml` (repo root)
   - Contains standard rules like `complexity`, `formatting`, `style`,
     `potential-bugs`
   - Also includes public Faire rules from:
     <https://github.com/faire/faire-detekt-rules>

2. **`faire.detekt.yaml`** - Custom internal Faire rules

   - Location: `faire.detekt.yaml` (repo root)
   - Rules implemented in the `detekt-rules/` project
   - Faire-specific conventions like injection patterns, entity rules, test patterns

3. **Baseline Files** - `detekt-baseline.xml`
   - One per Bazel package, next to its `BUILD.bazel` (for example `{project}/src/main/kotlin/detekt-baseline.xml`)
   - Contains suppressed violations (technical debt)
   - Should be treated as temporary, not permanent

### Detekt Rule Categories

**Simple Rules** (can often be auto-fixed):

- Formatting rules (trailing commas, spacing, imports)
- Simple style rules (unused imports, redundant visibility)
- Most rules with `autoCorrect: true`

**Complex Rules** (require manual intervention):

- `LongMethod` - Methods exceeding length threshold
- `ComplexMethod` - High cyclomatic complexity
- Custom Faire rules (entity patterns, injection rules, etc.)

## Mandatory Process

## Violation Handling Checklist

Before starting, check this list IN ORDER:

- [ ] **Step 1:** Identify the violation rule name (e.g., `LargeClass`)
- [ ] **Step 2:** Check if `rules/{RuleName}/RULE.md` exists
  - ✅ If YES: Read it and STOP following this main guide. Use the rule-specific workflow.
  - ❌ If NO: Continue with Phase 1 below.
- [ ] **Step 3:** Follow the appropriate workflow based on step 2

A rule guide ships scripts that analyze the violation for you, so when one exists, use them rather than
grep, awk, or wc.

### Phase 1: Understand the Violations

#### STEP 1a: Identify the violation type from baseline or detekt output

Check the baseline file or run detekt to identify violations:

```bash
# Check baseline for violation types
cat {project}/src/main/kotlin/detekt-baseline.xml

# Or run detekt to see current violations (non-type-resolution targets)
bazel build //project-name/...

# Type-resolution targets are tagged `manual`; build them explicitly
bazel build $(bazel query "attr(tags, 'detekt-type-resolution', kind(detekt, //project-name/...))")
```

**Before pushing, run type-resolution detekt — neither a clean `trunk`/pre-commit detekt run nor `bazel build //<module>/...` is enough.** `trunk` and the pre-commit hook run `faire-detekt-cli` on changed files _without_ type resolution (missing rules like `UnnecessaryNotNullOperator`), and `detekt_type_resolution.*` targets are tagged `manual` so `bazel build //<module>/...` skips them. Build them explicitly for changed modules — or only the authored core module(s) on wide mechanical cross-module changes, leaving the downstream sweep to CI (see `run-bazel` for monolith and `search/` aggregate targets).

#### STEP 1b: Check for rule-specific guidance

Before analyzing anything, check whether a rule guide exists:

```bash
# Check for rule guide
ls .claude/skills/fix-detekt/rules/{RuleName}/RULE.md
```

If a rule guide exists, read `rules/{RuleName}/RULE.md`, follow its Test vs Production navigation, and use
its workflow and scripts instead of the manual analysis below.

#### STEP 1c: Only if NO rule guide exists, analyze manually

If there's no dedicated rule guide, check the detekt output for:

1. Number and types of violations
2. Which rules are being violated
3. File paths and line numbers
4. Whether violations are in baseline or new

### Phase 2: Categorize Violations

Create a TodoWrite checklist based on violation types:

**For Simple Violations:**

- Run auto-fix: Detekt auto-correct is disabled in Bazel (`DETEKT_FLAG_AUTO_CORRECT = False`). Use `./trunk fmt` for formatting, then fix remaining violations by hand.
- Verify fixes didn't break anything
- Run detekt again to confirm resolution

**For Complex Violations:**

- Identify which sub-skill to use (if available)
- Or manually fix following the rule guidance
- Update baseline if needed (temporarily)

### Phase 3: Apply Fixes

#### Option A: Simple Auto-Fixable Violations

**Only use if no rule guide exists AND violation is auto-fixable.**

```bash
# Formatting auto-fix (Detekt --auto-correct is not enabled on Bazel targets)
./trunk fmt

# Verify the changes
git diff
```

**Detekt 2 `autoCorrect` + baseline warning:** `./trunk fmt` invokes `faire-detekt-cli --auto-correct --baseline <baseline.xml>`, and Detekt 2 mutates `KtFile.modifiedText` during AST traversal _before_ `--baseline` filters findings — so even **after** a violation is in `detekt-baseline.xml`, `./trunk fmt` will rewrite it whenever that file is touched. Keep `autoCorrect: false` (or use `withoutAlternatives` on `PreventBannedImports`) until unsafe baselined violations are burned down, unless opportunistic boy-scout rewrites on touched files are safe and intended. See `.agents/skills/detekt-rule-placement/SKILL.md` when adding or configuring rules or import bans.

#### Option B: Manual Fixes

**Only use if no rule guide exists AND not auto-fixable.**

1. **Understand the rule:**

   ```bash
   # Find rule definition in detekt.yaml or faire.detekt.yaml
   grep -A 10 "RuleName:" detekt.yaml faire.detekt.yaml
   ```

2. **Read the file with violations:**

   ```bash
   # Use Read tool to examine the problematic code
   ```

3. **Apply fixes following rule guidance**

4. **Verify fixes:**

   ```bash
   bazel build //project/...
   bazel build $(bazel query "attr(tags, 'detekt-type-resolution', kind(detekt, //project/...))")
   ```

### Phase 4: Baseline Management

**When to Update Baselines:**

✅ **ACCEPTABLE (temporary):**

- Fixing violation would require architectural changes beyond current scope
- Violation is in legacy code being replaced soon
- Team agrees to fix in follow-up ticket

❌ **NOT ACCEPTABLE:**

- "Too hard to fix right now"
- "It's always been this way"
- "I don't understand the rule"

<IMPORTANT>Always ASK the user to justify adding to baselines.</IMPORTANT>

**How to Update Baseline:**

A `detekt` / `detekt_type_resolution` target only _consumes_ the configured baseline
XML. It does not regenerate it. Each package has a matching `detekt_create_baseline.*` /
`detekt_create_baseline_type_resolution.*` pair (emitted by `//bazel/detekt:detekt_macros.bzl`),
but each one produces only **its own package's slice** of the baseline.

<IMPORTANT>
Never `bazel run` a `detekt_create_baseline` target directly. A package's baseline is written by
several targets (its non-TR and TR passes, and every multi-package TR aggregate covering it), and
`bazel run` copies that one target's slice over the whole file, deleting its siblings' entries.
Use the script below, which builds all of a baseline's slices and merges them.
</IMPORTANT>

```bash
# Regenerate every baseline the project owns (only when justified):
scripts/detekt/regenerate_baselines.py --scope //project/... --bazel-arg=--config=remote_cache

# Several scopes in one run:
scripts/detekt/regenerate_baselines.py --scope //project-a/... --scope //project-b/... --bazel-arg=--config=remote_cache

# Only regenerate one rule's entries (repeatable), leaving every other entry as is:
scripts/detekt/regenerate_baselines.py --scope //project/... --rule UnnecessarySafeCall --bazel-arg=--config=remote_cache

# Preview without writing:
scripts/detekt/regenerate_baselines.py --scope //project/... --dry-run
```

Contributors outside `--scope` (e.g. `//backend/bazel:detekt_create_baseline_type_resolution.*`) are
built automatically. A baseline whose contributors did not all build is left untouched and counted as
`skipped`, and the script exits non-zero. Keep empty baseline files and their BUILD references. Do not
hand-edit the XML as a substitute for generation.

**Baseline discovery:** both `scripts/trunk-detekt-cli.sh` and the Bazel Detekt macros read the
`detekt-baseline.xml` next to the `BUILD.bazel` that owns the analyzed `.kt` file (the nearest
ancestor directory with a `BUILD.bazel`). There is no `baseline =` attribute and no `exports_files`;
adding a `detekt-baseline.xml` to a package is enough, and moving a `.kt` file into another package
means moving its `<ID>` entries to that package's baseline. A `detekt-baseline.xml` that no Detekt
rule reads fails the `bazel/checks:verify_detekt_baseline_wiring` check.

Verify baseline XML sort order (also enforced by `./trunk check` / `./trunk fmt`) and confirm both
standard and type-resolution Detekt targets pass against the new baseline:

```bash
python3 scripts/detekt/sort_baselines.py --check $(git ls-files '*detekt-baseline.xml')
bazel build //project/... --config=remote_cache
bazel build $(bazel query "attr(tags, 'detekt-type-resolution', kind(detekt, //project/...))") --config=remote_cache
```

**When to Remove from Baseline:**

After fixing violations, clean up the baseline:

```bash
# Regenerate to drop the fixed entries:
scripts/detekt/regenerate_baselines.py --scope //project/... --bazel-arg=--config=remote_cache

# Confirm Detekt is still clean:
bazel build //project/... --config=remote_cache
```

### Phase 5: Verification

After making changes:

```bash
# Run detekt to confirm violations are resolved
bazel build //project/...
bazel build $(bazel query "attr(tags, 'detekt-type-resolution', kind(detekt, //project/...))")
```

**Reporting Results:**

Always provide a clear summary of the work completed:

1. **Issues Found**:

   - Number and types of violations detected
   - Which rules were violated
   - Files and line numbers affected

2. **Fixes Applied**:

   - List of changes made (formatting, refactoring, etc.)
   - Explanation of why each fix was necessary
   - Any patterns or anti-patterns addressed

3. **Remaining Issues**:

   - Violations added to baseline (with justification)
   - Issues requiring manual review or follow-up
   - Recommendations for preventing similar issues

4. **Verification**:
   - Detekt task results (pass/fail)
   - Tests run and their status
   - Any new warnings or issues introduced

## Working with Specific Rule Types

### Faire Custom Rules

For Faire-specific rules in `faire.detekt.yaml`:

1. **Read the rule implementation** in `detekt-rules/` project
2. **Understand the rationale in the class docs** (usually enforcing best practices)
3. **Apply the fix** following Faire conventions
4. **Ask for help** if the rule is unclear (create ticket/ask team)

## Helper Scripts

The skill includes helper scripts in `.claude/skills/fix-detekt/scripts/`:

- `analyze-baseline.sh` - Analyze baseline file to show violation counts by rule
- `find-violations.sh` - Find all files with specific violation type

To clean up a baseline after fixes, use `scripts/detekt/regenerate_baselines.py` (see above).

## Examples

### Example 1: Large Class Violation (Test)

For LargeClass violations, follow the workflow in `rules/LargeClass/RULE.md`. It replaces manual grep/wc
analysis with these scripts:

- `analyze_test_groups.py` - To analyze test structure without reading large files
- `extract_tests.py` - To automatically extract tests into new files
- `validate_test_split.py` - To validate the split (run it before committing)

See `rules/LargeClass/RULE.md` for the complete workflow with proper script usage.

### Example 2: Baseline Cleanup

```bash
# After fixing violations, clean baseline:

# Check what's in baseline
cat backend/backend-orders/src/main/kotlin/detekt-baseline.xml

# Regenerate to remove fixed violations, then confirm:
scripts/detekt/regenerate_baselines.py --scope //backend/backend-orders/... --rule LargeClass --bazel-arg=--config=remote_cache
bazel build //backend/backend-orders/... --config=remote_cache
```

## Anti-Patterns to Avoid

1. **Don't add to baseline** - Understand why the violation exists
2. **Don't mix unrelated fixes** - Keep commits focused on specific violations
3. **Don't ignore the rule** - If a rule seems wrong, ask a human
4. **Don't auto-correct without reviewing** - Some auto-fixes can change behavior

## Success Criteria

You have successfully completed this skill when:

- [ ] Utilize the `/kotlin-review` skill to review changes
- [ ] All detekt violations are resolved or properly baselined
- [ ] Detekt passes: `bazel build //project/...` and the explicit `detekt_type_resolution.*` build (see `run-bazel`)
- [ ] Baseline file is regenerated (empty baseline files are kept)
- [ ] Changes are committed with clear explanation

## Remember

This skill exists because:

- Detekt enforces code quality and consistency
- Baselines are technical debt that should be paid down
- Violations often indicate real problems (complexity, maintainability)
- Systematic fixing is more effective than ad-hoc fixes

**Evidence before assertions:** Actually run detekt. Don't assume fixes are correct without verification.
