# Fix Detekt Skill

A hierarchical skill for fixing Detekt violations and cleaning up baseline files at Faire.

## Overview

This skill provides systematic guidance for:

- Understanding and fixing Detekt violations
- Using auto-correct for simple formatting issues
- Manual fixes for complex violations (LongMethod, ComplexMethod, etc.)
- Managing baseline files responsibly
- Running verification after fixes

## Structure

```text
fix-detekt/
├── SKILL.md                  # Main skill entry point
├── README.md                 # This file
├── QUICK_REFERENCE.md        # Quick reference guide
├── rules/                    # Rule-specific guidance
│   └── LargeClass/
│       ├── RULE.md           # Entry point for LargeClass violations
│       └── scripts/          # Supplimentary scripts
└── scripts/
    ├── analyze-baseline.sh   # Analyze baseline file
    ├── find-violations.sh    # Find files with specific violations
    └── README.md             # Scripts documentation
```

## When to Use

### Automatic Activation

Claude should automatically use this skill when:

- Detekt Bazel targets fail
- User asks to "fix detekt violations"
- User asks to "clean up detekt baseline"
- User asks to address specific detekt rules

### Manual Activation

You can also explicitly invoke the skill:

- `/fix-detekt` - Run the skill
- Or mention "use the fix-detekt skill"

## Skill Hierarchy

### Main Skill (SKILL.md)

The main entry point that:

1. Runs detekt to understand violations
2. Categorizes violations (simple vs complex)
3. Routes to appropriate sub-skills or auto-fix
4. Manages baseline files
5. Verifies fixes

### Sub-Skills

For complex violations that require manual intervention:

#### LargeClass.md

**When to use:** Class exceeds 1000 lines

**What it provides:**

- Strategies for identifying responsibilities
- Multiple extraction patterns (collaborators, utilities, value objects)
- Step-by-step refactoring guide
- Faire-specific patterns
- Testing guidance

#### LongMethod.md

**When to use:** Method exceeds 300 lines

**What it provides:**

- Strategies for identifying logical sections
- Extraction patterns (private helpers, separate classes, extensions)
- Strategy pattern for complex conditionals
- Naming conventions
- Testing guidance

### Helper Scripts

Located in `scripts/` directory:

- **analyze-baseline.sh** - Show violation counts by rule type
- **find-violations.sh** - List files with specific violation
- **validate-test-split.sh** - Validate test class splits (NEW!)
- See `scripts/README.md` for usage

## Configuration

Detekt at Faire uses three configuration files:

1. **detekt.yaml** - Official detekt rules + public Faire rules
2. **faire.detekt.yaml** - Custom internal Faire rules
3. **{project}/src/main/kotlin/detekt-baseline.xml** - Suppressed violations

See main SKILL.md for details on each.

## Common Workflows

### Workflow 1: Fix Auto-Correctable Violations

```bash
# Formatting auto-fix (Detekt --auto-correct is not enabled on Bazel targets)
./trunk fmt

# Verify fixes
bazel test //project/...
```

### Workflow 2: Fix LargeClass Violation

```bash
# 1. Identify the violation
bazel build //project/...   # this also builds any generated Detekt targets in the tree

# 2. Use LargeClass.md sub-skill
# - Read the large class
# - Identify responsibilities
# - Extract to separate classes
# - Update tests

# 3. Verify
bazel build //project/...   # this also builds any generated Detekt targets in the tree
bazel test //project/...
```

### Workflow 3: Clean Up Baseline

```bash
# 1. Analyze current baseline
.claude/skills/fix-detekt/scripts/analyze-baseline.sh project/src/main/kotlin/detekt-baseline.xml

# 2. Fix violations systematically

# 3. Regenerate baseline, then confirm Detekt is clean. `--rule` is optional: without it,
#    entries of every rule are regenerated, which also drops unrelated stale entries.
scripts/detekt/regenerate_baselines.py --scope //project/... [--rule <FixedRule>] --bazel-arg=--config=remote_cache
bazel build //project/... --config=remote_cache
```

### Workflow 4: Fix Specific Rule Across Project

```bash
# 1. Find all files with violation
.claude/skills/fix-detekt/scripts/find-violations.sh project/src/main/kotlin/detekt-baseline.xml LongMethod

# 2. Fix each file using appropriate sub-skill

# 3. Verify after each fix
bazel build //project/...   # this also builds any generated Detekt targets in the tree
```

## Extending the Skill

### Adding New Sub-Skills

To add a new sub-skill for a specific complex rule:

1. Create `{RuleName}.md` in this directory
2. Follow the structure of existing sub-skills:
   - Rule Definition (from detekt.yaml)
   - Why This Matters
   - Systematic Approach
   - Examples
   - Checklist
3. Reference it in main SKILL.md under "Available Sub-Skills"

Example structure:

```markdown
# RuleName Violation Fix Guide

## Rule Definition

[Quote from detekt.yaml]

## Why This Matters

[Explain the issue]

## Systematic Approach to Fix

[Step-by-step guide]

## Common Patterns at Faire

[Faire-specific examples]

## Checklist

[Verification steps]
```

### Adding New Rule Guides

To add specific guidance for a new detekt rule:

1. Create directory: `rules/{RuleName}/`
2. Create `RULE.md` as the entry point
3. Add detailed guides as needed (e.g., `Tests.md`, `Production.md`)
4. Add rule-specific scripts to `rules/{RuleName}/scripts/` if needed
5. Update SKILL.md to reference the new rule guide

### Adding New Scripts

To add new helper scripts:

1. Create script in `scripts/` directory (or `rules/{RuleName}/scripts/` if rule-specific)
2. Make it executable: `chmod +x scripts/new-script.sh`
3. Document in appropriate README.md
4. Reference from SKILL.md or RULE.md if applicable

## Detekt Resources

### Internal Resources

- Style guide: `styleguide/` directory
- Detekt config: `detekt.yaml` and `faire.detekt.yaml`
- Custom rules: `detekt-rules/` Bazel package

### External Resources

- Detekt official: <https://detekt.dev/>
- Faire public rules: <https://github.com/faire/faire-detekt-rules>
- Detekt default config:
  <https://github.com/detekt/detekt/blob/main/detekt-core/src/main/resources/default-detekt-config.yml>

## Tips

1. **Start with auto-correct** - Many violations can be fixed automatically
2. **Use scripts to prioritize** - Focus on most common violations first
3. **Fix one rule at a time** - Don't try to fix everything at once
4. **Run tests frequently** - Verify fixes don't break functionality
5. **Ask for help** - #eng-code-quality channel for questions

## Anti-Patterns

1. **Don't blindly baseline** - Understand and try to fix first
2. **Don't skip verification** - Always run detekt and tests after fixes
3. **Don't mix fixes** - Keep commits focused on specific violations
4. **Don't ignore complex rules** - Use sub-skills for guidance

## Success Criteria

A successful use of this skill results in:

- [ ] All detekt violations resolved or properly justified
- [ ] Detekt passes: `bazel build //project/...` (this also builds any generated Detekt targets)
- [ ] Baseline regenerated (empty baseline files are kept)
- [ ] Code is more maintainable (for complex fixes)

## Getting Help

- #eng-code-quality - General code quality questions
- Code owners - Specific to code being modified
- This skill's maintainers - For skill improvements

## Contributing

Found a pattern that should be documented? Add it to the relevant sub-skill!

1. Create a PR with your addition
2. Get review from code quality team
3. Update references in main SKILL.md if needed
